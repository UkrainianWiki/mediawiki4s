package ua.org.wikimedia.mediawiki4s.bots

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.modules.{EditError, RevisionDeleteError}

class SafeErrorSpec extends AnyFlatSpec with Matchers:

  private val secret = "1 Example Street"

  "SafeError" should "never show what an error carries" in {
    val cases: Seq[(Throwable, String)] = Seq(
      ApiError("badvalue", s"Unrecognized value $secret", data = ujson.Obj("x" -> secret)) ->
        "ApiError(badvalue)",
      HttpError(502, None, s"<p>$secret</p>") -> "HttpError(502)",
      DecodeError(secret, RuntimeException(secret)) -> "DecodeError",
      RetriesExhausted(3, ApiError("maxlag", secret)) -> "RetriesExhausted(3, ApiError(maxlag))",
      EditError.Conflict(secret) -> "Conflict",
      IllegalStateException(secret) -> "IllegalStateException",
      LoginFailed("Failed", Some(secret)) -> "LoginFailed(Failed)",
      RevisionDeleteError.NotAllowed("permissiondenied", secret) ->
        "NotAllowed(permissiondenied)"
    )
    for (error, expected) <- cases do
      val text = SafeError.describe(error)
      text should not include "Example Street"
      text shouldBe expected
  }
