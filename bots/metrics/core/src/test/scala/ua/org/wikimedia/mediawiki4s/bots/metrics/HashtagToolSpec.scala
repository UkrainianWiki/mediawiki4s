package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.{BackendStub, ResponseStub}
import sttp.model.StatusCode
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.dumps.Http

class HashtagToolSpec extends AnyFlatSpec with Matchers:

  import Example.{Dates, Wikipedia}

  private val Tag = Hashtag.of("#ExampleWeek").get
  private val Header = "Domain,Timestamp,Username,Page_title,Edit_summary,Revision_id"

  /** What the tool's `answer` is read as, and the addresses asked. */
  private def asked(
      answer: String,
      code: StatusCode = StatusCode.Ok,
      tag: Hashtag = Tag
  ): (Either[Throwable, ToolRead], Vector[String]) =
    val sent = ConcurrentLinkedQueue[String]()
    val backend = BackendStub.synchronous.whenAnyRequest.thenRespondF { request =>
      sent.add(request.uri.toString)
      ResponseStub.adjust(answer.getBytes(UTF_8), code)
    }
    val tool = HashtagTool(Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ()))
    val read =
      try Right(tool.read(Wikipedia, tag, Dates))
      catch case e: RuntimeException => Left(e)
    (read, sent.asScala.toVector)

  private def read(lines: String*): Either[Throwable, ToolRead] =
    asked(lines.mkString("", "\r\n", "\r\n")) match
      case (answer, _) => answer

  private def row(by: String, at: String, summary: String = "#ExampleWeek"): String =
    s"xx.wikipedia.org,$at,$by,Example,$summary,101"

  "A hashtag" should "be a # and letters, digits or _, not digits alone" in {
    for good <- Vector("#ExampleWeek2026", "#1example", "#приклад_2026", "#ex") do
      Hashtag.of(good).map(_.text) shouldBe Some(good)
    for bad <- Vector("ExampleWeek", "#", "#2026", "#Example week", "##Example", "#a-b", "") do
      Hashtag.of(bad) shouldBe None
  }

  it should "be found whole, in any case" in {
    for summary <- Vector(
        "#ExampleWeek",
        "added a source #exampleweek",
        "(#EXAMPLEWEEK), sources",
        "/* History */ #ExampleWeek #Other"
      )
    do withClue(summary)(Tag.isIn(summary) shouldBe true)
    for summary <- Vector(
        "",
        "ExampleWeek",
        "#ExampleWeek2026",
        "#ExampleWeeks",
        "#ExampleWeek_2",
        "[[Page#ExampleWeek]]",
        "#Example Week"
      )
    do withClue(summary)(Tag.isIn(summary) shouldBe false)
    Hashtag.of("#Приклад").get.isIn("джерела #ПРИКЛАД") shouldBe true
    // й as one character, and as и with a breve.
    Hashtag.of("#\u0439од").get.isIn("#\u0438\u0306од") shouldBe true
  }

  "The hashtag tool" should "be sent the tag, the wiki and the days, one more at each end" in {
    // The activity's days begin and end at 22:00 UTC: on the 9th and on the 20th.
    asked(Header) shouldBe (
      Right(ToolRead(Vector.empty, 0)),
      Vector(
        "https://hashtags.wmcloud.org/csv/?query=ExampleWeek&project=xx.wikipedia.org" +
          "&startdate=2025-03-08&enddate=2025-03-21"
      )
    )
  }

  it should "give each account once and the number of edits, from any order of the columns" in {
    read(
      "\uFEFFUsername,Domain,Timestamp",
      "ExampleUser,xx.wikipedia.org,2025-03-15 12:00:00",
      "Other user,xx.wikipedia.org,2025-03-15 12:00:01",
      "ExampleUser,xx.wikipedia.org,2025-03-16 12:00:00"
    ) shouldBe Right(ToolRead(Vector("ExampleUser", "Other user"), 3))
  }

  it should "read quoted summaries, with commas, quotes, lines and # in them" in {
    read(
      Header,
      row("ExampleUser", "2025-03-15 12:00:00", "\"a, \"\"b\"\"\r\n# c #ExampleWeek\""),
      row("OtherUser", "2025-03-15 12:00:00")
    ) shouldBe Right(ToolRead(Vector("ExampleUser", "OtherUser"), 2))
  }

  it should "keep the edits inside the period and on the wiki" in {
    read(
      Header,
      row("Early", "2025-03-09 21:59:59"),
      row("First", "2025-03-09 22:00:00"),
      row("Last", "2025-03-20 21:59:59"),
      row("Late", "2025-03-20 22:00:00"),
      row("Elsewhere", "2025-03-15 12:00:00").replace("xx.", "yy.")
    ) shouldBe Right(ToolRead(Vector("First", "Last"), 2))
  }

  it should "fail on an answer that is not its CSV" in {
    val good = row("ExampleUser", "2025-03-15 12:00:00")
    for answer <- Vector(
        Vector(""),
        Vector("<!DOCTYPE html>", "<html></html>"),
        Vector("Domain,Timestamp,Page_title", good),
        Vector(Header, row("ExampleUser", "15 March 2025")),
        Vector(Header, row("", "2025-03-15 12:00:00")),
        Vector(Header, "xx.wikipedia.org"),
        Vector(Header, good, "xx.wikipedia.org,2025-03-15 12:00:00,ExampleUser,\"cut")
      )
    do
      withClue(answer) {
        val failed = read(answer*).left.toOption.get
        failed shouldBe a[HashtagToolAnswerNotRead]
        failed.getMessage should not include "ExampleUser"
      }
    val (empty, _) = asked("")
    empty.left.toOption.get shouldBe a[HashtagToolAnswerNotRead]
  }

  it should "fail when the tool is down, never give nothing" in {
    for code <- Vector(StatusCode.BadGateway, StatusCode.NotFound) do
      val (answer, _) = asked(Header, code)
      answer.left.toOption.get shouldBe a[HashtagToolNotAnswering]
  }
