package ua.org.wikimedia.mediawiki4s.bots

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.modules.{DeleteError, EditError, RevisionDeleteError}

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
        "NotAllowed(permissiondenied)",
      RevisionDeleteError.Other(ApiError("badparams", secret, data = ujson.Str(secret))) ->
        "Other(badparams)",
      DeleteError.Other(HttpError(502, None, secret)) -> "Other(HttpError(502))",
      DeleteError.Other(DecodeError(secret, RuntimeException(secret))) -> "Other(DecodeError)"
    )
    for (error, expected) <- cases do
      val text = SafeError.describe(error)
      text should not include "Example Street"
      text shouldBe expected
  }

  it should "give the code of a bot's own error, withheld as any other" in {
    final class ExampleToolDown(val code: String)
        extends RuntimeException(secret)
        with SafeError.Coded
    SafeError.describe(ExampleToolDown("502")) shouldBe "ExampleToolDown(502)"
    SafeError.describe(ExampleToolDown(s"at $secret")) shouldBe "ExampleToolDown(withheld)"
  }

  it should "withhold a server-supplied code that is not a plain identifier" in {
    val odd = s"badvalue $secret"
    val cases: Seq[(Throwable, String)] = Seq(
      ApiError(odd, "text") -> "ApiError(withheld)",
      ApiError("x" * 65, "text") -> "ApiError(withheld)",
      ApiError("", "text") -> "ApiError(withheld)",
      ApiError("abusefilter-disallowed:1.x_y", "text") -> "ApiError(abusefilter-disallowed:1.x_y)",
      RetriesExhausted(2, ApiError(odd, "text")) -> "RetriesExhausted(2, ApiError(withheld))",
      LoginFailed(odd, None) -> "LoginFailed(withheld)",
      RevisionDeleteError.NotAllowed(odd, "text") -> "NotAllowed(withheld)",
      RevisionDeleteError.Other(ApiError(odd, "text")) -> "Other(withheld)"
    )
    for (error, expected) <- cases do SafeError.describe(error) shouldBe expected
    SafeError.code(odd) shouldBe SafeError.Withheld
    SafeError.code("ipb_hide_invalid") shouldBe "ipb_hide_invalid"
  }
