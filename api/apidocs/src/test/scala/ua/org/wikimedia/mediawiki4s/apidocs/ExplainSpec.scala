package ua.org.wikimedia.mediawiki4s.apidocs

import ua.org.wikimedia.mediawiki4s.title.{PageRef, PageTitle}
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
import ua.org.wikimedia.mediawiki4s.apidocs.generated.AssessmentsExamples
import ua.org.wikimedia.mediawiki4s.apidocs.generated.WikisourceExamples
import ua.org.wikimedia.mediawiki4s.modules.generated.EditParams

class ExplainSpec extends AnyFlatSpec with Matchers:

  private lazy val docs = ApiDocs()

  /** The bare set (no text, a dynamic module, length bounds) before core. */
  private lazy val bare = ApiDocs(Vector("bare", "core"))

  /** A hand-written module with a closed enumeration that has an internal value. */
  private lazy val explain = ApiDocs(Vector("explain", "core"))

  private val Members = "query+categorymembers"
  private val Examples = "query+examplelist"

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
      Vector(Finding.NotAllowed("cmtype", Members, param(Members, "cmtype"), Vector("bogus")))
  }

  it should "mark a bad value of a multi-valued enumeration as warned: the server drops it" in {
    Explain.check(bad, docs).map(_.severity) shouldBe Vector(Severity.Warned)
    Explain.refusals(bad, docs) shouldBe empty
  }

  it should "mark a bad value of a single-valued enumeration as refused" in {
    val request = valid.param("cmsort", Single("bogus"))
    val finding = Finding.NotAllowed("cmsort", Members, param(Members, "cmsort"), Vector("bogus"))
    Explain.check(request, docs) shouldBe Vector(finding)
    finding.severity shouldBe Severity.Refused
    Explain.refusals(request, docs) shouldBe Vector(finding)
  }

  it should "mark a number out of range as warned (clamped), one that is not whole as refused" in {
    val limit = param(Members, "cmlimit")
    def outOfRange(value: String, reason: RangeReason) =
      Finding.OutOfRange("cmlimit", Members, limit, value, reason)
    outOfRange("5000", RangeReason.Outside).severity shouldBe Severity.Warned
    outOfRange("0", RangeReason.Outside).severity shouldBe Severity.Warned
    outOfRange("abc", RangeReason.NotWhole).severity shouldBe Severity.Refused
    Explain.refusals(valid.param("cmlimit", Single("5000")), docs) shouldBe empty
    Explain.refusals(valid.param("cmlimit", Single("abc")), docs) shouldBe
      Vector(outOfRange("abc", RangeReason.NotWhole))
  }

  it should "warn of a thumbnail width above the bound 1.47 records, which the server clamps" in {
    val info = "query+imageinfo"
    val request = ApiRequest(
      "query",
      "titles" -> Single("File:Example.png"),
      "prop" -> Single("imageinfo"),
      "iiprop" -> Single("url"),
      "iiurlwidth" -> Single("3000")
    )
    val width = param(info, "iiurlwidth")
    width.max shouldBe Some(2560L)
    Explain.check(request, docs) shouldBe
      Vector(Finding.OutOfRange("iiurlwidth", info, width, "3000", RangeReason.Outside))
    Explain.check(request, docs).map(_.severity) shouldBe Vector(Severity.Warned)
    Explain.refusals(request, docs) shouldBe empty
  }

  it should "mark a namespace that is not a number as refused when single, warned when multi" in {
    Finding
      .OutOfRange("namespace", "import", param("import", "namespace"), "main", RangeReason.NotWhole)
      .severity shouldBe Severity.Refused
    Finding
      .OutOfRange(
        "cmnamespace",
        Members,
        param(Members, "cmnamespace"),
        "main",
        RangeReason.NotWhole
      )
      .severity shouldBe Severity.Warned
  }

  it should "mark a text too long, a missing or too many values as refused" in {
    val title = param(bare, Members, "cmtitle")
    Finding
      .OutOfRange("cmtitle", Members, title, "x" * 129, RangeReason.TooLong)
      .severity shouldBe Severity.Refused
    Finding.MissingRequired("cmtitle", Members, title).severity shouldBe Severity.Refused
    Finding
      .TooManyValues("titles", "query", param("query", "titles"), 51, 50)
      .severity shouldBe Severity.Refused
  }

  it should "mark an unknown parameter as warned: the server ignores it" in {
    Finding.UnknownParameter("cmtitel", Members, Vector("cmtitle")).severity shouldBe
      Severity.Warned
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
      formatted.param("format", Single("xml")).param("includexmlnamespace", Flag),
      docs
    ) shouldBe
      empty
    Explain
      .check(formatted.param("format", Single("json")).param("cmtitel", Single("X")), docs)
      .collect { case Finding.UnknownParameter(wire, _, _) => wire } shouldBe Vector("cmtitel")
  }

  it should "check xslt, which no format module of 1.47 takes, as an unknown name" in {
    // ApiFormatXml took `xslt` up to 1.45 (REL1_45); REL1_46 and REL1_47 dropped it, so 1.47
    // ignores it with a warning
    val findings =
      Explain.check(valid.param("format", Single("xml")).param("xslt", Single("X")), docs)
    findings.collect { case Finding.UnknownParameter(wire, _, _) => wire } shouldBe Vector("xslt")
    findings.map(_.severity).distinct shouldBe Vector(Severity.Warned)
  }

  it should "find an unknown parameter and suggest the nearest" in {
    val findings = Explain
      .check(members("cmtitel" -> Single("Category:X")), docs)
      .filterNot(_.isInstanceOf[Finding.MissingGroup])
    findings should have size 1
    findings.head match
      case Finding.UnknownParameter(wire, path, suggestions) =>
        wire shouldBe "cmtitel"
        path shouldBe Members
        suggestions should contain("cmtitle")
        suggestions.size should be <= 3
      case other => fail(s"not an unknown parameter: $other")
  }

  it should "suggest only names within an edit distance of 2" in {
    Explain.check(
      members("cmtitle" -> Single("Category:X"), "zzzzzzzz" -> Single("1")),
      docs
    ) shouldBe
      Vector(Finding.UnknownParameter("zzzzzzzz", "query", Vector.empty))
  }

  it should "find a missing required parameter" in {
    Explain.check(ApiRequest("opensearch", "limit" -> Single("5")), docs) shouldBe
      Vector(Finding.MissingRequired("search", "opensearch", param("opensearch", "search")))
  }

  it should "find an empty value of a required text" in {
    Explain.check(ApiRequest("opensearch", "search" -> Single("")), docs) shouldBe
      Vector(Finding.MissingRequired("search", "opensearch", param("opensearch", "search")))
  }

  it should "find too many values" in {
    val titles = (1 to 51).map(i => s"Example $i")
    Explain.check(ApiRequest("query", "titles" -> Multi(titles)), docs) shouldBe
      Vector(Finding.TooManyValues("titles", "query", param("query", "titles"), 51, 50))
  }

  it should "count a multi-value given as one string as MediaWiki splits it" in {
    val titles = (1 to 51).map(i => s"Example $i").mkString("|")
    Explain.check(ApiRequest("query", "titles" -> Single(titles)), docs) shouldBe
      Vector(Finding.TooManyValues("titles", "query", param("query", "titles"), 51, 50))
  }

  it should "read an empty multi-value as no values, as MediaWiki does" in {
    // "", a lone U+001F and Multi(Seq("")) all reach the server as an empty list.
    for value <- Seq(Single(""), Multi(Seq("")), Single("\u001f"), Multi(Seq.empty)) do
      withClue(value) {
        Explain.check(ApiRequest("query", "pageids" -> value), docs) shouldBe empty
      }
    // A non-empty list keeps its values, a literal pipe among them.
    Explain
      .check(ApiRequest("query", "pageids" -> Multi(Seq("", "1"))), docs)
      .map(_.wireName) shouldBe
      Vector("pageids")
    Explain.check(ApiRequest("query", "titles" -> Multi(Seq("a|b"))), docs) shouldBe empty
  }

  it should "refuse the U+001F form for a single-valued parameter" in {
    val search = param("opensearch", "search")
    val marked = Explain.check(ApiRequest("opensearch", "search" -> Multi(Seq("a|b"))), docs)
    marked shouldBe
      Vector(Finding.NotMulti("search", "opensearch", search, Vector("a|b"), MultiForm.Separated))
    marked.map(_.severity) shouldBe Vector(Severity.Refused)
    marked.head.summary should startWith("Refused search (opensearch): ")
    marked.head.summary should include("\"a|b\"")
    // A value sent in that form is refused before any other check of it.
    Explain.check(ApiRequest("opensearch", "search" -> Single("\u001fa")), docs) shouldBe
      Vector(
        Finding.NotMulti("search", "opensearch", search, Vector("\u001fa"), MultiForm.Separated)
      )
    Explain.refusals(ApiRequest("opensearch", "search" -> Single("a|b")), docs) shouldBe empty
    Explain.check(ApiRequest("opensearch", "search" -> Multi(Seq("a"))), docs) shouldBe empty
  }

  it should "warn of several values joined by | for a single-valued parameter" in {
    val search = param("opensearch", "search")
    val joined = Explain.check(ApiRequest("opensearch", "search" -> Multi(Seq("a", "b"))), docs)
    joined shouldBe
      Vector(Finding.NotMulti("search", "opensearch", search, Vector("a", "b"), MultiForm.Joined))
    joined.map(_.severity) shouldBe Vector(Severity.Warned)
    joined.head.summary should startWith("Warned search (opensearch): ")
    Explain.refusals(ApiRequest("opensearch", "search" -> Multi(Seq("a", "b"))), docs) shouldBe
      empty
    // The server reads the joined value as one value, which fails on its own finding.
    val pageId = param(Members, "cmpageid")
    val number = Explain.check(members("cmpageid" -> Multi(Seq("1", "2"))), docs)
    number shouldBe Vector(
      Finding.NotMulti("cmpageid", Members, pageId, Vector("1", "2"), MultiForm.Joined),
      Finding.OutOfRange("cmpageid", Members, pageId, "1|2", RangeReason.NotWhole)
    )
    number.map(_.severity) shouldBe Vector(Severity.Warned, Severity.Refused)
  }

  it should "accept a valid request" in {
    Explain.check(valid, docs) shouldBe empty
  }

  it should "find a limit or an integer out of its range or not a whole number" in {
    val limit = param(Members, "cmlimit")
    val pageid = param(Members, "cmpageid")
    Explain.check(
      members("cmlimit" -> Single("501"), "cmpageid" -> Single("1.5")),
      docs
    ) shouldBe Vector(
      Finding.OutOfRange("cmlimit", Members, limit, "501", RangeReason.Outside),
      Finding.OutOfRange("cmpageid", Members, pageid, "1.5", RangeReason.NotWhole)
    )
    Explain.check(
      members("cmtitle" -> Single("Category:X"), "cmlimit" -> Single("0")),
      docs
    ) shouldBe
      Vector(Finding.OutOfRange("cmlimit", Members, limit, "0", RangeReason.Outside))
  }

  it should "take a namespace as a whole number or the all specifier" in {
    val namespace = param(Members, "cmnamespace")
    Explain.check(
      members("cmtitle" -> Single("Category:X"), "cmnamespace" -> Single("*")),
      docs
    ) shouldBe empty
    Explain.check(
      members("cmtitle" -> Single("Category:X"), "cmnamespace" -> Multi(Seq("0", "main"))),
      docs
    ) shouldBe
      Vector(Finding.OutOfRange("cmnamespace", Members, namespace, "main", RangeReason.NotWhole))
  }

  it should "check a generator's parameters under its prefix" in {
    val request = ApiRequest(
      "query",
      "generator" -> Single("categorymembers"),
      "gcmtitle" -> Single("Category:X"),
      "gcmtype" -> Single("bogus")
    )
    Explain.check(request, docs) shouldBe
      Vector(Finding.NotAllowed("gcmtype", Members, param(Members, "cmtype"), Vector("bogus")))
    val typo = request.param("gcmtype", Single("page")).param("gcmtitel", Single("X"))
    val findings = Explain.check(typo, docs)
    findings.collect { case Finding.UnknownParameter(wire, path, s) =>
      (wire, path, s.contains("gcmtitle"))
    } shouldBe
      Vector(("gcmtitel", Members, true))
  }

  it should "check the parameters of the main module" in {
    Explain.check(valid.param("assert", Single("nobody")), docs) shouldBe
      Vector(Finding.NotAllowed("assert", "main", param("main", "assert"), Vector("nobody")))
  }

  it should "name a finding by the wire name sent and the module's path" in {
    val generator = ApiRequest("query", "generator" -> Single("search"))
    val missing = Explain.check(generator, docs)
    missing shouldBe Vector(
      Finding.MissingRequired("gsrsearch", "query+search", param("query+search", "srsearch"))
    )
    missing.map(f => (f.wireName, f.path)) shouldBe Vector(("gsrsearch", "query+search"))
    val main = Explain.check(valid.param("maxlag", Single("soon")), docs)
    main.map(f => (f.wireName, f.path)) shouldBe Vector(("maxlag", "main"))
    val action = Explain.check(ApiRequest("query", "pageids" -> Single("x")), docs)
    action.map(f => (f.wireName, f.path)) shouldBe Vector(("pageids", "query"))
  }

  it should "leave the session's token to the session" in {
    Explain.check(
      EditParams(PageRef.page(PageTitle("Example"))).text("Text").toRequest,
      docs
    ) shouldBe empty
    Explain.check(
      ApiRequest("edit", "title" -> Single("Example"), "text" -> Single("T")),
      docs
    ) shouldBe
      Vector(Finding.MissingRequired("token", "edit", param("edit", "token")))
  }

  it should "accept an internal value of a closed enumeration" in {
    val request =
      ApiRequest("query", "list" -> Single("examplelist"), "exmode" -> Single("internal"))
    Explain.check(request, explain) shouldBe empty
    Explain.check(request.param("exmode", Single("other")), explain) shouldBe
      Vector(
        Finding.NotAllowed("exmode", Examples, param(explain, Examples, "exmode"), Vector("other"))
      )
  }

  it should "use the lower bounds, those of a caller without apihighlimits" in {
    val count = param(explain, Examples, "excount")
    val ids = param(explain, Examples, "exids")
    def outOfRange(doc: ParamDoc, value: String, reason: RangeReason) =
      Finding.OutOfRange(doc.wireName, Examples, doc, value, reason)
    val request = ApiRequest(
      "query",
      "list" -> Single("examplelist"),
      "excount" -> Single("11"),
      "exids" -> Multi(Seq("1", "2", "3"))
    )
    Explain.check(request, explain) shouldBe
      Vector(
        outOfRange(count, "11", RangeReason.Outside),
        Finding.TooManyValues("exids", Examples, ids, 3, 2)
      )
    Explain.check(request.param("excount", Single("-6")), explain) should contain(
      outOfRange(count, "-6", RangeReason.Outside)
    )
    Explain.check(
      request.param("excount", Single("+10")).param("exids", Single("0")),
      explain
    ) shouldBe
      Vector(outOfRange(ids, "0", RangeReason.Outside))
    Explain.check(request, explain, Limits.Low) shouldBe Explain.check(request, explain)
  }

  it should "use the higher bounds for a caller with apihighlimits" in {
    val count = param(explain, Examples, "excount")
    val ids = param(explain, Examples, "exids")
    val request = ApiRequest(
      "query",
      "list" -> Single("examplelist"),
      "excount" -> Single("100"),
      "exids" -> Multi(Seq("1", "2", "3", "4"))
    )
    Explain.check(request, explain, Limits.High) shouldBe empty
    Explain.check(
      request.param("excount", Single("101")).param("exids", Multi(Seq("1", "2", "3", "4", "5"))),
      explain,
      Limits.High
    ) shouldBe Vector(
      Finding.OutOfRange("excount", Examples, count, "101", RangeReason.Outside),
      Finding.TooManyValues("exids", Examples, ids, 5, 4)
    )
  }

  it should "refuse 60 titles for a caller without apihighlimits and accept them with it" in {
    val titles = ApiRequest("query", "titles" -> Multi((1 to 60).map(i => s"Example $i")))
    val tooMany = Finding.TooManyValues("titles", "query", param("query", "titles"), 60, 50)
    Explain.refusals(titles, docs) shouldBe Vector(tooMany)
    Explain.refusals(titles, docs, Limits.Low) shouldBe Vector(tooMany)
    Explain.refusals(titles, docs, Limits.High) shouldBe empty
    Explain.check(titles, docs, Limits.High) shouldBe empty
    val more = ApiRequest("query", "titles" -> Multi((1 to 501).map(i => s"Example $i")))
    Explain.refusals(more, docs, Limits.High) shouldBe
      Vector(Finding.TooManyValues("titles", "query", param("query", "titles"), 501, 500))
    Explain(ApiError("toomanyvalues", "…"), titles, docs) shouldBe
      Explanation(Vector(tooMany), Vector.empty)
    Explain(ApiError("toomanyvalues", "…"), titles, docs, Limits.High) shouldBe Explanation.Empty
  }

  it should "bound a limit by its highMax for a caller with apihighlimits" in {
    val limit = param(Members, "cmlimit")
    val request = valid.param("cmlimit", Single("5000"))
    Explain.check(request, docs) shouldBe
      Vector(Finding.OutOfRange("cmlimit", Members, limit, "5000", RangeReason.Outside))
    Explain.check(request, docs, Limits.High) shouldBe empty
    Explain.check(valid.param("cmlimit", Single("5001")), docs, Limits.High) shouldBe
      Vector(Finding.OutOfRange("cmlimit", Members, limit, "5001", RangeReason.Outside))
  }

  it should "carry no value of a secret parameter" in {
    val secret = param(explain, Examples, "exsecret")
    val sensitive = ApiRequest(
      "query",
      "list" -> Single("examplelist"),
      "exsecret" -> Single("hunter2-private")
    )
    val found = Explain.check(sensitive, explain)
    found shouldBe Vector(
      Finding.NotAllowed("exsecret", Examples, secret, Vector(Finding.Redacted))
    )
    found.map(_.severity) shouldBe Vector(Severity.Refused)
    found.mkString should not include "hunter2"
    found.map(_.summary).mkString should not include "hunter2"
    // A name ApiRequest.isSecret catches, whatever the docs say of it.
    val age = param("checktoken", "maxtokenage")
    val byName = Explain.check(
      ApiRequest(
        "checktoken",
        "type" -> Single("csrf"),
        "token" -> Single("abc+\\"),
        "maxtokenage" -> Single("hunter2-age")
      ),
      docs
    )
    byName shouldBe Vector(
      Finding.OutOfRange("maxtokenage", "checktoken", age, Finding.Redacted, RangeReason.NotWhole)
    )
    byName.map(_.severity) shouldBe Vector(Severity.Refused)
    Explain
      .check(
        ApiRequest("checktoken", "type" -> Single("csrf"), "token" -> Single("x"))
          .param("maxtokenage", Single("99999999999999999999")),
        docs
      )
      .map(_.severity) shouldBe empty
  }

  "summary" should "name the severity, the wire name, the module and what is wrong" in {
    val generator = ApiRequest(
      "query",
      "generator" -> Single("categorymembers"),
      "gcmtitle" -> Single("Category:X"),
      "gcmsort" -> Single("bogus")
    )
    val summary = Explain.check(generator, docs).map(_.summary)
    summary should have size 1
    summary.head should startWith("Refused gcmsort (query+categorymembers): ")
    summary.head should include("\"bogus\"")
    val unknown = Explain.check(members("cmtitel" -> Single("Category:X")), docs).map(_.summary)
    unknown.head should startWith("Warned cmtitel (query+categorymembers): ")
    unknown.head should include("cmtitle")
    val long = Finding.OutOfRange(
      "cmtitle",
      Members,
      param(bare, Members, "cmtitle"),
      "x" * 500,
      RangeReason.TooLong
    )
    long.summary.length should be < 120
  }

  it should "not require a templated parameter" in {
    Explain.check(ApiRequest("query", "list" -> Single("examplelist")), explain) shouldBe empty
    Explain.check(
      ApiRequest("query", "list" -> Single("examplelist"), "excontent-main" -> Single("x")),
      explain
    ) shouldBe empty
  }

  it should "check a module of a set without text" in {
    val title = param(bare, Members, "cmtitle")
    val request = members("cmtype" -> Multi(Seq("page", "hidden")), "cmfrobnicate" -> Flag)
    Explain.check(request, bare) shouldBe Vector(Finding.MissingRequired("cmtitle", Members, title))
    Explain.check(request.param("cmtitle", Single("Category:X")), bare) shouldBe empty
  }

  it should "bound a value's length where the docs give one" in {
    val title = param(bare, Members, "cmtitle")
    val longInChars = "x" * 129
    val longInBytes = "\u0416" * 128
    Explain.check(members("cmtitle" -> Single("x" * 128)), bare) shouldBe empty
    Explain.check(members("cmtitle" -> Single(longInChars)), bare) shouldBe
      Vector(Finding.OutOfRange("cmtitle", Members, title, longInChars, RangeReason.TooLong))
    Explain.check(members("cmtitle" -> Single(longInBytes)), bare) shouldBe
      Vector(Finding.OutOfRange("cmtitle", Members, title, longInBytes, RangeReason.TooLong))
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
    ("emailuser", 0) ->
      Vector(Finding.MissingRequired("subject", "emailuser", param("emailuser", "subject"))),
    // REL1_47 ApiQueryRandom::getExamplesMessages writes `minsize` without the module's `rn`
    // prefix, so the server would warn of an unrecognized parameter and not filter by size.
    ("query+random", 2) ->
      Vector(Finding.UnknownParameter("minsize", "query", Vector("rnminsize")))
  )

  it should "accept every compiled example of MediaWiki's help" in {
    val all =
      CoreExamples.all ++ WikibaseExamples.all ++ WikimediaExamples.all ++ WikisourceExamples.all ++
        AssessmentsExamples.all
    all.size should be >= 223
    val refused = all.flatMap { (path, i, query, build) =>
      val findings = Explain.check(build(), docs)
      Option.when(findings != Invalid.getOrElse((path, i), Vector.empty)) {
        s"$path #$i: $query: $findings"
      }
    }
    refused shouldBe empty
  }

  it should "accept MediaWiki's revisiondelete examples, whose type, ids and target go together" in {
    val examples = docs.modules.find(_.path == "revisiondelete").get.examples
    examples should not be empty
    examples.foreach { example =>
      withClue(example.query)(
        Explain.check(Query.request(example.query, docs).get, docs) shouldBe empty
      )
    }
  }

  it should "list in Invalid only examples it has" in {
    val keys =
      (CoreExamples.all ++ WikibaseExamples.all ++ WikimediaExamples.all ++ WikisourceExamples.all ++
        AssessmentsExamples.all)
        .map((path, i, _, _) => (path, i))
        .toSet
    Invalid.keySet.diff(keys) shouldBe empty
  }

  private val badSort = valid.param("cmsort", Single("bogus"))
  private val badSortFinding =
    Finding.NotAllowed("cmsort", Members, param(Members, "cmsort"), Vector("bogus"))

  "apply" should "explain a badvalue error" in {
    Explain(ApiError("badvalue", "…"), bad, docs).isEmpty shouldBe false
    Explain(ApiError("badvalue", "…"), badSort, docs) shouldBe
      Explanation(Vector(badSortFinding), Vector.empty)
  }

  it should "list warned findings apart from the causes" in {
    val request = badSort.param("cmtype", Multi(Seq("page", "bogus")))
    Explain(ApiError("badvalue", "…"), request, docs) shouldBe Explanation(
      Vector(badSortFinding),
      Vector(Finding.NotAllowed("cmtype", Members, param(Members, "cmtype"), Vector("bogus")))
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
      case Vector(Finding.UnknownValue(wire, path, p, value, suggestions)) =>
        (wire, path) shouldBe ("action", "main")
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

  /** The hand-written set whose one action has recorded groups and the alone group of a sum. */
  private lazy val grouped = ApiDocs(Vector("groups", "core"))

  private val Grouped = "examplegroups"

  private def groupOf(index: Int): GroupDoc = grouped.module(Grouped).get.groups(index)

  private def groups(params: (String, String)*): Vector[Finding] =
    Explain.check(ApiRequest(Grouped, params.map((n, v) => n -> Single(v))*), grouped)

  /** A request that each recorded group accepts. */
  private val accepted = Vector("title" -> "X", "fromid" -> "1")

  "check of groups" should "refuse two members of one group" in {
    groups((accepted :+ ("pageid" -> "7"))*) shouldBe
      Vector(Finding.Mixed("pageid", Grouped, groupOf(0), Vector("pageid", "title")))
    val twice = groups((accepted ++ Vector("newblock" -> "", "reblock" -> ""))*)
    twice shouldBe
      Vector(Finding.Mixed("newblock", Grouped, groupOf(2), Vector("newblock", "reblock")))
    twice.map(_.severity) shouldBe Vector(Severity.Refused)
    twice.map(_.summary) shouldBe Vector(
      "Refused newblock (examplegroups): at most one of newblock, reblock may be sent; sent newblock, reblock"
    )
  }

  it should "refuse a trigger with a member of its conflict" in {
    val found = groups((accepted ++ Vector("id" -> "3", "reblock" -> ""))*)
    found shouldBe Vector(Finding.Mixed("id", Grouped, groupOf(3), Vector("id", "reblock")))
    found.map(_.summary) shouldBe Vector(
      "Refused id (examplegroups): may not go with newblock, reblock; sent id, reblock"
    )
  }

  it should "refuse an only group with no member" in {
    val found = groups("fromid" -> "1")
    found shouldBe Vector(Finding.MissingGroup("pageid", Grouped, groupOf(0)))
    found.map(_.summary) shouldBe
      Vector("Refused pageid (examplegroups): one of pageid, title is required")
  }

  it should "refuse a least set with no member" in {
    val found = groups("title" -> "X")
    found shouldBe Vector(Finding.MissingGroup("fromid", Grouped, groupOf(1)))
    found.map(_.summary) shouldBe
      Vector("Refused fromid (examplegroups): at least one of fromid, fromtitle is required")
  }

  it should "find nothing in a least set with several members, nor in a conflict's member without its trigger" in {
    groups("title" -> "X", "fromid" -> "1", "fromtitle" -> "Y", "reblock" -> "") shouldBe empty
    groups("title" -> "X", "fromtitle" -> "Y", "id" -> "3") shouldBe empty
  }

  it should "find nothing in an alone group's members sent together" in {
    groups((accepted ++ Vector("type" -> "archive", "ids" -> "1", "target" -> "X"))*) shouldBe empty
  }

  it should "explain an invalidparammix error by the group" in {
    val mixed = ApiRequest(Grouped, (accepted :+ ("pageid" -> "7")).map((n, v) => n -> Single(v))*)
    Explain(ApiError("invalidparammix", "…"), mixed, grouped).causes shouldBe
      Vector(Finding.Mixed("pageid", Grouped, groupOf(0), Vector("pageid", "title")))
    Explain.ValidationCodes should contain("invalidparammix")
  }

  it should "refuse categorymembers without cmtitle or cmpageid, as the server does" in {
    Explain.refusals(members("cmtitel" -> Single("Category:X")), docs).map(_.summary) shouldBe
      Vector("Refused cmpageid (query+categorymembers): one of cmpageid, cmtitle is required")
  }
