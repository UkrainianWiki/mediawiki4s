package ua.org.wikimedia.mediawiki4s.api

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.{ApiError, DecodeError, HttpError, TestFixtures}

class PipelineDecodingSpec extends AnyFlatSpec with Matchers:

  private def decode(body: String, status: Int = 200, retryAfter: Option[String] = None) =
    Pipeline.decode(status, retryAfter, body, Instant.parse("2026-01-01T00:00:00Z"))

  private def fx(directory: String, name: String) = TestFixtures.loadFixture(directory, name)

  "decode" should "return body, continuation and batchcomplete of a success" in {
    val r = decode(fx("/categorymembers", "page1")).toOption.get
    r.continuation.map(_.params) shouldBe Some(
      Map("cmcontinue" -> "page|TOKEN123|456", "continue" -> "||")
    )
    r.batchComplete shouldBe false
    r.body("query")("categorymembers").arr should have size 2
    val last = decode(fx("/categorymembers", "page2")).toOption.get
    (last.continuation, last.batchComplete) shouldBe (None, true)
  }

  it should "turn several errors with HTTP 200 into one ApiError that carries the rest" in {
    val e = decode(fx("/errors", "several")).left.toOption.get.asInstanceOf[ApiError]
    (e.code, e.module) shouldBe ("badvalue", Some("query"))
    e.info should include("bogus")
    e.data("values")(0).str shouldBe "bogus"
    val rest = e.others.map(m => (m.code, m.module, m.data))
    rest shouldBe List(("missingparam", Some("query+info"), ujson.Null))
  }

  it should "read a legacy single error object" in {
    val expected = Left(ApiError("invalidcategory", "The category name you entered is not valid."))
    decode(fx("/errors", "invalidcategory")) shouldBe expected
  }

  it should "collect warnings without failing" in {
    decode(fx("/warnings", "unrecognizedvalues")).toOption.get.warnings
      .map(w => (w.code, w.module)) shouldBe List(("unrecognizedvalues", Some("query")))
  }

  it should "report a status outside 2xx as HttpError with Retry-After parsed" in {
    val busy = Left(HttpError(429, Some(7.seconds), "<html>busy</html>"))
    decode("<html>busy</html>", 429, Some("7")) shouldBe busy
    decode("", 503) shouldBe Left(HttpError(503, None, ""))
  }

  it should "report a body that is not a JSON object as DecodeError" in {
    decode("<html>") shouldBe a[Left[?, ?]]
    decode("<html>").left.toOption.get shouldBe a[DecodeError]
    decode("[1]").left.toOption.get shouldBe a[DecodeError]
  }

  it should "treat an empty errors array as success" in {
    decode("""{"errors":[],"batchcomplete":true}""").isRight shouldBe true
  }
