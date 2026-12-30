package ua.org.wikimedia.mediawiki4s.oracle.scan

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import java.net.ConnectException

import sttp.client4.SttpClientException
import sttp.client4.basicRequest
import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.modules.{BlockError, EditError, ModuleUnavailable}
import ua.org.wikimedia.mediawiki4s.modules.RevisionDeleteError
import ua.org.wikimedia.mediawiki4s.oracle.Catalogue
import ua.org.wikimedia.mediawiki4s.testkit.{Reply, ScriptedBackend, Step, TestWiki}
import ua.org.wikimedia.mediawiki4s.{
  ApiError,
  DecodeError,
  HttpError,
  LoginFailed,
  RetriesExhausted,
  Wiki
}

class SeedAttemptsSpec extends AnyFlatSpec with Matchers:

  private val Ok = 200
  private val ServerError = 500
  private val Attempts = 3

  private val BadValue =
    """{"errors":[{"code":"badvalue","text":"Unrecognized value.","module":"main"}]}"""

  private def exchange(params: (String, String)*): Exchange =
    Exchange("POST", params.toVector, Some(Ok), Some("{}"))

  private val read = Some(exchange("action" -> "query", "list" -> "recentchanges"))

  "SeedAttempts.strict" should "rethrow the failure unchanged" in {
    val failure = IllegalStateException("not saved")
    val attempts = SeedAttempts.strict()
    val thrown = the[IllegalStateException] thrownBy attempts.attempt("ordinary page") {
      throw failure
    }
    thrown should be theSameInstanceAs failure
    attempts.attempt("ordinary page")(1) shouldBe Some(1)
    attempts.gaps shouldBe empty
  }

  "SeedAttempts.tolerant" should "record a gap with the states, the layer, the code and the last exchange" in {
    val scripted = ScriptedBackend.sync(
      Step.api("action" -> "revisiondelete", "ids" -> "1")(Reply.json(BadValue))
    )
    val log = ExchangeLog(scripted)
    val wiki = Wiki(TestWiki.config, log)
    val attempts = SeedAttempts.tolerant(log)
    attempts.attempt(Catalogue.TextHidden.name, Catalogue.TextHidden) {
      wiki.request(ApiRequest("revisiondelete", "ids" -> Single("1")))
    } shouldBe None
    scripted.assertExhausted()
    val sent = log.last
    sent.map(_.params.toMap.get("action")) shouldBe Some(Some("revisiondelete"))
    sent.flatMap(_.status) shouldBe Some(Ok)
    attempts.gaps shouldBe Vector(
      SeedGap(
        Vector(Catalogue.TextHidden),
        "text hidden",
        Layer.Write,
        Some("badvalue"),
        "ApiError: badvalue: Unrecognized value.",
        sent
      )
    )
  }

  it should "keep a step's result, and no exchange of an earlier step for a step that sent none" in {
    val scripted = ScriptedBackend.sync(
      Step.api("action" -> "query", "list" -> "recentchanges")(Reply.json("""{"query":{}}"""))
    )
    val log = ExchangeLog(scripted)
    val wiki = Wiki(TestWiki.config, log)
    val attempts = SeedAttempts.tolerant(log)
    val answered = attempts.attempt("changes") {
      wiki.request(ApiRequest("query", "list" -> Single("recentchanges")))
    }
    answered.map(_.body) shouldBe Some(ujson.Obj("query" -> ujson.Obj()))
    attempts.attempt("search index", Catalogue.OrdinaryPage, Catalogue.Linking) {
      throw IllegalStateException("pages still left")
    } shouldBe None
    attempts.gaps shouldBe Vector(
      SeedGap(
        Vector(Catalogue.OrdinaryPage, Catalogue.Linking),
        "search index",
        Layer.Seeding,
        None,
        "IllegalStateException: pages still left",
        None
      )
    )
    scripted.assertExhausted()
  }

  "Layer.of" should "name the session for a failed login and for a token fetch's decode failure" in {
    Layer.of(LoginFailed("Failed", Some("Incorrect password.")), None) shouldBe Layer.Session
    val tokens = Some(exchange("action" -> "query", "meta" -> "tokens", "type" -> "csrf"))
    Layer.of(DecodeError("no csrftoken", IllegalStateException("missing")), tokens) shouldBe
      Layer.Session
    val both = Some(exchange("action" -> "query", "meta" -> "\u001fuserinfo\u001ftokens"))
    Layer.of(DecodeError("no token", IllegalStateException("missing")), both) shouldBe
      Layer.Session
    Layer.of(HttpError(ServerError, None, ""), Some(exchange("action" -> "login"))) shouldBe
      Layer.Session
    Layer.of(ApiError("assertnameduserfailed", "Not ExampleUser."), read) shouldBe Layer.Session
    Layer.of(ApiError("badtoken", "Invalid CSRF token."), None) shouldBe Layer.Session
  }

  it should "name the pipeline for an answer that is not JSON and for HTTP 500" in {
    val notJson =
      Exchange("GET", Vector("action" -> "query"), Some(Ok), Some("<html>Fatal</html>"))
    val error = DecodeError("the response is not JSON", IllegalArgumentException("<html>"))
    Layer.of(error, Some(notJson)) shouldBe Layer.Pipeline
    Layer.of(HttpError(ServerError, None, "Internal error"), read) shouldBe Layer.Pipeline
    Layer.of(RetriesExhausted(Attempts, ApiError("maxlag", "lagged")), read) shouldBe
      Layer.Pipeline
    val transport = SttpClientException.ConnectException(
      basicRequest.get(Uri.unsafeParse("http://localhost/api.php")),
      ConnectException("refused")
    )
    Layer.of(transport, None) shouldBe Layer.Pipeline
  }

  it should "name the write for a typed write's ModuleError" in {
    val other = RevisionDeleteError.Other(ApiError("badvalue", "Unrecognized value."))
    Layer.of(other, None) shouldBe Layer.Write
    SeedAttempts.code(other) shouldBe Some("badvalue")
    Layer.of(EditError.Blocked("blocked"), None) shouldBe Layer.Write
    Layer.of(BlockError.HideTooManyEdits("too many"), None) shouldBe Layer.Write
  }

  it should "name the write for an API error of a write's request, by its action or its token" in {
    val badValue = ApiError("badvalue", "Unrecognized value.")
    Layer.of(badValue, Some(exchange("action" -> "unblock", "token" -> "<redacted>"))) shouldBe
      Layer.Write
    Layer.of(badValue, Some(exchange("action" -> "purge", "titles" -> "A"))) shouldBe Layer.Write
    Layer.of(badValue, read) shouldBe Layer.Seeding
    Layer.of(badValue, None) shouldBe Layer.Seeding
    Layer.of(ModuleUnavailable("query+search"), read) shouldBe Layer.Seeding
  }

  it should "name the seeding for its own timeout" in {
    Layer.of(IllegalStateException("rows still left after PT30S"), read) shouldBe Layer.Seeding
  }
