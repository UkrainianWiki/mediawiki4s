package ua.org.wikimedia.mediawiki4s.api

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import sttp.capabilities.Effect
import sttp.client4.{basicRequest, Backend, GenericRequest, Response, UriContext}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{ApiError, HttpError}
import ua.org.wikimedia.mediawiki4s.testkit.*

class PipelineSessionSpec extends AnyFlatSpec with Matchers:
  import PipelineTesting.*

  private val endpoint = TestWiki.config.endpoint.toString

  "run" should "send back the cookies the wiki set" in {
    val (pipeline, backend, _) = fixture(
      qStep(Reply.jsonWithCookies("{}", "examplewiki_session=s1; path=/; HttpOnly")),
      qStep(ok)
    )()
    pipeline.run(q)
    pipeline.run(q)
    backend.sent(0).headers.get("cookie") shouldBe None
    backend.sent(1).headers("cookie") shouldBe "examplewiki_session=s1"
    backend.assertExhausted()
  }

  it should "drop the cookies of an answer that arrives after the jar was cleared" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      qStep(Reply.jsonWithCookies("{}", "examplewiki_session=s1; path=/; HttpOnly")),
      qStep(ok)
    )
    val held = Held(scripted)
    val gate = held.hold(1)
    val pipeline = new Pipeline(TestWiki.config, held, VirtualTime[Future])
    val inFlight = pipeline.run(q)
    held.nextSend() shouldBe 1
    Await.result(pipeline.cookies.modify(jar => (jar.cleared, ())), 5.seconds)
    gate.success(())
    Await.result(inFlight, 5.seconds)
    Await.result(pipeline.cookies.get, 5.seconds).header(Instant.now()) shouldBe None
    Await.result(pipeline.run(q), 5.seconds)
    scripted.sent(1).headers.get("cookie") shouldBe None
    scripted.assertExhausted()
  }

  it should "keep a cookie that came with a 429 and send it on the retry" in {
    val (pipeline, backend, _) = fixture(
      qStep(
        Reply.status(429, "", Seq("Retry-After" -> "1", "Set-Cookie" -> "example-uniq=u1; Path=/"))
      ),
      qStep(ok)
    )()
    pipeline.run(q).batchComplete shouldBe true
    backend.sent(1).headers("cookie") shouldBe "example-uniq=u1"
    backend.assertExhausted()
  }

  it should "send the bearer header on every request once set, together with cookies" in {
    val (pipeline, backend, _) =
      fixture(qStep(Reply.jsonWithCookies("{}", "example-uniq=u1")), qStep(ok))()
    pipeline.bearer.modify(_ => (Some("example-access-token"), ()))
    pipeline.run(q)
    pipeline.run(q)
    backend.sent.map(_.headers("authorization")) shouldBe Vector.fill(2)(
      "Bearer example-access-token"
    )
    backend.sent(1).headers("cookie") shouldBe "example-uniq=u1"
    backend.assertExhausted()
  }

  it should "keep the cookies of two pipelines apart" in {
    val (first, firstBackend, _) =
      fixture(qStep(Reply.jsonWithCookies("{}", "examplewiki_session=s1")), qStep(ok))()
    val (second, secondBackend, _) = fixture(qStep(ok))()
    first.run(q)
    second.run(q)
    first.run(q)
    secondBackend.sent.head.headers.get("cookie") shouldBe None
    firstBackend.sent(1).headers("cookie") shouldBe "examplewiki_session=s1"
    firstBackend.assertExhausted()
    secondBackend.assertExhausted()
  }

  it should "fail a POST answered with a redirect, naming only the status and the host" in {
    val location = "https://other.example.org/w/api.php?token=example-redirect-token"
    val (pipeline, backend, time) = fixture(
      qStep(Reply.jsonWithCookies("{}", "examplewiki_session=s1")),
      Step.api("action" -> "purge")(Reply.status(307, "", Seq("Location" -> location)))
    )()
    pipeline.run(q)
    val e = intercept[HttpError](pipeline.run(ApiRequest("purge", write = true)))
    e.status shouldBe 307
    e.getMessage should include("307")
    e.body should include("other.example.org")
    Seq[String](e.getMessage, e.body).foreach { text =>
      text should not include "example-redirect-token"
      text should not include "/w/api.php"
    }
    backend.sent should have size 2
    backend.sent.map(_.uri.takeWhile(_ != '?')) shouldBe Vector.fill(2)(endpoint)
    backend.sent(1).followRedirects shouldBe false
    time.slept shouldBe empty
    backend.assertExhausted()
  }

  it should "let the HTTP client follow redirects of a GET and of no request with a body" in {
    val bytes = Array[Byte](1, 2, 3)
    val (pipeline, backend, _) = fixture(
      qStep(ok),
      Step.api("action" -> "parse")(ok),
      Step.api("action" -> "upload")(ok)
    )()
    pipeline.run(q)
    pipeline.run(ApiRequest("parse", post = true))
    pipeline.run(
      ApiRequest("upload", files = Vector(FilePart("file", "Example.png", "image/png", bytes)))
    )
    backend.sent.map(r => (r.method, r.followRedirects)) shouldBe
      Vector(("GET", true), ("POST", false), ("POST", false))
    backend.assertExhausted()
  }

  it should "keep a cookie that came with a MediaWiki error body and send it next" in {
    val error = """{"errors":[{"code":"badvalue","text":"bad","module":"main"}]}"""
    val (pipeline, backend, _) = fixture(
      qStep(Reply.jsonWithCookies(error, "examplewiki_session=s1")),
      qStep(ok)
    )()
    intercept[ApiError](pipeline.run(q)).code shouldBe "badvalue"
    pipeline.run(q)
    backend.sent(1).headers("cookie") shouldBe "examplewiki_session=s1"
    backend.assertExhausted()
  }

  it should "name the endpoint host for a relative Location, and say when there is none" in {
    def refused(headers: (String, String)*): HttpError =
      val (pipeline, _, _) =
        fixture(Step.api("action" -> "purge")(Reply.status(302, "", headers)))()
      intercept[HttpError](pipeline.run(ApiRequest("purge", write = true)))
    val relative = refused("Location" -> "/w/index.php?token=example-redirect-token")
    relative.body should include("host example.org")
    relative.body should not include "example-redirect-token"
    refused().body should include("no Location")
    val unreadable = refused("Location" -> "https://other.example.org:example-secret-port/")
    unreadable.body should include("unreadable")
    unreadable.body should not include "example-secret-port"
  }

  /** Answers from `scripted`, as if from `host`, with `history` as the redirects followed. */
  private def answeringFrom(
      scripted: ScriptedBackend[Identity],
      host: String,
      redirectsFollowed: Int
  ): Backend[Identity] =
    val elsewhere = basicRequest.get(uri"https://$host/w/api.php").onlyMetadata
    new Backend[Identity]:
      val monad: MonadError[Identity] = scripted.monad
      def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
        val response = scripted.send(request)
        response.copy(request = elsewhere, history = List.fill(redirectsFollowed)(response))
      def close(): Unit = ()

  it should "store no cookie from an answer that came from another host after a redirect" in {
    val scripted = ScriptedBackend.sync(
      qStep(Reply.jsonWithCookies("{}", "elsewhere=x1")),
      qStep(ok)
    )
    val backend = answeringFrom(scripted, "other.example.org", redirectsFollowed = 1)
    val pipeline = new Pipeline(TestWiki.config, backend, VirtualTime[Identity])
    pipeline.run(q)
    pipeline.run(q)
    scripted.sent(1).headers.get("cookie") shouldBe None
    scripted.assertExhausted()
  }

  it should "store the cookies of an answer without redirects, whatever its request metadata" in {
    val scripted = ScriptedBackend.sync(
      qStep(Reply.jsonWithCookies("{}", "examplewiki_session=s1")),
      qStep(ok)
    )
    val backend = answeringFrom(scripted, "example.com", redirectsFollowed = 0)
    val pipeline = new Pipeline(TestWiki.config, backend, VirtualTime[Identity])
    pipeline.run(q)
    pipeline.run(q)
    scripted.sent(1).headers("cookie") shouldBe "examplewiki_session=s1"
    scripted.assertExhausted()
  }
