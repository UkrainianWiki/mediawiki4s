package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.io.IOException
import java.net.ConnectException
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.wrappers.FollowRedirectsBackend
import sttp.client4.testing.{BackendStub, ResponseStub}
import sttp.client4.{GenericRequest, SttpClientException, SyncBackend}
import sttp.model.{Header as HttpHeader, StatusCode}
import ua.org.wikimedia.mediawiki4s.bots.metrics.Example
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Hashtag
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.dumps.Http

class HashtagToolSpec extends AnyFlatSpec with Matchers:

  import Example.{Dates, Wikipedia}

  private val Tag = Hashtag.of("#ExampleWeek").get
  private val Header = "User,Edits"

  private def tool(backend: SyncBackend): HashtagTool =
    HashtagTool(Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ()))

  private def read(backend: SyncBackend): Either[Throwable, ToolRead] =
    try Right(tool(backend).read(Wikipedia, Tag, Dates))
    catch case NonFatal(e) => Left(e)

  /** What an answer of these lines is read as. */
  private def read(lines: String*): Either[Throwable, ToolRead] =
    read(answering(lines.mkString("", "\r\n", "\r\n"), StatusCode.Ok))

  private def answering(answer: String, code: StatusCode): SyncBackend =
    BackendStub.synchronous.whenAnyRequest
      .thenRespond(ResponseStub.adjust(answer.getBytes(UTF_8), code))

  private def failing(error: GenericRequest[?, ?] => Exception): SyncBackend =
    BackendStub.synchronous.whenAnyRequest.thenRespondF(request => throw error(request))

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
        "/* History */ #ExampleWeek #Other",
        "/* #ExampleWeek */ #ExampleWeek",
        "/* History */#ExampleWeek",
        "[[Page#History|#ExampleWeek]]",
        "[[Page]] #ExampleWeek",
        "https://example.org/#History #ExampleWeek",
        "[https://example.org #ExampleWeek]"
      )
    do withClue(summary)(Tag.isIn(summary) shouldBe true)
    for summary <- Vector(
        "",
        "ExampleWeek",
        "#ExampleWeek2026",
        "#ExampleWeeks",
        "#ExampleWeek_2",
        "sources#ExampleWeek",
        "/* #ExampleWeek */ reply",
        "/* A */ one /* #ExampleWeek */",
        "[[Page#ExampleWeek]]",
        "[[Page (2026)#ExampleWeek]]",
        "[[Page (2026)#ExampleWeek|the week]]",
        "[[#ExampleWeek]]",
        "https://example.org/#ExampleWeek",
        "(//example.org/wiki/Page_(2026)#ExampleWeek)",
        "#Example Week"
      )
    do withClue(summary)(Tag.isIn(summary) shouldBe false)
    Hashtag.of("#Приклад").get.isIn("джерела #ПРИКЛАД") shouldBe true
    // й as one character, and as и with a breve.
    Hashtag.of("#\u0439од").get.isIn("#\u0438\u0306од") shouldBe true
  }

  "The hashtag tool" should "be sent the tag, the wiki and the days, one more at each end" in {
    val sent = ConcurrentLinkedQueue[String]()
    val backend = BackendStub.synchronous.whenAnyRequest.thenRespondF { request =>
      sent.add(request.uri.toString)
      ResponseStub.adjust(s"$Header\r\n".getBytes(UTF_8))
    }
    // The activity's days begin and end at 22:00 UTC: on the 9th and on the 20th.
    read(backend) shouldBe Right(ToolRead(Map.empty))
    sent.asScala.toVector shouldBe Vector(
      "https://hashtags.wmcloud.org/users_csv/?query=ExampleWeek&project=xx.wikipedia.org" +
        "&startdate=2025-03-08&enddate=2025-03-21"
    )
  }

  it should "give each account's edits, two rows of one account added up" in {
    read(Header, "ExampleUser,3", "Other_user,2", "\"A, \"\"B\"\"\",1", "other user,4") shouldBe
      Right(ToolRead(Map("ExampleUser" -> 3, "Other user" -> 6, "A, \"B\"" -> 1)))
  }

  it should "read any order of the columns, and a byte order mark" in {
    read("\uFEFFEdits,User", "3,#ExampleUser") shouldBe Right(ToolRead(Map("#ExampleUser" -> 3)))
  }

  it should "fail on an answer that is not its CSV" in {
    val good = "ExampleUser,3"
    for answer <- Vector(
        Vector(""),
        Vector("<!DOCTYPE html>", "<html></html>"),
        Vector("User,Page_title", good),
        Vector(Header, "ExampleUser,three"),
        Vector(Header, "ExampleUser,-3"),
        Vector(Header, ",3"),
        Vector(Header, "ExampleUser"),
        Vector(Header, good, "3,\"ExampleUser")
      )
    do
      withClue(answer) {
        val failed = read(answer*).left.toOption.get
        failed shouldBe a[HashtagToolAnswerNotRead]
        failed.getMessage should not include "ExampleUser"
      }
    val empty = read(answering("", StatusCode.Ok)).left.toOption.get
    empty shouldBe a[HashtagToolAnswerNotRead]
  }

  it should "fail on a redirect to its page, never read it as no users" in {
    val redirecting = BackendStub.synchronous
      .whenRequestMatches(_.uri.path.contains("users_csv"))
      .thenRespond(
        ResponseStub.adjust(
          Array.emptyByteArray,
          StatusCode.Found,
          Vector(HttpHeader.location("https://hashtags.wmcloud.org/"))
        )
      )
      .whenAnyRequest
      .thenRespond(ResponseStub.adjust("<!DOCTYPE html>\n<html></html>".getBytes(UTF_8)))
    read(FollowRedirectsBackend(redirecting)).left.toOption.get shouldBe
      a[HashtagToolAnswerNotRead]
    // One that the client does not follow is an answer without success, as any other.
    SafeError.describe(read(redirecting).left.toOption.get) shouldBe "HashtagToolNotAnswering(302)"
  }

  it should "fail when the tool is down, naming the tool and the status" in {
    for (code, said) <- Vector(StatusCode.BadGateway -> "502", StatusCode.NotFound -> "404") do
      val failed = read(answering(Header, code)).left.toOption.get
      SafeError.describe(failed) shouldBe s"HashtagToolNotAnswering($said)"
  }

  it should "name the tool when the connection breaks too, before the answer or within it" in {
    val unreachable = failing(request =>
      SttpClientException.ConnectException(request, ConnectException("example.org"))
    )
    SafeError.describe(read(unreachable).left.toOption.get) shouldBe
      "HashtagToolNotAnswering(ConnectException)"
    val cut = failing(_ => IOException("https://example.org ExampleUser"))
    val failed = read(cut).left.toOption.get
    SafeError.describe(failed) shouldBe "HashtagToolNotAnswering(ReadException)"
    failed.getMessage should not include "example"
  }

  it should "leave an interrupt as it is" in {
    val interrupted = failing(request =>
      SttpClientException.ReadException(request, IOException(InterruptedException()))
    )
    read(interrupted).left.toOption.get shouldBe a[SttpClientException.ReadException]
  }
