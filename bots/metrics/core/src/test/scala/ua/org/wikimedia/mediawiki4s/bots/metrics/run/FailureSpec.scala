package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.io.IOException
import java.net.ConnectException

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.{SttpClientException, UriContext, basicRequest}
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.NotAnswering
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{HashtagToolNotAnswering, WikiRefused}
import ua.org.wikimedia.mediawiki4s.{ApiError, HttpError, RetriesExhausted}

class FailureSpec extends AnyFlatSpec with Matchers:

  private val Request = basicRequest.get(uri"https://example.org/")

  private val Unreached =
    SttpClientException.ConnectException(Request, ConnectException("example.org"))

  "A failure" should "be a wiki's when the wiki could not be read or did not answer" in {
    val refused = new WikiRefused {}
    val errors = Vector(
      HttpError(503, None, "") -> "HttpError(503)",
      ApiError("internal_api_error", "made up") -> "ApiError(internal_api_error)",
      RetriesExhausted(4, HttpError(503, None, "")) -> "RetriesExhausted(4, HttpError(503))",
      Unreached -> "ConnectException",
      SttpClientException.ReadException(Request, IOException("cut")) -> "ReadException",
      NotAnswering("xx.wikipedia", HttpError(503, None, "")) -> "on xx.wikipedia: HttpError(503)"
    )
    for (error, why) <- errors do
      withClue(s"$why: ")(Failure.of(error) shouldBe Failure(why, FailureKind.Wiki))
    Failure.of(refused).kind shouldBe FailureKind.Wiki
  }

  it should "be another when no wiki is at fault, or none is known to be" in {
    val errors = Vector(
      IOException("full") -> "IOException",
      IllegalStateException("a fault") -> "IllegalStateException",
      HashtagToolNotAnswering("502", None) -> "HashtagToolNotAnswering(502)"
    )
    for (error, why) <- errors do
      withClue(s"$why: ")(Failure.of(error) shouldBe Failure(why, FailureKind.Other))
  }
