package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.ApiMessage
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.apidocs.Limits
import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.session.UserInfo
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class DiagnoseSpec extends AnyFlatSpec with Matchers:

  private val facts = Facts.default

  private def query(params: (String, String)*): ApiRequest =
    ApiRequest("query", params.map((name, value) => name -> ParamValue.Single(value))*)

  private val members = query("list" -> "categorymembers", "cmtitle" -> "Category:Example")

  private val sideways = query(
    "list" -> "categorymembers",
    "cmtitle" -> "Category:Example",
    "cmdir" -> "sideways"
  )

  private val titles51 =
    ApiRequest("query", "titles" -> ParamValue.Multi((1 to 51).map(n => s"Page $n")))

  "Diagnose.before" should "find nothing in a request the recorded parameters accept" in {
    Diagnose.before(members, facts, Limits.Low) shouldBe empty
    Diagnose.refused(members, facts, Limits.Low) shouldBe false
  }

  it should "give one finding's summary per line, and say whether the wiki would refuse it" in {
    val lines = Diagnose.before(sideways, facts, Limits.Low)
    lines.size shouldBe 1
    lines.head should startWith("Refused cmdir (query+categorymembers): ")
    lines.head should include("\"sideways\"")
    Diagnose.refused(sideways, facts, Limits.Low) shouldBe true
  }

  it should "count the values of a multi-value parameter against the limits given" in {
    Diagnose.refused(titles51, facts, Limits.Low) shouldBe true
    Diagnose.refused(titles51, facts, Limits.High) shouldBe false
  }

  it should "never show the value of a secret parameter, refused or not" in {
    val request =
      ApiRequest(
        "checktoken",
        "type" -> ParamValue.Single("csrf"),
        "maxtokenage" -> ParamValue.Single("s3cret-age")
      )
    val lines = Diagnose.before(request, facts, Limits.Low)
    lines.mkString("\n") should include("maxtokenage")
    lines.mkString("\n") should include("<redacted>")
    lines.mkString("\n") should not include "s3cret-age"
    Diagnose.refused(request, facts, Limits.Low) shouldBe true
  }

  "Diagnose.after" should "explain a validation error by the findings the wiki refuses" in {
    val error = ApiError(
      "badvalue",
      "Unrecognized value for parameter \"cmdir\".",
      Some("query+categorymembers")
    )
    Diagnose.after(error, sideways, facts, Limits.Low) shouldBe
      Diagnose.before(sideways, facts, Limits.Low)
  }

  it should "give the hint of a code of the table when nothing in the request explains it" in {
    val error = ApiError("permissiondenied", "You may not.")
    Diagnose.after(error, members, facts, Limits.Low) shouldBe
      Hints.forCode("permissiondenied").toVector
  }

  it should "give the hint of a validation code the request does not explain" in {
    val error = ApiError("missingtitle", "The page does not exist.")
    Diagnose.after(error, members, facts, Limits.Low) shouldBe
      Hints.forCode("missingtitle").toVector
  }

  it should "take the hint of the first code that has one, the main code first" in {
    def message(code: String) = ApiMessage(code, "", None, ujson.Null)
    val others = ApiError("nosuchthing", "", others = List(message("badtoken"), message("maxlag")))
    Diagnose.after(others, members, facts, Limits.Low) shouldBe
      Hints.forCode("badtoken").toVector
    val main = ApiError("editconflict", "", others = List(message("badtoken")))
    Diagnose.after(main, members, facts, Limits.Low) shouldBe
      Hints.forCode("editconflict").toVector
  }

  it should "give the warned findings of a validation error with no refused one, then a hint" in {
    // A module that enforces its range refuses what the docs, reading every range as clamped, warn.
    val huge = query("list" -> "allpages", "aplimit" -> "999999")
    val warned = Diagnose.before(huge, facts, Limits.Low)
    warned.head should startWith("Warned aplimit (query+allpages): out of range")
    Diagnose.after(ApiError("outofrange", "Too big."), huge, facts, Limits.Low) shouldBe warned
    val misspelt = query("list" -> "allpages", "apfrm" -> "B")
    Diagnose.after(ApiError("missingtitle", "Gone."), misspelt, facts, Limits.Low) shouldBe
      Diagnose.before(misspelt, facts, Limits.Low) ++ Hints.forCode("missingtitle").toVector
  }

  it should "say nothing for a code it does not know" in {
    Diagnose.after(ApiError("nosuchthing", "?"), members, facts, Limits.Low) shouldBe empty
  }

  "Diagnose.refused" should "read the severity of findings already made" in {
    Diagnose.refused(Diagnose.findings(sideways, facts, Limits.Low)) shouldBe true
    Diagnose.refused(Diagnose.findings(members, facts, Limits.Low)) shouldBe false
  }

  "Diagnose.limits" should "be high with --high-limits or a logged-in user with apihighlimits" in {
    val high =
      UserInfo(
        Some(UserId(1)),
        UserTarget.Name(UserName("ExampleBot")),
        Set("bot"),
        Set("apihighlimits"),
        Map.empty
      )
    val low = high.copy(rights = Set("read"))
    Diagnose.limits(highLimits = true, None) shouldBe Limits.High
    Diagnose.limits(highLimits = false, Some(high)) shouldBe Limits.High
    Diagnose.limits(highLimits = false, Some(low)) shouldBe Limits.Low
    Diagnose.limits(highLimits = false, None) shouldBe Limits.Low
  }
