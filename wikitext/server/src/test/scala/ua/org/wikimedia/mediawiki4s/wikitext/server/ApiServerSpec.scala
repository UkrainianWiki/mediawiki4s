package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.net.{BindException, Socket, URI}
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.{CompletableFuture, CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicBoolean

import scala.concurrent.duration.*
import scala.jdk.DurationConverters.*
import scala.jdk.OptionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.api.{ApiAnswer, CasesWiki, WikitextApi}

class ApiServerSpec extends AnyFlatSpec with Matchers:

  import ApiServerSpec.*

  private val client = HttpClient.newHttpClient()

  private def sent(request: HttpRequest.Builder): HttpResponse[String] =
    client.send(request.build(), BodyHandlers.ofString(UTF_8))

  private def header(response: HttpResponse[?], name: String): Option[String] =
    response.headers.firstValue(name).toScala

  private def asked(server: ApiServer, query: String): HttpRequest.Builder =
    HttpRequest.newBuilder(URI.create(s"${server.address}?$query"))

  private val Bold = "action=parse&format=json&formatversion=2&contentmodel=wikitext&prop=text" +
    "&disablelimitreport=1&wrapoutputclass=&text="

  "A server" should "answer GET, a form and a form of several parts alike" in:
    served(): server =>
      val url = URI.create(server.address.toString)
      val got = sent(asked(server, s"$Bold%27%27%27%D0%90%27%27%27"))
      ujson.read(got.body)("parse")("text").str should include("<b>А</b>")
      header(got, "Content-Type") shouldBe Some("application/json; charset=utf-8")
      val form = HttpRequest
        .newBuilder(url)
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(BodyPublishers.ofString(s"$Bold%27%27%27%D0%90%27%27%27"))
      sent(form).body shouldBe got.body
      val fields = HttpQuestion.form(Bold).get.dropRight(1) :+ ("text" -> "'''А'''")
      val parts = fields.map: (name, value) =>
        s"--x\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n"
      val several = HttpRequest
        .newBuilder(url)
        .header("Content-Type", "multipart/form-data; boundary=x")
        .POST(BodyPublishers.ofString(s"${parts.mkString}--x--\r\n"))
      sent(several).body shouldBe got.body

  it should "tell an error in a header, with the status 200" in:
    served(): server =>
      val answer = sent(asked(server, "action=parse&format=json&page=No+such+page"))
      answer.statusCode shouldBe 200
      header(answer, "MediaWiki-API-Error") shouldBe Some("missingtitle")
      ujson.read(answer.body)("error")("code").str shouldBe "missingtitle"

  it should "refuse a name that is not its own" in:
    served(): server =>
      statusOf(server, "example.org") shouldBe 421
      statusOf(server, s"example.org:${server.address.getPort}") shouldBe 421
      statusOf(server, s"localhost:${server.address.getPort}") shouldBe 200

  it should "read its own name in any case" in:
    served(): server =>
      statusOf(server, "LOCALHOST") shouldBe 200

  it should "answer by an address of six" in:
    served(_.copy(address = "::1", hosts = Set("::1"))): server =>
      server.address.getHost shouldBe "[::1]"
      sent(asked(server, "format=json")).statusCode shouldBe 200

  it should "take an address as it is typed, with bars, letters and percent signs" in:
    served(): server =>
      val query = "action=expandtemplates&format=json&formatversion=2&prop=wikitext|categories" +
        "&text={{lc:КИЇВ}} 100%".replace(" ", "+")
      val answer = raw(server, s"GET ${server.address.getPath}?$query HTTP/1.1", "localhost")
      answer should startWith("HTTP/1.1 200")
      answer should include("київ 100%")

  it should "go on answering while many bodies do not come to their end" in:
    served(): server =>
      val held = Vector.fill(100)(Socket("127.0.0.1", server.address.getPort))
      try
        held.foreach: socket =>
          val begun = s"POST ${server.address.getPath} HTTP/1.1\r\nHost: localhost\r\n" +
            "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: 100\r\n\r\nabc"
          socket.getOutputStream.write(begun.getBytes(UTF_8))
        sent(asked(server, "format=json").timeout(10.seconds.toJava)).statusCode shouldBe 200
      finally held.foreach(_.close())

  it should "take a POST without a body, its parameters in the address" in:
    served(): server =>
      val bare = asked(server, "action=parse&format=json&page=No+such+page")
        .POST(BodyPublishers.noBody())
      header(sent(bare), "MediaWiki-API-Error") shouldBe Some("missingtitle")

  it should "refuse a page of another site that a browser tells by its other header" in:
    val site = "https://wiki.example.org"
    served(_.copy(origins = Origins.Only(Set(site)))): server =>
      def from(where: String) = asked(server, Bold).header("Sec-Fetch-Site", where)
      sent(from("cross-site")).statusCode shouldBe 403
      sent(from("same-site")).statusCode shouldBe 403
      sent(from("none")).statusCode shouldBe 200
      sent(from("same-origin")).statusCode shouldBe 200
      sent(from("cross-site").header("Origin", site)).statusCode shouldBe 200
      sent(asked(server, Bold).header("Origin", "null")).statusCode shouldBe 403
    served(_.copy(origins = Origins.All)): server =>
      sent(asked(server, Bold).header("Sec-Fetch-Site", "cross-site")).statusCode shouldBe 200

  it should "answer the pages of the sites that are allowed, and no others" in:
    val site = "https://wiki.example.org"
    served(_.copy(origins = Origins.Only(Set(site)))): server =>
      val allowed = sent(asked(server, Bold).header("Origin", site))
      allowed.statusCode shouldBe 200
      header(allowed, "Access-Control-Allow-Origin") shouldBe Some(site)
      header(allowed, "Vary") shouldBe Some("Origin")
      val other = sent(asked(server, s"origin=*&$Bold").header("Origin", "https://example.net"))
      other.statusCode shouldBe 403
      header(other, "Access-Control-Allow-Origin") shouldBe None
      header(sent(asked(server, Bold)), "Access-Control-Allow-Origin") shouldBe None
    served(_.copy(origins = Origins.All)): server =>
      val any = sent(asked(server, Bold).header("Origin", "https://example.net"))
      header(any, "Access-Control-Allow-Origin") shouldBe Some("*")

  it should "answer what a browser asks before a request" in:
    val site = "https://wiki.example.org"
    served(_.copy(origins = Origins.Only(Set(site)))): server =>
      def before(origin: String) = sent(
        asked(server, "")
          .method("OPTIONS", BodyPublishers.noBody())
          .header("Origin", origin)
          .header("Access-Control-Request-Method", "POST")
          .header("Access-Control-Request-Headers", "content-type, api-user-agent")
          .header("Access-Control-Request-Private-Network", "true")
      )
      val answer = before(site)
      answer.statusCode shouldBe 204
      header(answer, "Access-Control-Allow-Origin") shouldBe Some(site)
      header(answer, "Access-Control-Allow-Methods") shouldBe Some("POST, GET, HEAD")
      header(answer, "Access-Control-Allow-Headers") shouldBe Some("content-type, api-user-agent")
      header(answer, "Access-Control-Allow-Private-Network") shouldBe Some("true")
      before("https://example.net").statusCode shouldBe 403

  it should "refuse a body of more than 8 MiB, and one that it does not read" in:
    served(): server =>
      def post(kind: String, size: Int) = sent(
        asked(server, "")
          .header("Content-Type", kind)
          .POST(BodyPublishers.ofByteArray(Array.fill(size)('a'.toByte)))
      ).statusCode
      post("application/x-www-form-urlencoded", ApiServer.MostBody + 1) shouldBe 413
      post("application/json", 2) shouldBe 415
      post("multipart/form-data; boundary=x", 2) shouldBe 400

  it should "say that it closes the connection when it answers before the body has come" in:
    served(): server =>
      Using.resource(Socket("127.0.0.1", server.address.getPort)): socket =>
        socket.setSoTimeout(10.seconds.toMillis.toInt)
        val head = s"POST ${server.address.getPath} HTTP/1.1\r\nHost: localhost\r\n" +
          "Content-Type: application/json\r\nContent-Length: 2\r\n\r\n"
        socket.getOutputStream.write(head.getBytes(UTF_8))
        val answer = String(socket.getInputStream.readAllBytes(), UTF_8)
        answer should startWith("HTTP/1.1 415")
        answer should include("Connection: close\r\n")

  it should "refuse a body as soon as it is too large, also from a client that then stops" in:
    served(_.copy(idle = 2.seconds)): server =>
      Using.resource(Socket("127.0.0.1", server.address.getPort)): socket =>
        socket.setSoTimeout(10.seconds.toMillis.toInt)
        val head = s"POST ${server.address.getPath} HTTP/1.1\r\nHost: localhost\r\n" +
          "Content-Type: application/x-www-form-urlencoded\r\n" +
          s"Content-Length: ${ApiServer.MostBody + 10}\r\n\r\n"
        socket.getOutputStream.write(head.getBytes(UTF_8))
        socket.getOutputStream.write(Array.fill(ApiServer.MostBody + 1)('a'.toByte))
        val status = "HTTP/1.1 413"
        String(socket.getInputStream.readNBytes(status.length), UTF_8) shouldBe status

  it should "tell a client that stops in the middle of a body that its time is over" in:
    val told = AtomicBoolean(false)
    served(_.copy(idle = 300.millis), failed = _ => told.set(true)): server =>
      Using.resource(Socket("127.0.0.1", server.address.getPort)): socket =>
        socket.setSoTimeout(10.seconds.toMillis.toInt)
        val begun = s"POST ${server.address.getPath} HTTP/1.1\r\nHost: localhost\r\n" +
          "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: 100\r\n\r\nabc"
        socket.getOutputStream.write(begun.getBytes(UTF_8))
        val answer = String(socket.getInputStream.readAllBytes(), UTF_8)
        answer should startWith("HTTP/1.1 408")
        answer should endWith("the rest of the request did not come\n")
      told.get shouldBe false
      sent(asked(server, "format=json")).statusCode shouldBe 200

  it should "take no other paths and methods" in:
    served(): server =>
      val elsewhere = URI.create(server.address.toString.replace("/w/api.php", "/index.php"))
      sent(HttpRequest.newBuilder(elsewhere)).statusCode shouldBe 404
      sent(asked(server, "").DELETE()).statusCode shouldBe 405
      val head = sent(asked(server, Bold).method("HEAD", BodyPublishers.noBody()))
      (head.statusCode, head.body) shouldBe (200, "")

  it should "refuse a request when too many wait" in:
    val begun = CountDownLatch(1)
    val goOn = CountDownLatch(1)
    val slow = answering: _ =>
      begun.countDown()
      goOn.await()
    served(_.copy(atOnce = 1, waiting = 1), slow): server =>
      def later() = client.sendAsync(asked(server, "format=json").build(), BodyHandlers.ofString)
      val first = later()
      begun.await()
      val others = Vector(later(), later())
      val refused = CompletableFuture.anyOf(others*).get(10, TimeUnit.SECONDS)
      refused match
        case answer: HttpResponse[?] =>
          header(answer, "MediaWiki-API-Error") shouldBe Some("concurrency-limit")
        case other => fail(s"no answer: $other")
      goOn.countDown()
      val all = (first +: others).map(_.get(10, TimeUnit.SECONDS))
      all.count(header(_, "MediaWiki-API-Error").isEmpty) shouldBe 2

  it should "give up a request that takes too long, and interrupt it" in:
    val begun = CountDownLatch(1)
    val interrupted = CountDownLatch(1)
    val endless = answering: _ =>
      begun.countDown()
      try CountDownLatch(1).await()
      catch
        case e: InterruptedException =>
          interrupted.countDown()
          throw e
    served(_.copy(within = 50.millis), endless): server =>
      def isGivenUp() =
        val answer = sent(asked(server, "action=parse&format=json"))
        header(answer, "MediaWiki-API-Error") shouldBe Some("mediawiki4s-timeout")
      isGivenUp()
      // On a busy computer the time may be over before the work has begun, which leaves nothing to
      // interrupt: then it is asked again.
      val limit = 10.seconds.fromNow
      while begun.getCount > 0 && limit.hasTimeLeft() do isGivenUp()
      interrupted.await(10, TimeUnit.SECONDS) shouldBe true

  it should "tell a failure without what it says" in:
    val told = AtomicBoolean(false)
    val broken = answering(_ => throw IllegalStateException("ExampleUser"))
    served(identity, broken, _ => told.set(true)): server =>
      val answer = sent(asked(server, "action=parse&format=json"))
      header(answer, "MediaWiki-API-Error") shouldBe
        Some("internal_api_error_IllegalStateException")
      answer.body should not include "ExampleUser"
      told.get shouldBe true

  it should "tell that the wiki is not there when not even an error can be written" in:
    val gone = new Answers:
      def answer(params: Vector[(String, String)], until: Deadline) =
        throw IllegalStateException("ExampleUser")
      def refusal(params: Vector[(String, String)], code: String, text: String) =
        throw IllegalStateException("ExampleUser")
    served(identity, gone): server =>
      val answer = sent(asked(server, "action=parse"))
      answer.statusCode shouldBe 502
      answer.body should not include "ExampleUser"

  it should "let an answer take longer than a client may be silent" in:
    val slow = answering(_ => Thread.sleep(600))
    served(_.copy(idle = 200.millis), slow): server =>
      sent(asked(server, "format=json")).statusCode shouldBe 200

  it should "refuse a body for which there is no room, until another is answered" in:
    val begun = CountDownLatch(1)
    val goOn = CountDownLatch(1)
    val slow = answering: _ =>
      begun.countDown()
      goOn.await()
    def post(server: ApiServer) = asked(server, "")
      .header("Content-Type", "application/x-www-form-urlencoded")
      .POST(BodyPublishers.ofString("a=12345678"))
    served(_.copy(room = 15), slow): server =>
      val first = client.sendAsync(post(server).build(), BodyHandlers.ofString)
      begun.await()
      sent(post(server)).statusCode shouldBe 503
      goOn.countDown()
      first.get(10, TimeUnit.SECONDS).statusCode shouldBe 200
      sent(post(server)).statusCode shouldBe 200
    served(_.copy(room = 5)): server =>
      sent(post(server)).statusCode shouldBe 503

  it should "know itself by an origin without the port that http has" in:
    val workers = Workers(1, 1, 1.minute)
    def statusOf(port: Int, origin: String) =
      val headers = Map("Host" -> "localhost", "Origin" -> origin)
      val asked = Asked("GET", "/w/api.php", Some("format=json"), headers.get, _ => None)
      Requests(Whole, workers, Options, port, _ => ()).answer(asked).status
    try
      statusOf(80, "http://localhost") shouldBe 200
      statusOf(8100, "http://localhost") shouldBe 403
      statusOf(8100, "http://localhost:8100") shouldBe 200
    finally workers.stop()

  it should "not wait for a wiki that does not come to tell even an error" in:
    val silent = new Answers:
      def answer(params: Vector[(String, String)], until: Deadline) =
        throw IllegalStateException("ExampleUser")
      def refusal(params: Vector[(String, String)], code: String, text: String) =
        CountDownLatch(1).await()
        api.refusal(params, code, text)
    served(identity, silent): server =>
      sent(asked(server, "action=parse").timeout(10.seconds.toJava)).statusCode shouldBe 502

  it should "tell that a port is taken" in:
    served(): server =>
      a[BindException] should be thrownBy
        served(_.copy(port = server.address.getPort))(_ => fail("two on one port"))

private object ApiServerSpec:

  val api: WikitextApi = CasesWiki.api

  val Whole: Answers = RecordedWiki.ofApi(api)

  /** Does `first`, then answers with an empty object. */
  def answering(first: Vector[(String, String)] => Unit): Answers = new Answers:
    export api.refusal
    def answer(params: Vector[(String, String)], until: Deadline): ApiAnswer =
      first(params)
      ApiAnswer(ujson.Obj(), None, Vector.empty)

  val Options: ServerOptions = ServerOptions(
    address = "127.0.0.1",
    port = 0,
    hosts = Set("127.0.0.1", "localhost"),
    origins = Origins.Only(Set.empty),
    atOnce = 2,
    waiting = 4,
    within = 1.minute,
    idle = 30.seconds,
    room = 64 << 20
  )

  def served(
      change: ServerOptions => ServerOptions = identity,
      answers: Answers = Whole,
      failed: Throwable => Unit = _ => ()
  )(use: ApiServer => Any): Unit =
    val server = ApiServer.start(answers, change(Options), failed)
    try use(server): Unit
    finally server.stop()

  /** The status for a request with the `Host` that is given, which the JDK's client does not send.
    */
  def statusOf(server: ApiServer, host: String): Int =
    raw(server, s"GET ${server.address.getPath}?format=json HTTP/1.1", host).split(' ')(1).toInt

  /** The whole answer to a request whose first line is `line`, sent as it is. */
  def raw(server: ApiServer, line: String, host: String): String =
    Using.resource(Socket("127.0.0.1", server.address.getPort)): socket =>
      val request = s"$line\r\nHost: $host\r\nConnection: close\r\n\r\n"
      socket.getOutputStream.write(request.getBytes(UTF_8))
      String(socket.getInputStream.readAllBytes(), UTF_8)
