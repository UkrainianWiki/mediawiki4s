package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.io.{
  ByteArrayInputStream,
  ByteArrayOutputStream,
  IOException,
  InputStream,
  SequenceInputStream
}
import java.net.{ConnectException, InetAddress, InetSocketAddress, URLDecoder}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.zip.GZIPOutputStream

import scala.concurrent.duration.*
import scala.jdk.CollectionConverters.*
import scala.util.Using

import com.sun.net.httpserver.{HttpExchange, HttpServer}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{BackendStub, ResponseStub}
import sttp.model.{HeaderNames, Method, StatusCode, Uri}
import sttp.shared.Identity

import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId

class StatementSourceSpec extends AnyFlatSpec with Matchers:

  private val Date = LocalDate.of(2026, 1, 2)
  private val Endpoint = uri"https://example.org/sparql"
  private val Agent = UserAgent("Example/1.0 (https://example.org)")
  private val Wiki = "xx.wikipedia"
  private val One = Vector(Wanted(Property.InstanceOf, Scope.PagesOf(Wiki)))

  /** What the service sends to one request. */
  private enum Reply:
    case Text(text: String)
    case Status(code: StatusCode)
    case Body(stream: InputStream)
    case Failure(error: Exception)

  import Reply.*

  /** A service that gives `replies` in order, and remembers what it was asked. */
  private final class Service(replies: Reply*):
    private val left = ConcurrentLinkedQueue[Reply](replies.asJava)
    private val sent = ConcurrentLinkedQueue[GenericRequest[?, ?]]()
    private val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
      .thenRespondF { (request: GenericRequest[?, ?]) =>
        sent.add(request)
        Option(left.poll()).getOrElse(fail("one request too many")) match
          case Text(text)     => ResponseStub.adjust(text.getBytes(UTF_8))
          case Status(code)   => ResponseStub.adjust(Array.emptyByteArray, code)
          case Body(stream)   => ResponseStub.adjust(stream)
          case Failure(error) => throw error
      }
    private val waited = ConcurrentLinkedQueue[FiniteDuration]()
    val source = StatementSource(Http(backend, Agent, _ => ()), Endpoint, waited.add(_))
    def waits: Vector[FiniteDuration] = waited.asScala.toVector
    def requests: Vector[GenericRequest[?, ?]] = sent.asScala.toVector
    def queries: Vector[String] = requests.map(_.uri.paramsMap.getOrElse("query", "none"))

  private def q(number: Long): ItemId = ItemId(number)

  private def item(number: Long): String = s"<http://www.wikidata.org/entity/Q${number.toString}>"

  private def table(rows: (String, String)*): String =
    ("?i\t?v" +: rows.map((subject, value) => s"$subject\t$value")).map(_ + "\n").mkString

  private def rows(count: Int): String =
    table((101 until 101 + count).map(n => item(n.toLong) -> item(101))*)

  private def counted(count: Long): Reply = Text(s"?n\n${count.toString}\n")

  private def fetched(service: Service): Statements = service.source.fetch(Wiki, One, Date)

  /** The reason of a set whose answer is not whole at any of its three attempts. */
  private def cut(count: Long, answer: String): String =
    val service = Service(Vector.fill(3)(Vector(counted(count), Text(answer))).flatten*)
    val error = the[StatementsError] thrownBy fetched(service)
    service.requests.size shouldBe 6
    service.waits shouldBe Vector(5.seconds, 5.seconds)
    error.reason should endWith(", after 3 attempts")
    error.reason.stripSuffix(", after 3 attempts")

  /** The reason of a set that is refused at its first attempt. */
  private def refusal(replies: Reply*): String =
    val error = the[StatementsError] thrownBy fetched(Service(replies*))
    error.property shouldBe Property.InstanceOf
    error.getMessage shouldBe s"P31: ${error.reason}"
    error.reason

  "StatementSource.wikidata" should "name the User-Agent it is given" in {
    val named = ConcurrentLinkedQueue[String]()
    val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest.thenRespondF {
      (request: GenericRequest[?, ?]) =>
        named.addAll(request.headers(HeaderNames.UserAgent).asJava)
        ResponseStub.adjust(Array.emptyByteArray, StatusCode.NotFound)
    }
    a[StatementsError] should be thrownBy
      StatementSource.wikidata(Agent, () => backend).fetch(Wiki, One, Date)
    named.asScala.toSet shouldBe Set(Agent.value)
  }

  "StatementSource.forRules" should "ask for the six properties, P31 of the topics too" in {
    val pages = Scope.PagesOf(Wiki)
    StatementSource.forRules(Wiki) shouldBe Vector(
      Wanted(Property.SubclassOf, Scope.Whole),
      Wanted(Property.FieldOfOccupation, Scope.Whole),
      Wanted(Property.MainTopic, pages),
      Wanted(Property.CombinesTopics, pages),
      Wanted(Property.Contains, pages),
      Wanted(Property.InstanceOf, pages),
      Wanted(Property.InstanceOf, Scope.TopicsOf(Wiki))
    )
  }

  "StatementSource.forJudging" should "ask for what the rules do not, whole where chains need it" in {
    val pages = Scope.PagesOf(Wiki)
    StatementSource.forJudging(Wiki) shouldBe Vector(
      Wanted(Property.PartOf, Scope.Whole),
      Wanted(Property.FacetOf, Scope.Whole),
      Wanted(Property.StudiedBy, Scope.Whole),
      Wanted(Property.Occupation, pages),
      Wanted(Property.FieldOfWork, pages),
      Wanted(Property.Genre, pages),
      Wanted(Property.MainSubject, pages),
      Wanted(Property.Sport, pages)
    )
    val asked = StatementSource.forJudging(Wiki).map(_.property.text)
    asked shouldBe Vector("P361", "P1269", "P2579", "P106", "P101", "P136", "P921", "P641")
  }

  "StatementSource.forTopics" should "ask for the wiki's pages, but what the rules ask already" in {
    val others = Vector("P17", "P276").flatMap(Property.parse)
    StatementSource.forTopics(Wiki, others.reverse.toSet + Property.InstanceOf) shouldBe
      others.map(Wanted(_, Scope.PagesOf(Wiki)))
    others.map(_.text) shouldBe Vector("P17", "P276")
  }

  it should "ask for P361 of what the wiki's categories are about too" in {
    StatementSource.forTopics(Wiki, Set(Property.PartOf)) shouldBe Vector(
      Wanted(Property.PartOf, Scope.PagesOf(Wiki)),
      Wanted(Property.PartOf, Scope.TopicsOf(Wiki))
    )
  }

  "The sets of a rulebook" should "be asked once, none that a larger one has" in {
    val named = Set(Property.PartOf, Property.Sport, Property.parse("P17").get)
    val judging = StatementSource.forJudging(Wiki)
    // P361 is there whole already, and P641 of the same pages.
    StatementSource.once(judging ++ StatementSource.forTopics(Wiki, named)) shouldBe
      judging :+ Wanted(Property.parse("P17").get, Scope.PagesOf(Wiki))
    val pages = StatementSource.forTopics(Wiki, Set(Property.PartOf))
    StatementSource.once(pages) shouldBe pages
  }

  "StatementSource" should "be at the service's new engine" in {
    StatementSource.Wikidata.toString shouldBe "https://query-next.wikidata.org/sparql"
  }

  it should "count and then ask, one set after another, as GETs that take TSV and gzip" in {
    val wanted = Vector(
      Wanted(Property.SubclassOf, Scope.Whole),
      Wanted(Property.InstanceOf, Scope.PagesOf(Wiki)),
      Wanted(Property.InstanceOf, Scope.TopicsOf(Wiki))
    )
    val empty = Vector(counted(0), Text(table()))
    val service = Service((empty ++ Vector(counted(1), Text(rows(1))) ++ empty)*)
    val statements = service.source.fetch(Wiki, wanted, Date)
    statements.date shouldBe Date
    statements.wiki shouldBe Wiki
    statements.fetched shouldBe wanted
    statements.size(Property.InstanceOf) shouldBe 1
    val whole = "?i wdt:P279 ?v"
    val pages =
      "?page schema:about ?i ; schema:isPartOf <https://xx.wikipedia.org/> . ?i wdt:P31 ?v"
    val topics = "SELECT DISTINCT ?i ?v WHERE { { SELECT DISTINCT ?i WHERE { " +
      "?page schema:about ?c ; schema:isPartOf <https://xx.wikipedia.org/> . " +
      "?c wdt:P301|wdt:P971|wdt:P4224 ?i } } ?i wdt:P31 ?v }"
    service.queries shouldBe Vector(
      s"SELECT (COUNT(*) AS ?n) WHERE { $whole }",
      s"SELECT ?i ?v WHERE { $whole }",
      s"SELECT (COUNT(*) AS ?n) WHERE { $pages }",
      s"SELECT ?i ?v WHERE { $pages }",
      s"SELECT (COUNT(*) AS ?n) WHERE { { $topics } }",
      topics
    )
    service.requests.foreach { request =>
      request.method shouldBe Method.GET
      request.uri.copy(querySegments = Nil).toString shouldBe Endpoint.toString
      request.header("Accept") shouldBe Some("text/tab-separated-values")
      request.header("Accept-Encoding").getOrElse("") should include("gzip")
      request.header("User-Agent") shouldBe Some(Agent.value)
    }
  }

  it should "store the statements between items, each once, and count the other rows" in {
    val lexeme = "<http://www.wikidata.org/entity/L12-S1>"
    val large = item(Int.MaxValue.toLong + 1)
    val service = Service(
      counted(5),
      Text(
        table(
          item(102) -> item(101),
          lexeme -> item(101),
          item(103) -> "_:b0",
          large -> item(101),
          item(104) -> "<http://www.wikidata.org/.well-known/genid/101>"
        )
      ),
      counted(2),
      Text(table(item(102) -> item(101), item(105) -> item(101)))
    )
    val statements = service.source.fetch(
      Wiki,
      Vector(
        Wanted(Property.InstanceOf, Scope.PagesOf(Wiki)),
        Wanted(Property.InstanceOf, Scope.TopicsOf(Wiki))
      ),
      Date
    )
    statements.size(Property.InstanceOf) shouldBe 2
    statements.subjects(Property.InstanceOf, q(101)).toVector shouldBe Vector(q(102), q(105))
  }

  it should "take a count written as a typed literal" in {
    val typed = "?n\n\"1\"^^<http://www.w3.org/2001/XMLSchema#int>\n"
    fetched(Service(Text(typed), Text(rows(1)))).size(Property.InstanceOf) shouldBe 1
  }

  it should "refuse a count that is not one whole number" in {
    Vector("?n\n1\n2\n", "?i\n1\n", "?n\nmany\n", "?n\n-1\n", "?n\n1\nerror\n")
      .foreach { answer =>
        withClue(answer)(refusal(Text(answer)) shouldBe "the count's answer is not a number")
      }
  }

  it should "ask again when the count or the header is cut" in {
    val typed = "\"1\"^^<http://www.w3.org/2001/XMLSchema#int>"
    Vector("", "?", "?n", "?n\n", "?n\n1", s"?n\n${typed.dropRight(9)}", s"?n\n$typed").foreach {
      answer =>
        withClue(answer) {
          val service = Service(Text(answer), counted(1), Text(rows(1)))
          fetched(service).size(Property.InstanceOf) shouldBe 1
          service.waits shouldBe Vector(5.seconds)
          val failing = Service(Vector.fill(3)(Text(answer))*)
          (the[StatementsError] thrownBy fetched(failing)).reason shouldBe
            "the count is cut, after 3 attempts"
        }
    }
    Vector("", "?i", "?i\t?").foreach { answer =>
      withClue(answer)(cut(1, answer) shouldBe "the header is cut")
    }
  }

  it should "refuse an answer with fewer rows than counted, though it says 200" in {
    cut(3, rows(2)) shouldBe "2 rows, 3 counted"
  }

  it should "refuse an answer whose last line is cut or not ended" in {
    cut(2, rows(2).dropRight(10)) shouldBe "row 2 is not two terms"
    cut(2, rows(2).dropRight(1)) shouldBe "the last line is not ended"
    cut(2, "?i\t?v") shouldBe "the last line is not ended"
  }

  it should "refuse an answer with an error's text after the rows, without quoting it" in {
    val error = "java.util.concurrent.TimeoutException"
    cut(2, rows(2) + error) shouldBe "row 3 is not two terms"
    cut(2, rows(2) + error + "\n\tat Example\n") shouldBe "row 3 is not two terms"
    cut(1, table(item(101) -> "\"text\"")) shouldBe "row 1 is not two terms"
    cut(1, table(item(101) -> s"${item(101)}\t${item(101)}")) shouldBe "row 1 is not two terms"
  }

  it should "refuse an answer without its header" in {
    Vector("<html></html>\n", "<html></html>", "?i\t?\n", "?v\t?i\n", "?i\t?v\t?x\n").foreach {
      answer =>
        withClue(answer)(refusal(counted(1), Text(answer)) shouldBe "not the header of the answer")
    }
  }

  it should "take a whole answer at most one row in a thousand off the count, and no further" in {
    Vector(1998, 2000, 2002).foreach { sent =>
      withClue(sent) {
        fetched(Service(counted(2000), Text(rows(sent)))).size(Property.InstanceOf) shouldBe sent
      }
    }
    cut(2000, rows(1997)) shouldBe "1997 rows, 2000 counted"
    cut(2000, rows(2003)) shouldBe "2003 rows, 2000 counted"
    cut(2000, rows(2000).dropRight(1)) shouldBe "the last line is not ended"
    cut(999, rows(998)) shouldBe "998 rows, 999 counted"
  }

  it should "count a small set again when one edit fell between its count and its rows" in {
    val service = Service(counted(1), Text(rows(2)), counted(2), Text(rows(2)))
    fetched(service).size(Property.InstanceOf) shouldBe 2
    service.requests.size shouldBe 4
    service.waits shouldBe Vector(5.seconds)
  }

  it should "tell when each attempt of a set starts and when it is whole" in {
    val wanted = Vector(
      Wanted(Property.SubclassOf, Scope.Whole),
      Wanted(Property.InstanceOf, Scope.PagesOf(Wiki))
    )
    val service =
      Service(counted(0), Text(table()), counted(2), Text(rows(1)), counted(2), Text(rows(2)))
    val told = ConcurrentLinkedQueue[Progress]()
    service.source.fetch(Wiki, wanted, Date, told.add(_): Unit).size(Property.InstanceOf) shouldBe 2
    val whole = wanted.head
    val pages = wanted.last
    told.asScala.toVector shouldBe Vector(
      Progress(whole, 1, None),
      Progress(whole, 1, Some(0)),
      Progress(pages, 1, None),
      Progress(pages, 2, None),
      Progress(pages, 2, Some(2))
    )
  }

  it should "refuse the wiki's pages with no P31 at all, which a mistyped wiki gives" in {
    val service = Service(counted(0))
    (the[StatementsError] thrownBy fetched(service)).reason shouldBe
      "no page of xx.wikipedia has a statement: is the wiki's name right?"
    service.requests.size shouldBe 1
    service.waits shouldBe empty
  }

  it should "take a set of another property or of the topics that is empty" in {
    val wanted = Vector(
      Wanted(Property.MainTopic, Scope.PagesOf(Wiki)),
      Wanted(Property.InstanceOf, Scope.TopicsOf(Wiki))
    )
    val service = Service(counted(0), Text(table()), counted(0), Text(table()))
    service.source.fetch(Wiki, wanted, Date).size(Property.InstanceOf) shouldBe 0
  }

  it should "refuse a wiki's name that is not {language}.{project}" in {
    val names = Vector(
      "",
      "xx",
      "xx.",
      ".wikipedia",
      "xx.wikipedia.org",
      "https://xx.wikipedia",
      "xx.wiki-pedia",
      "xx.wikipedia2",
      "x x.wikipedia",
      "xx.wikipedia> . ?a ?b ?c"
    )
    val countries = Property.parse("P17").toSet
    names.foreach { name =>
      withClue(name) {
        (the[IllegalArgumentException] thrownBy StatementSource.forRules(name)).getMessage should
          include("{language}.{project}")
        an[IllegalArgumentException] should be thrownBy StatementSource.forTopics(name, countries)
        an[IllegalArgumentException] should be thrownBy StatementSource.forJudging(name)
      }
    }
    Vector("xx.wikipedia", "zh-min-nan.wiktionary", "be-x-old.wikipedia", "x1.Wikipedia").foreach {
      name => withClue(name)(StatementSource.forRules(name) should not be empty)
    }
  }

  it should "try a busy or failing server again, and give what comes" in {
    val service = Service(
      Status(StatusCode.TooManyRequests),
      counted(1),
      Status(StatusCode.InternalServerError),
      Text(rows(1))
    )
    fetched(service).size(Property.InstanceOf) shouldBe 1
    service.requests.size shouldBe 4
  }

  it should "give up on a server that stays busy, and on a refused request at once" in {
    val busy = Service(Vector.fill(6)(Status(StatusCode.ServiceUnavailable))*)
    (the[StatementsError] thrownBy fetched(busy)).reason shouldBe "the service answered 503"
    busy.requests.size shouldBe 6
    refusal(counted(1), Status(StatusCode.BadRequest)) shouldBe "the service answered 400"
  }

  it should "give nothing when a later set fails" in {
    val failing = Vector.fill(3)(Vector(counted(1), Text(table()))).flatten
    val service = Service((Vector(counted(1), Text(rows(1))) ++ failing)*)
    val wanted = Vector(
      Wanted(Property.SubclassOf, Scope.Whole),
      Wanted(Property.InstanceOf, Scope.PagesOf(Wiki))
    )
    (the[StatementsError] thrownBy service.source.fetch(Wiki, wanted, Date)).property shouldBe
      Property.InstanceOf
  }

  /** An answer whose connection breaks after `start`. */
  private def breaking(start: String, error: () => IOException): InputStream =
    val broken = new InputStream:
      override def read(): Int = throw error()
    SequenceInputStream(ByteArrayInputStream(start.getBytes(UTF_8)), broken)

  it should "tell a connection that cannot be made as a StatementsError" in {
    val service = Service(Vector.fill(6)(Failure(ConnectException()))*)
    (the[StatementsError] thrownBy fetched(service)).reason shouldBe
      "the connection failed (ConnectException)"
    service.requests.size shouldBe 6
  }

  private def broken(start: String): Reply =
    Body(breaking(start, () => IOException("row text")))

  it should "ask a set again when the connection breaks in the body, three times at most" in {
    val service =
      Service(Vector.fill(3)(Vector(counted(2), broken(rows(1)))).flatten*)
    (the[StatementsError] thrownBy fetched(service)).reason shouldBe
      "the connection failed (ReadException), after 3 attempts"
    service.requests.size shouldBe 6
    service.waits shouldBe Vector(5.seconds, 5.seconds)
  }

  it should "ask for the count anew, then the rows, and take the whole answer" in {
    val counting = "SELECT (COUNT(*) AS ?n) WHERE { "
    val count = Body(breaking("?n\n", () => IOException()))
    val service = Service(count, counted(1), broken(rows(1)), counted(2), Text(rows(2)))
    fetched(service).size(Property.InstanceOf) shouldBe 2
    service.queries.map(_.startsWith(counting)) shouldBe Vector(true, true, false, true, false)
    service.waits shouldBe Vector(5.seconds, 5.seconds)
  }

  it should "hold nothing of a failed attempt" in {
    // The second line stops inside an id: its value is Q10 of Q101.
    val halfway = table(item(105) -> item(101), item(103) -> item(101)).dropRight(3)
    val service = Service(counted(2), Text(halfway), counted(1), Text(rows(1)))
    val statements = fetched(service)
    statements.subjects(Property.InstanceOf, q(101)).toVector shouldBe Vector(q(101))
  }

  it should "not take a row cut inside an id for another statement" in {
    val value = item(123)
    (1 until value.length).foreach { length =>
      val answer = table() + s"${item(102)}\t${value.take(length)}"
      withClue(answer)(cut(1, answer) should not be empty)
    }
  }

  it should "not ask again what is wrong in another way" in {
    val once = Vector(
      Vector(Status(StatusCode.BadRequest)),
      Vector(Text("?n\nmany\n")),
      Vector(counted(1), Text("<html></html>\n")),
      Vector(counted(1), Status(StatusCode.BadRequest))
    )
    once.foreach { replies =>
      val service = Service(replies*)
      (the[StatementsError] thrownBy fetched(service)).reason should not include "attempts"
      service.requests.size shouldBe replies.size
      service.waits shouldBe empty
    }
  }

  it should "leave an interrupt an interrupt" in {
    val interrupted = () =>
      val error = IOException()
      error.initCause(InterruptedException()): Unit
      error
    val service = Service(counted(2), Body(breaking(rows(1), interrupted)))
    an[SttpClientException] should be thrownBy fetched(service)
    service.requests.size shouldBe 2
    service.waits shouldBe empty
  }

  private def packed(text: String): Array[Byte] =
    val out = ByteArrayOutputStream()
    Using.resource(GZIPOutputStream(out))(_.write(text.getBytes(UTF_8)))
    out.toByteArray

  /** What the server on this machine saw of a request: what it takes and the port it came from. */
  private final case class Seen(encoding: String, port: Int, query: String)

  /** Runs `test` against a server on this machine that answers with `answers`, gzipped. */
  private def served(answers: Array[Byte]*)(test: (Uri, () => Vector[Seen]) => Unit): Unit =
    val left = ConcurrentLinkedQueue[Array[Byte]](answers.asJava)
    val seen = ConcurrentLinkedQueue[Seen]()
    val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
    server.createContext(
      "/",
      (exchange: HttpExchange) =>
        val encoding = exchange.getRequestHeaders.getFirst("Accept-Encoding")
        val port = exchange.getRemoteAddress.getPort
        seen.add(Seen(encoding, port, exchange.getRequestURI.getRawQuery))
        val answer = left.poll()
        exchange.getResponseHeaders.add("Content-Encoding", "gzip")
        exchange.sendResponseHeaders(StatusCode.Ok.code, answer.length.toLong)
        Using.resource(exchange.getResponseBody)(_.write(answer))
    ): Unit
    server.start()
    try
      val host = server.getAddress.getHostString
      test(Uri("http", host, server.getAddress.getPort, Seq("sparql")), () => seen.asScala.toVector)
    finally server.stop(0)

  /** Runs `test` with a source that asks `endpoint` through `backend`, which is closed after. */
  private def asking(backend: Backend[Identity], endpoint: Uri)(
      test: StatementSource => Unit
  ): Unit =
    try test(StatementSource(Http(backend, Agent, _ => ()), endpoint, _ => ()))
    finally backend.close()

  it should "ask for gzip and have it unpacked by the HTTP client" in {
    served(packed("?n\n2\n"), packed(rows(2))) { (endpoint, seen) =>
      asking(DefaultSyncBackend(), endpoint) { source =>
        source.fetch(Wiki, One, Date).size(Property.InstanceOf) shouldBe 2
        seen().map(_.encoding) shouldBe Vector("gzip, deflate", "gzip, deflate")
      }
    }
  }

  it should "encode every reserved character of a query, which the service would else split at" in {
    served(packed("?n\n2\n"), packed(rows(2))) { (endpoint, seen) =>
      asking(DefaultSyncBackend(), endpoint) { source =>
        source.fetch(Wiki, One, Date)
        val sent = seen().map(_.query)
        sent.foreach(_ should fullyMatch.regex("query=[A-Za-z0-9*._+%-]+"))
        sent.map(URLDecoder.decode(_, UTF_8)).drop(1) shouldBe Vector(
          "query=SELECT ?i ?v WHERE { ?page schema:about ?i ; " +
            "schema:isPartOf <https://xx.wikipedia.org/> . ?i wdt:P31 ?v }"
        )
      }
    }
  }

  it should "refuse a gzip answer that is cut" in {
    val attempt = Vector(packed("?n\n2\n"), packed(rows(2)).dropRight(1))
    served(Vector.fill(3)(attempt).flatten*) { (endpoint, _) =>
      asking(DefaultSyncBackend(), endpoint) { source =>
        (the[StatementsError] thrownBy source.fetch(Wiki, One, Date)).reason should
          startWith("the connection failed")
      }
    }
  }

  "FreshConnections" should "send each request over a connection of its own" in {
    served(packed("?n\n2\n"), packed(rows(2))) { (endpoint, seen) =>
      asking(FreshConnections(), endpoint) { source =>
        source.fetch(Wiki, One, Date).size(Property.InstanceOf) shouldBe 2
        seen().map(_.port).distinct.size shouldBe 2
      }
    }
  }
