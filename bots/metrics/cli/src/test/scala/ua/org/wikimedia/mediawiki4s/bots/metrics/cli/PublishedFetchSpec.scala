package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.io.IOException
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

import scala.collection.mutable
import scala.concurrent.duration.*

import com.sun.net.httpserver.{HttpExchange, HttpServer}
import org.scalatest.concurrent.TimeLimits
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}
import sttp.capabilities.Effect
import sttp.client4.testing.{ResponseStub, SyncBackendStub}
import sttp.client4.{Backend, DefaultSyncBackend, GenericRequest, Response}
import sttp.model.{Header, HeaderNames, StatusCode, Uri}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.PageText
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.BotConfig
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.testkit.{Reply, ScriptedBackend, Step}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The page and the sheets over a scripted network, and the bounds over a server of its own. */
class PublishedFetchSpec extends AnyFlatSpec with Matchers with TimeLimits:

  /** What a person set for the wikis. */
  private val Agent = UserAgent("ExampleBot/1.0 (https://example.org/ExampleBot)")
  private val Tab = SheetAddress("Example_Sheet-1", Some(11))
  private val Export =
    "https://docs.google.com/spreadsheets/d/Example_Sheet-1/export?format=xlsx&gid=11"
  private val Content = "https://doc-0-sheets.googleusercontent.com/export/a*b/1?format=xlsx&x=%2F"
  private val XlsxType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

  private val Bytes =
    TestWorkbook("""<row r="1"><c r="A1"><f>SUM(B1:B2)</f><v>5.0</v></c></row>""").bytes
  private val Sheets =
    Vector(Sheet("Example results", Map(CellRef(0, 0) -> SheetCell("5", Some("SUM(B1:B2)"), None))))

  private final case class Answer(code: Int, body: Array[Byte], headers: Vector[(String, String)])

  private def ok(body: Array[Byte], kind: String): Answer =
    Answer(200, body, Vector(HeaderNames.ContentType -> kind))
  private def html(code: Int): Answer =
    ok("<!DOCTYPE html><html>Sign in</html>".getBytes(UTF_8), "text/html; charset=utf-8")
      .copy(code = code)
  private def to(address: String): Answer =
    Answer(307, Array.empty, Vector(HeaderNames.Location -> address))

  private final case class Fetched(
      sheets: Either[FetchProblem, Vector[Sheet]],
      asked: Vector[GenericRequest[?, ?]]
  ):
    def addresses: Vector[String] = asked.map(_.uri.toString)

  /** The tab, its addresses answered in this order. */
  private def fetched(answers: Answer*): Fetched = fetchedOf(Tab, answers*)

  private def fetchedOf(address: SheetAddress, answers: Answer*): Fetched =
    val asked = mutable.Buffer.empty[GenericRequest[?, ?]]
    val backend = SyncBackendStub.whenAnyRequest.thenRespondF { request =>
      asked += request
      val answer = answers.lift(asked.size - 1).getOrElse(fail("one request too many"))
      ResponseStub.adjust(
        answer.body,
        StatusCode(answer.code),
        answer.headers.map((name, value) => Header(name, value))
      )
    }
    val sheets = PublishedFetch(backend, Agent).sheet(address)
    asked should have size answers.size.toLong
    Fetched(sheets, asked.toVector)

  private def problem(answers: Answer*): Option[FetchProblem] =
    fetched(answers*).sheets.left.toOption

  "A sheet" should "be the export of its tab, from the host that it is sent on to" in {
    val read = fetched(to(Content), ok(Bytes, XlsxType))
    read.sheets shouldBe Right(Sheets)
    read.addresses shouldBe Vector(Export, Content)
  }

  it should "have the document's title, which the last answer tells" in {
    val answers = Iterator(
      ResponseStub.adjust(
        Array.emptyByteArray,
        StatusCode.TemporaryRedirect,
        Seq(Header(HeaderNames.Location, Content))
      ),
      ResponseStub.adjust(
        Bytes,
        StatusCode.Ok,
        Seq(
          Header(
            HeaderNames.ContentDisposition,
            "attachment; filename=\"ExampleBudget.xlsx\"; filename*=UTF-8''Example%20budget.xlsx"
          )
        )
      )
    )
    val backend = SyncBackendStub.whenAnyRequest.thenRespondF(_ => answers.next())
    PublishedFetch(backend, Agent).workbook(Tab) shouldBe
      Right(PublishedWorkbook(Some("Example budget"), Sheets))
  }

  it should "be asked for without cookies or credentials, naming the project's page alone" in {
    val sent = to(Content)
    val withCookie = sent.copy(headers = sent.headers :+ (HeaderNames.SetCookie -> "a=b"))
    fetched(withCookie, ok(Bytes, XlsxType)).asked.foreach { request =>
      request.header(HeaderNames.UserAgent) shouldBe
        Some(BotConfig.userAgent("metrics", Map.empty).value)
      request.header(HeaderNames.Cookie) shouldBe None
      request.header(HeaderNames.Authorization) shouldBe None
      request.header(HeaderNames.Referer) shouldBe None
      request.options.followRedirects shouldBe false
    }
  }

  it should "be all tabs of an address that names none" in {
    val read = fetchedOf(SheetAddress("Example_Sheet-1", None), ok(Bytes, XlsxType))
    read.sheets shouldBe Right(Sheets)
    read.addresses shouldBe
      Vector("https://docs.google.com/spreadsheets/d/Example_Sheet-1/export?format=xlsx")
  }

  it should "not be asked for by an id that would change the address" in {
    Vector("", "a/../b", "a?b", "a#b", "a%2Fb", "а", "a b", "a\n").foreach(id =>
      fetchedOf(SheetAddress(id, None)).sheets shouldBe Left(FetchProblem.Gone)
    )
  }

  it should "follow an address without a host, and one with the port of https" in {
    fetched(to("/spreadsheets/other?a=b"), ok(Bytes, XlsxType)).addresses.last shouldBe
      "https://docs.google.com/spreadsheets/other?a=b"
    fetched(
      to("//DOC-1-sheets.googleusercontent.com:443/x"),
      ok(Bytes, XlsxType)
    ).sheets shouldBe
      Right(Sheets)
  }

  it should "not be asked for at another host, over http, with a user or at another port" in {
    Vector(
      "https://example.org/x",
      "//example.org/x",
      "https://docs.google.com.example.org/x",
      "https://googleusercontent.com/x",
      "https://examplegoogleusercontent.com/x",
      "https://docs.google.com@example.org/x",
      "https://user@docs.google.com/x",
      "https://docs.google.com:8443/x",
      "http://docs.google.com/x",
      "file:///etc/hosts"
    ).foreach(address =>
      withClue(address)(problem(to(address)) shouldBe Some(FetchProblem.OtherHost))
    )
    // Each step is looked at, not the first alone.
    problem(to(Content), to("https://example.org/x")) shouldBe Some(FetchProblem.OtherHost)
  }

  it should "be sent on five times at most, and somewhere" in {
    val steps = Vector.fill(5)(to(Content))
    fetched((steps :+ ok(Bytes, XlsxType))*).sheets shouldBe Right(Sheets)
    problem((steps :+ to(Content))*) shouldBe Some(FetchProblem.NoAnswer)
    problem(Answer(302, Array.empty, Vector.empty)) shouldBe Some(FetchProblem.NoAnswer)
    problem(to("https://docs.google.com/a b\\c")) shouldBe Some(FetchProblem.NoAnswer)
  }

  it should "not be public when a page comes instead, or the way leads to the sign-in" in {
    problem(html(200)) shouldBe Some(FetchProblem.NotPublic)
    problem(ok(" \n<HTML>Sign in".getBytes(UTF_8), "application/binary")) shouldBe
      Some(FetchProblem.NotPublic)
    problem(to("https://accounts.google.com/ServiceLogin?continue=x")) shouldBe
      Some(FetchProblem.NotPublic)
    problem(html(401)) shouldBe Some(FetchProblem.NotPublic)
    problem(html(403)) shouldBe Some(FetchProblem.NotPublic)
  }

  it should "be told apart when it is gone, no workbook or not given" in {
    problem(html(404)) shouldBe Some(FetchProblem.Gone)
    problem(html(410)) shouldBe Some(FetchProblem.Gone)
    problem(html(429)) shouldBe Some(FetchProblem.NotNow)
    problem(html(503)) shouldBe Some(FetchProblem.NotNow)
    // An answer came, so the text does not say that there was none.
    problem(html(400)) shouldBe Some(FetchProblem.NoAnswer)
    FetchProblem.NoAnswer.text shouldBe "it could not be had"
    problem(ok("a,b".getBytes(UTF_8), "text/csv")) shouldBe Some(FetchProblem.NotWorkbook)
    problem(ok(Bytes.take(Bytes.length / 2), XlsxType)) shouldBe Some(FetchProblem.NotWorkbook)
  }

  it should "not be too big, whatever it is" in {
    val most = 10_485_760
    problem(ok(new Array[Byte](most), XlsxType)) shouldBe Some(FetchProblem.NotWorkbook)
    problem(ok(new Array[Byte](most + 1), XlsxType)) shouldBe Some(FetchProblem.TooBig)
  }

  it should "say that there was no answer when the connection breaks" in {
    val broken = SyncBackendStub.whenAnyRequest.thenRespondF(_ => throw IOException("example"))
    PublishedFetch(broken, Agent).sheet(Tab) shouldBe Left(FetchProblem.NoAnswer)
  }

  /** The JDK's client, every request sent to `server` instead of its host. */
  private final class Redirected(server: HttpServer) extends Backend[Identity]:
    private val real = DefaultSyncBackend()
    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      val at = Uri("http", "127.0.0.1", server.getAddress.getPort)
      real.send(request.method(request.method, at))
    def monad: MonadError[Identity] = real.monad
    def close(): Unit = real.close()

  /** What `use` gives over a server of its own that answers each request by `answer`. */
  private def served[A](answer: HttpExchange => Unit)(use: Backend[Identity] => A): A =
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    // No virtual threads: the server writes inside `synchronized`, so on Java 21 an answer that is
    // not read would hold a carrier, and with it the threads and the time limit of the reader.
    server.setExecutor(task => Thread.ofPlatform.daemon.start(task): Unit)
    server.createContext("/", exchange => answer(exchange)): Unit
    server.start()
    val backend = Redirected(server)
    try use(backend)
    finally
      backend.close()
      server.stop(0)

  it should "end within its time when the rest of the body never comes" in {
    val over = CountDownLatch(1)
    try
      served { exchange =>
        exchange.sendResponseHeaders(200, 0)
        exchange.getResponseBody.write(Bytes.take(10))
        exchange.getResponseBody.flush()
        over.await()
      } { backend =>
        failAfter(Span(20, Seconds)) {
          PublishedFetch(backend, Agent, 300.millis).sheet(Tab) shouldBe
            Left(FetchProblem.NoAnswer)
        }
      }
    finally over.countDown()
  }

  /** What a tab gives when `answer` may take 300 ms in all. */
  private def slowly(answer: HttpExchange => Unit): Either[FetchProblem, Vector[Sheet]] =
    served(answer) { backend =>
      failAfter(Span(20, Seconds))(PublishedFetch(backend, Agent, 300.millis).sheet(Tab))
    }

  it should "end within its time though its body drips, or each step of the way is slow" in {
    slowly { exchange =>
      exchange.sendResponseHeaders(200, 0)
      try
        while true do
          exchange.getResponseBody.write(0)
          exchange.getResponseBody.flush()
          Thread.sleep(20)
      catch case _: IOException => ()
    } shouldBe Left(FetchProblem.NoAnswer)

    // Four steps of 100 ms, none too long by itself: read to the end, they would give the tab.
    val steps = AtomicInteger()
    slowly { exchange =>
      Thread.sleep(100)
      try
        if steps.incrementAndGet() <= 3 then
          exchange.getResponseHeaders.add(HeaderNames.Location, Content)
          exchange.sendResponseHeaders(307, -1)
        else
          exchange.sendResponseHeaders(200, Bytes.length.toLong)
          exchange.getResponseBody.write(Bytes)
        exchange.close()
      catch case _: IOException => ()
    } shouldBe Left(FetchProblem.NoAnswer)
  }

  it should "be left as soon as it is too big, though it has no end" in {
    served { exchange =>
      exchange.sendResponseHeaders(200, 0)
      val block = new Array[Byte](65536)
      // It ends when the bot closes the connection, by the failure of a write.
      try while true do exchange.getResponseBody.write(block)
      catch case _: IOException => ()
    } { backend =>
      failAfter(Span(20, Seconds)) {
        PublishedFetch(backend, Agent).sheet(Tab) shouldBe Left(FetchProblem.TooBig)
      }
    }
  }

  private val Address = PageAddress("meta.wikimedia", PageTitle("Project:Example"))

  private def text(answer: Reply): Step = Step.api(
    "action" -> "query",
    "prop" -> "revisions",
    "titles" -> "Project:Example",
    "redirects" -> "",
    "rvprop" -> "content|ids|timestamp",
    "rvslots" -> "main",
    "maxlag" -> "5"
  )(answer)

  private def text(answer: String): Step = text(Reply.json(answer))

  private def page(step: Step): Either[FetchProblem, PublishedPage] =
    val backend = ScriptedBackend.sync(step)
    val read = PublishedFetch(backend, Agent).page(Address)
    backend.assertExhausted()
    backend.sent.foreach { request =>
      request.uri should startWith("https://meta.wikimedia.org/w/api.php?")
      request.headers.get("user-agent") shouldBe Some(Agent.value)
      request.headers.keySet should contain noneOf ("cookie", "authorization")
    }
    read

  "A page" should "be its latest text with its revision, and the title that the way led to" in {
    page(
      text(
        """{"batchcomplete":true,"query":{
          |"redirects":[{"from":"Project:Example","to":"Project:Moved"}],"pages":[
          |{"pageid":2,"ns":4,"title":"Project:Moved","revisions":[
          |{"revid":7001,"parentid":7000,"timestamp":"2025-03-05T10:00:00Z","slots":{"main":
          |{"contentmodel":"wikitext","contentformat":"text/x-wiki","content":"Some text"}}}]}]}}""".stripMargin
      )
    ) shouldBe Right(
      PublishedPage(
        PageTitle("Project:Moved"),
        PageText(PageId(2), RevisionId(7001), Instant.parse("2025-03-05T10:00:00Z"), "Some text")
      )
    )
  }

  it should "end within its time" in {
    val over = CountDownLatch(1)
    try
      served(_ => over.await()) { backend =>
        failAfter(Span(20, Seconds)) {
          PublishedFetch(backend, Agent, 300.millis).page(Address) shouldBe
            Left(FetchProblem.NoAnswer)
        }
      }
    finally over.countDown()
  }

  it should "be told as not had now when the wiki is busy" in {
    val busy = SyncBackendStub.whenAnyRequest.thenRespondF { _ =>
      ResponseStub.adjust("", StatusCode.ServiceUnavailable, Vector(Header("Retry-After", "0")))
    }
    PublishedFetch(busy, Agent).page(Address) shouldBe Left(FetchProblem.NotNow)
  }

  it should "be told apart when it is gone, on a private wiki or not given" in {
    page(
      text(
        """{"batchcomplete":true,"query":{"pages":[
          |{"ns":4,"title":"Project:Example","missing":true}]}}""".stripMargin
      )
    ) shouldBe Left(FetchProblem.Gone)
    page(text("""{"errors":[{"code":"readapidenied","text":"Example"}]}""")) shouldBe
      Left(FetchProblem.NotPublic)
    page(text("""{"errors":[{"code":"internal_api_error_Example","text":"Example"}]}""")) shouldBe
      Left(FetchProblem.NoAnswer)
  }

  it should "not be asked for at a host that is not Wikimedia's" in {
    val backend = ScriptedBackend.sync()
    PublishedFetch(backend, Agent).page(PageAddress("www.example", PageTitle("Example"))) shouldBe
      Left(FetchProblem.OtherHost)
    backend.sent shouldBe empty
  }
