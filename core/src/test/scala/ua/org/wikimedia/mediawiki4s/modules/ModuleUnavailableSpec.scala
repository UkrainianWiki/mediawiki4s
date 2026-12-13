package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.{ApiError, ApiMessage, HttpError}
import ua.org.wikimedia.mediawiki4s.api.ApiResponse

class ModuleUnavailableSpec extends AnyFlatSpec with Matchers:

  private def meta(path: String, name: String, group: ModuleGroup) =
    ModuleMeta(
      path,
      name,
      "",
      group,
      "Example",
      false,
      false,
      false,
      false,
      false,
      false,
      None,
      Vector.empty
    )

  private def warn(values: String*): ApiMessage = warnIn("query", values*)

  private def warnIn(module: String, values: String*) = ApiMessage(
    "unrecognizedvalues",
    "x",
    Some(module),
    ujson.Obj("values" -> ujson.Arr(values.map(ujson.Str(_))*))
  )

  "fromError" should "turn an unknown action into ModuleUnavailable and keep the cause" in {
    val m = meta("wbgetentities", "wbgetentities", ModuleGroup.Action)
    val e = ApiError("badvalue", "x", Some("main"))
    ModuleUnavailable.fromError(m)(e) shouldBe ModuleUnavailable("wbgetentities")
    ModuleUnavailable.fromError(m)(e).getCause shouldBe e
  }

  it should "leave a bad value of the module itself and other failures alone" in {
    val m = meta("wbgetentities", "wbgetentities", ModuleGroup.Action)
    val errors = List(
      ApiError("badvalue", "x", Some("wbgetentities")),
      ApiError("missingtitle", "x"),
      HttpError(500, None, "")
    )
    errors.foreach(e => ModuleUnavailable.fromError(m)(e) shouldBe theSameInstanceAs(e))
  }

  "check" should "throw only when the wiki did not recognise this module" in {
    val m = meta("query+globaluserinfo", "globaluserinfo", ModuleGroup.Meta)
    def response(warnings: ApiMessage*) = ApiResponse(ujson.Obj(), warnings.toList, None, true)
    the[ModuleUnavailable] thrownBy ModuleUnavailable.check(
      m,
      response(warn("globaluserinfo"))
    ) shouldBe ModuleUnavailable("query+globaluserinfo")
    ModuleUnavailable.check(m, response(warn("foo")))
    ModuleUnavailable.check(m, response())
    ModuleUnavailable.check(m, response(warnIn("main", "globaluserinfo")))
  }
