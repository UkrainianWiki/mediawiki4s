package ua.org.wikimedia.mediawiki4s

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.duration.*

class WikiErrorSpec extends AnyFlatSpec with Matchers:

  "ApiError" should "keep the two-argument form and its message" in {
    ApiError("badtoken", "Invalid CSRF token.").getMessage shouldBe "badtoken: Invalid CSRF token."
    ApiError("x", "y") shouldBe ApiError("x", "y", None, ujson.Null, Nil)
  }

  "RetriesExhausted" should "carry the last failure as its cause" in {
    val last = HttpError(429, None, "")
    val error = RetriesExhausted(10, last)
    error.getCause shouldBe last
    error.getMessage shouldBe "gave up after 10 attempts"
  }

  "HttpError.parseRetryAfter" should "read seconds and an HTTP date, and reject anything else" in {
    val now = Instant.parse("2026-01-01T00:00:00Z")
    HttpError.parseRetryAfter("7", now) shouldBe Some(7.seconds)
    HttpError.parseRetryAfter("Thu, 01 Jan 2026 00:00:30 GMT", now) shouldBe Some(30.seconds)
    HttpError.parseRetryAfter("Wed, 31 Dec 2025 23:59:00 GMT", now) shouldBe Some(0.seconds)
    HttpError.parseRetryAfter("soon", now) shouldBe None
  }
