package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.duration.*
import scala.jdk.CollectionConverters.*

import com.sun.net.httpserver.HttpServer
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*

import ua.org.wikimedia.mediawiki4s.{DecodeError, HttpError, UserAgent, WikiError}

class AskedWikiSpec extends AnyFlatSpec with Matchers:

  private def soon = 30.seconds.fromNow

  /** Asks a server that answers `status` and `body`: the answer, the headers and the form that the
    * server got.
    */
  private def asked(status: Int, body: String)(
      use: AskedWiki => Any
  ): (Map[String, String], String) =
    val got = AtomicReference((Map.empty[String, String], ""))
    val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    http.createContext(
      "/",
      exchange =>
        val headers = exchange.getRequestHeaders.asScala.map((k, v) => k.toLowerCase -> v.get(0))
        got.set((headers.toMap, String(exchange.getRequestBody.readAllBytes(), UTF_8)))
        val bytes = body.getBytes(UTF_8)
        exchange.sendResponseHeaders(status, bytes.length.toLong)
        exchange.getResponseBody.write(bytes)
        exchange.close()
    )
    http.start()
    val backend = DefaultSyncBackend()
    try
      val endpoint = uri"http://127.0.0.1:${http.getAddress.getPort}/w/api.php"
      use(AskedWiki(endpoint, backend, UserAgent("Example/1.0"))): Unit
      got.get
    finally
      backend.close()
      http.stop(0)

  "The wiki" should "get the parameters of the request and nothing else of the client" in:
    val (headers, form) = asked(200, """{"query":{}}"""): wiki =>
      val answer =
        wiki.answer(Vector("action" -> "query", "origin" -> "*", "titles" -> "А|Б"), soon)
      (answer.json, answer.errorCode) shouldBe (ujson.Obj("query" -> ujson.Obj()), None)
    HttpQuestion.form(form) shouldBe Some(Vector("action" -> "query", "titles" -> "А|Б"))
    headers("user-agent") shouldBe "Example/1.0"
    headers("promise-non-write-api-action") shouldBe "true"
    headers.keySet should contain noneOf ("cookie", "authorization", "origin")

  it should "tell its errors in both of their forms" in:
    asked(200, """{"error":{"code":"a"}}"""): wiki =>
      wiki.answer(Vector.empty, soon).errorCode shouldBe Some("a")
    asked(200, """{"errors":[{"code":"b"}]}"""): wiki =>
      wiki.answer(Vector.empty, soon).errorCode shouldBe Some("b")

  it should "fail when it gives no answer of the API" in:
    asked(503, "busy")(wiki => an[HttpError] should be thrownBy wiki.answer(Vector.empty, soon))
    asked(302, "")(wiki => an[HttpError] should be thrownBy wiki.answer(Vector.empty, soon))
    asked(200, "<html>")(wiki => a[DecodeError] should be thrownBy wiki.answer(Vector.empty, soon))
    val nobody =
      AskedWiki(uri"http://127.0.0.1:1/w/api.php", DefaultSyncBackend(), UserAgent("Example/1.0"))
    a[WikiError] should be thrownBy nobody.answer(Vector.empty, soon)
    for error <- Vector("null", "\"x\"", "{\"code\":7}") do
      asked(200, s"{\"error\":$error}"): wiki =>
        a[DecodeError] should be thrownBy wiki.answer(Vector.empty, soon)
    asked(200, """{"errors":[null]}"""): wiki =>
      a[DecodeError] should be thrownBy wiki.answer(Vector.empty, soon)
    asked(200, "[]")(wiki => a[DecodeError] should be thrownBy wiki.answer(Vector.empty, soon))

  it should "be given up a little before the time of the request is over" in:
    val silent = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val goOn = CountDownLatch(1)
    silent.createContext("/", _ => goOn.await())
    silent.start()
    try
      val endpoint = uri"http://127.0.0.1:${silent.getAddress.getPort}/w/api.php"
      val wiki = AskedWiki(endpoint, DefaultSyncBackend(), UserAgent("Example/1.0"))
      val until = 1200.millis.fromNow
      a[WikiError] should be thrownBy wiki.answer(Vector.empty, until)
      until.hasTimeLeft() shouldBe true
      a[WikiError] should be thrownBy wiki.answer(Vector.empty, 500.millis.fromNow)
    finally
      goOn.countDown()
      silent.stop(0)
