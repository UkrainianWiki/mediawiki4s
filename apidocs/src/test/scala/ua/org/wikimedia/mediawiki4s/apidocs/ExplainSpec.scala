package ua.org.wikimedia.mediawiki4s.apidocs

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.ApiMessage
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Flag
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.apidocs.generated.CoreExamples
import ua.org.wikimedia.mediawiki4s.apidocs.generated.WikibaseExamples
import ua.org.wikimedia.mediawiki4s.apidocs.generated.WikimediaExamples
import ua.org.wikimedia.mediawiki4s.modules.generated.EditParams

class ExplainSpec extends AnyFlatSpec with Matchers:

  private lazy val docs = ApiDocs()

  /** The bare set (no text, a dynamic module, length bounds) before core. */
  private lazy val bare = ApiDocs(Vector("bare", "core"))

  /** A hand-written module with a closed enumeration that has an internal value. */
  private lazy val explain = ApiDocs(Vector("explain", "core"))

  private def param(path: String, wire: String): ParamDoc = param(docs, path, wire)

  private def param(in: ApiDocs, path: String, wire: String): ParamDoc =
    in.module(path).flatMap(_.parameter(wire)).get

  private def members(params: (String, ParamValue)*): ApiRequest =
    ApiRequest("query", (("list" -> Single("categorymembers")) +: params)*)

  private val bad =
    members("cmtitle" -> Single("Category:X"), "cmtype" -> Multi(Seq("page", "bogus")))

  private val valid = members(
    "cmtitle" -> Single("Category:X"),
    "cmtype" -> Multi(Seq("page", "subcat")),
    "cmlimit" -> Single("max")
  )

  "check" should "find a value outside a closed enumeration" in {
    Explain.check(
      ApiRequest(
        "query",
        Vector(
          "list" -> Single("categorymembers"),
          "cmtitle" -> Single("Category:X"),
          "cmtype" -> Multi(Seq("page", "bogus"))
        )
      ),
      docs
    ) shouldBe
      Vector(Finding.NotAllowed(param("query+categorymembers", "cmtype"), Vector("bogus")))
  }

  it should "mark a bad value of a multi-valued enumeration as warned: the server drops it" in {
    Explain.check(bad, docs).map(_.severity) shouldBe Vector(Severity.Warned)
    Explain.refusals(bad, docs) shouldBe empty
  }

  it should "mark a bad value of a single-valued enumeration as refused" in {
    val request = valid.param("cmsort", Single("bogus"))
    val finding = Finding.NotAllowed(param("query+categorymembers", "cmsort"), Vector("bogus"))
    Explain.check(request, docs) shouldBe Vector(finding)
    finding.severity shouldBe Severity.Refused
    Explain.refusals(request, docs) shouldBe Vector(finding)
  }

  it should "mark a number out of range as warned (clamped), one that is not whole as refused" in {
    val limit = param("query+categorymembers", "cmlimit")
    Finding.OutOfRange(limit, "5000").severity shouldBe Severity.Warned
    Finding.OutOfRange(limit, "0").severity shouldBe Severity.Warned
    Finding.OutOfRange(limit, "abc").severity shouldBe Severity.Refused
    Explain.refusals(valid.param("cmlimit", Single("5000")), docs) shouldBe empty
    Explain.refusals(valid.param("cmlimit", Single("abc")), docs) shouldBe
      Vector(Finding.OutOfRange(limit, "abc"))
  }

  it should "mark a namespace that is not a number as refused when single, warned when multi" in {
    Finding.OutOfRange(param("import", "namespace"), "main").severity shouldBe Severity.Refused
    Finding.OutOfRange(param("query+categorymembers", "cmnamespace"), "main").severity shouldBe
      Severity.Warned
  }

  it should "mark a text too long, a missing or too many values as refused" in {
    val title = param(bare, "query+categorymembers", "cmtitle")
    Finding.OutOfRange(title, "x" * 129).severity shouldBe Severity.Refused
    Finding.MissingRequired(title).severity shouldBe Severity.Refused
    Finding.TooManyValues(param("query", "titles"), 51, 50).severity shouldBe Severity.Refused
  }

  it should "mark an unknown parameter as warned: the server ignores it" in {
    Finding.UnknownParameter("cmtitel", Vector("cmtitle")).severity shouldBe Severity.Warned
    Explain.refusals(valid.param("cmtitel", Single("X")), docs) shouldBe empty
  }

  it should "leave the format module's parameters unchecked" in {
    val formatted = valid
      .param("formatversion", Single("2"))
      .param("utf8", Flag)
      .param("ascii", Flag)
      .param("callback", Single("f"))
    Explain.check(formatted, docs) shouldBe empty
    Explain.check(
      formatted.param("format", Single("xml")).param("xslt", Single("X")),
      docs
    ) shouldBe
      empty
    Explain
      .check(formatted.param("format", Single("json")).param("cmtitel", Single("X")), docs)
      .collect { case Finding.UnknownParameter(wire, _) => wire } shouldBe Vector("cmtitel")
  }

  it should "find an unknown parameter and suggest the nearest" in {
    val findings = Explain.check(members("cmtitel" -> Single("Category:X")), docs)
    findings should have size 1
    findings.head match
      case Finding.UnknownParameter(wire, suggestions) =>
        wire shouldBe "cmtitel"
        suggestions should contain("cmtitle")
        suggestions.size should be <= 3
      case other => fail(s"not an unknown parameter: $other")
  }

  it should "suggest only names within an edit distance of 2" in {
    Explain.check(members("zzzzzzzz" -> Single("1")), docs) shouldBe
      Vector(Finding.UnknownParameter("zzzzzzzz", Vector.empty))
  }

  it should "find a missing required parameter" in {
    Explain.check(ApiRequest("opensearch", "limit" -> Single("5")), docs) shouldBe
      Vector(Finding.MissingRequired(param("opensearch", "search")))
  }

  it should "find an empty value of a required text" in {
    Explain.check(ApiRequest("opensearch", "search" -> Single("")), docs) shouldBe
      Vector(Finding.MissingRequired(param("opensearch", "search")))
  }

  it should "find too many values" in {
    val titles = (1 to 51).map(i => s"Example $i")
    Explain.check(ApiRequest("query", "titles" -> Multi(titles)), docs) shouldBe
      Vector(Finding.TooManyValues(param("query", "titles"), 51, 50))
  }

  it should "count a multi-value given as one string as MediaWiki splits it" in {
    val titles = (1 to 51).map(i => s"Example $i").mkString("|")
    Explain.check(ApiRequest("query", "titles" -> Single(titles)), docs) shouldBe
      Vector(Finding.TooManyValues(param("query", "titles"), 51, 50))
  }

  it should "accept a valid request" in {
    Explain.check(valid, docs) shouldBe empty
  }

  it should "find a limit or an integer out of its range or not a whole number" in {
    val limit = param("query+categorymembers", "cmlimit")
    val pageid = param("query+categorymembers", "cmpageid")
    Explain.check(
      members(
        "cmtitle" -> Single("Category:X"),
        "cmlimit" -> Single("501"),
        "cmpageid" -> Single("1.5")
      ),
      docs
    ) shouldBe Vector(Finding.OutOfRange(limit, "501"), Finding.OutOfRange(pageid, "1.5"))
    Explain.check(
      members("cmtitle" -> Single("Category:X"), "cmlimit" -> Single("0")),
      docs
    ) shouldBe
      Vector(Finding.OutOfRange(limit, "0"))
  }

  it should "take a namespace as a whole number or the all specifier" in {
    val namespace = param("query+categorymembers", "cmnamespace")
    Explain.check(
      members("cmtitle" -> Single("Category:X"), "cmnamespace" -> Single("*")),
      docs
    ) shouldBe empty
    Explain.check(
      members("cmtitle" -> Single("Category:X"), "cmnamespace" -> Multi(Seq("0", "main"))),
      docs
    ) shouldBe Vector(Finding.OutOfRange(namespace, "main"))
  }

  it should "check a generator's parameters under its prefix" in {
    val request = ApiRequest(
      "query",
      "generator" -> Single("categorymembers"),
      "gcmtitle" -> Single("Category:X"),
      "gcmtype" -> Single("bogus")
    )
    Explain.check(request, docs) shouldBe
      Vector(Finding.NotAllowed(param("query+categorymembers", "cmtype"), Vector("bogus")))
    val typo = request.param("gcmtype", Single("page")).param("gcmtitel", Single("X"))
    val findings = Explain.check(typo, docs)
    findings.collect { case Finding.UnknownParameter(wire, s) =>
      wire -> s.contains("gcmtitle")
    } shouldBe
      Vector("gcmtitel" -> true)
  }

  it should "check the parameters of the main module" in {
    Explain.check(valid.param("assert", Single("nobody")), docs) shouldBe
      Vector(Finding.NotAllowed(param("main", "assert"), Vector("nobody")))
  }

  it should "leave the session's token to the session" in {
    Explain.check(EditParams().title("Example").text("Text").toRequest, docs) shouldBe empty
    Explain.check(ApiRequest("edit", "title" -> Single("Example")), docs) shouldBe
      Vector(Finding.MissingRequired(param("edit", "token")))
  }

  it should "accept an internal value of a closed enumeration" in {
    val request =
      ApiRequest("query", "list" -> Single("examplelist"), "exmode" -> Single("internal"))
    Explain.check(request, explain) shouldBe empty
    Explain.check(request.param("exmode", Single("other")), explain) shouldBe
      Vector(Finding.NotAllowed(param(explain, "query+examplelist", "exmode"), Vector("other")))
  }

  it should "use the lower bounds, those of a caller without apihighlimits" in {
    val count = param(explain, "query+examplelist", "excount")
    val ids = param(explain, "query+examplelist", "exids")
    val request = ApiRequest(
      "query",
      "list" -> Single("examplelist"),
      "excount" -> Single("11"),
      "exids" -> Multi(Seq("1", "2", "3"))
    )
    Explain.check(request, explain) shouldBe
      Vector(Finding.OutOfRange(count, "11"), Finding.TooManyValues(ids, 3, 2))
    Explain.check(request.param("excount", Single("-6")), explain) should contain(
      Finding.OutOfRange(count, "-6")
    )
    Explain.check(
      request.param("excount", Single("+10")).param("exids", Single("0")),
      explain
    ) shouldBe
      Vector(Finding.OutOfRange(ids, "0"))
  }

  it should "not require a templated parameter" in {
    Explain.check(ApiRequest("query", "list" -> Single("examplelist")), explain) shouldBe empty
    Explain.check(
      ApiRequest("query", "list" -> Single("examplelist"), "excontent-main" -> Single("x")),
      explain
    ) shouldBe empty
  }

  it should "check a module of a set without text" in {
    val title = param(bare, "query+categorymembers", "cmtitle")
    val request = members("cmtype" -> Multi(Seq("page", "hidden")), "cmfrobnicate" -> Flag)
    Explain.check(request, bare) shouldBe Vector(Finding.MissingRequired(title))
    Explain.check(request.param("cmtitle", Single("Category:X")), bare) shouldBe empty
  }

  it should "bound a value's length where the docs give one" in {
    val title = param(bare, "query+categorymembers", "cmtitle")
    val longInChars = "x" * 129
    val longInBytes = "\u0416" * 128
    Explain.check(members("cmtitle" -> Single("x" * 128)), bare) shouldBe empty
    Explain.check(members("cmtitle" -> Single(longInChars)), bare) shouldBe
      Vector(Finding.OutOfRange(title, longInChars))
    Explain.check(members("cmtitle" -> Single(longInBytes)), bare) shouldBe
      Vector(Finding.OutOfRange(title, longInBytes))
  }

  it should "not name a parameter of a module the docs do not know" in {
    Explain.check(
      ApiRequest("query", "list" -> Single("nosuchmodule"), "nsfoo" -> Single("1")),
      docs
    ) shouldBe empty
    Explain.check(
      valid.param("format", Single("json")).param("formatversion", Single("2")),
      docs
    ) shouldBe
      empty
  }

  it should "check nothing of an action the docs do not know" in {
    Explain.check(ApiRequest("nosuchaction", "anything" -> Single("1")), docs) shouldBe empty
  }

  /** Examples of MediaWiki's help that its own server refuses, with what the check finds and why.
    * Kept by hand.
    */
  private lazy val Invalid: Map[(String, Int), Vector[Finding]] = Map(
    // REL1_43 ApiEmailUser marks `subject` PARAM_REQUIRED, and its example sends none.
    ("emailuser", 0) -> Vector(Finding.MissingRequired(param("emailuser", "subject")))
  )

  it should "accept every compiled example of MediaWiki's help" in {
    val all = CoreExamples.all ++ WikibaseExamples.all ++ WikimediaExamples.all
    all.size should be >= 223
    val refused = all.flatMap { (path, i, query, build) =>
      val findings = Explain.check(build(), docs)
      Option.when(findings != Invalid.getOrElse((path, i), Vector.empty)) {
        s"$path #$i: $query: $findings"
      }
    }
    refused shouldBe empty
  }

  it should "list in Invalid only examples it has" in {
    val keys = (CoreExamples.all ++ WikibaseExamples.all ++ WikimediaExamples.all)
      .map((path, i, _, _) => (path, i))
      .toSet
    Invalid.keySet.diff(keys) shouldBe empty
  }

  private val badSort = valid.param("cmsort", Single("bogus"))
  private val badSortFinding =
    Finding.NotAllowed(param("query+categorymembers", "cmsort"), Vector("bogus"))

  "apply" should "explain a badvalue error" in {
    Explain(ApiError("badvalue", "…"), bad, docs).isEmpty shouldBe false
    Explain(ApiError("badvalue", "…"), badSort, docs) shouldBe
      Explanation(Vector(badSortFinding), Vector.empty)
  }

  it should "list warned findings apart from the causes" in {
    val request = badSort.param("cmtype", Multi(Seq("page", "bogus")))
    Explain(ApiError("badvalue", "…"), request, docs) shouldBe Explanation(
      Vector(badSortFinding),
      Vector(Finding.NotAllowed(param("query+categorymembers", "cmtype"), Vector("bogus")))
    )
    Explain(ApiError("badvalue", "…"), bad, docs).causes shouldBe empty
  }

  it should "explain an error whose code starts with unknown_" in {
    Explain(ApiError("unknown_action", "…"), badSort, docs).causes shouldBe Vector(badSortFinding)
  }

  it should "explain an unknown action as an unknown value of main's action" in {
    val action = param("main", "action")
    val explanation = Explain(ApiError("unknown_action", "…"), ApiRequest("qeury"), docs)
    explanation.warnings shouldBe empty
    explanation.causes match
      case Vector(Finding.UnknownValue(p, value, suggestions)) =>
        p shouldBe action
        value shouldBe "qeury"
        suggestions should contain("query")
        suggestions.size should be <= 3
      case other => fail(s"not one unknown value: $other")
    explanation.causes.map(_.severity) shouldBe Vector(Severity.Refused)
    Explain(ApiError("badvalue", "…", Some("main")), ApiRequest("qeury"), docs).causes should
      have size 1
  }

  it should "not call an action unknown for an error that is not about it" in {
    Explain(ApiError("badvalue", "…"), ApiRequest("qeury"), docs).isEmpty shouldBe true
    Explain(ApiError("missingparam", "…"), ApiRequest("qeury"), docs).isEmpty shouldBe true
  }

  it should "explain an error whose other messages hold a validation code" in {
    val others = List(ApiMessage("badvalue", "…", None, ujson.Null))
    Explain(ApiError("internal", "…", others = others), badSort, docs).causes shouldBe
      Vector(badSortFinding)
  }

  it should "say nothing for an error that is not about parameters" in {
    Explain(ApiError("permissiondenied", "…"), badSort, docs) shouldBe Explanation.Empty
  }

  it should "never read the error's text" in {
    Explain(ApiError("badvalue", "cmtitle"), valid, docs) shouldBe Explanation.Empty
  }

  "ValidationCodes" should "hold the codes of parameter validation" in {
    Explain.ValidationCodes should contain allOf (
      "badvalue",
      "missingparam",
      "paramempty",
      "toomanyvalues",
      "badinteger",
      "outofrange",
      "badtimestamp",
      "badexpiry",
      "baduser",
      "notmulti",
      "maxbytes",
      "maxchars"
    )
    Explain.ValidationCodes should not contain "permissiondenied"
  }
