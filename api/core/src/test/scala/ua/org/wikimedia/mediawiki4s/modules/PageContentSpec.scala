package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.{ApiError, DecodeError, Wiki}
import ua.org.wikimedia.mediawiki4s.api.{ApiCall, ApiRequest, ApiResponse}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.*
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.testkit.*

import java.time.Instant
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace, PageRef, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** The page-content actions, each a selection: `parse`, `expandtemplates` and `compare`. */
class PageContentSpec extends AnyFlatSpec with Matchers:

  private def fixture(name: String) = Reply.fixture("/content", name)

  private def response(json: String): ApiResponse = ApiResponse(ujson.read(json), Nil, None, true)

  private def at(seconds: Int) = Instant.parse(f"2026-01-02T03:04:$seconds%02dZ")

  private val revision5001 = ParseParams().source(ParseParams.Source.Revision(RevisionId(5001)))

  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"main"}]}""")

  /** `call` sent through a wiki with a one-step script of `params`, answered with `reply`. */
  private def run[R](call: ApiCall[R], params: (String, String)*)(reply: Reply): R =
    val backend = ScriptedBackend.sync(Step.api(params*)(reply))
    val result = Wiki(TestWiki.config, backend).call(call)
    backend.assertExhausted()
    result

  /** `call` sent through a wiki whose script expects no request: it must fail before sending. */
  private def refused[R](call: ApiCall[R]): IllegalArgumentException =
    val backend = ScriptedBackend.sync()
    val thrown = intercept[IllegalArgumentException](Wiki(TestWiki.config, backend).call(call))
    backend.assertExhausted()
    thrown

  private val text = "[[Example one]] [[Example two]] [[Category:Example category]] " +
    "[[Category:Example hidden category|Example]] [[Category:Example known category]] " +
    "{{Example template}} [https://example.org x]"

  private val everyParseField = Parse.title ++ Parse.revid ++ Parse.text ++ Parse.wikitext ++
    Parse.displaytitle ++ Parse.categories ++ Parse.links ++ Parse.templates ++ Parse.images ++
    Parse.externallinks ++ Parse.parsewarnings ++ Parse.visibility

  private val everyParseProp =
    "categories|displaytitle|externallinks|images|links|parsewarnings|revid|templates|text|wikitext"

  "Parse" should "decode every selected prop of a parsed text" in {
    val r = run(
      Parse.fromWikitext(text, PageTitle("Example page"), everyParseField),
      "action" -> "parse",
      "prop" -> everyParseProp,
      "text" -> text,
      "title" -> "Example page",
      "contentmodel" -> "wikitext"
    )(fixture("parse"))
    (r.title, r.pageid, r.revid) shouldBe ((PageTitle("Example page"), None, None))
    r.text should include("mw-parser-output")
    (r.wikitext, r.displaytitle) shouldBe ((text, "Example page"))
    r.categories shouldBe Vector(
      ParsedCategory(
        CategoryName("Example category"),
        None,
        hidden = false,
        missing = true,
        known = false
      ),
      ParsedCategory(
        CategoryName("Example hidden category"),
        Some("Example"),
        hidden = true,
        missing = false,
        known = false
      ),
      ParsedCategory(
        CategoryName("Example known category"),
        None,
        hidden = false,
        missing = true,
        known = true
      )
    )
    r.links shouldBe Vector(
      ParsedLink(Namespace.Main, PageTitle("Example one"), exists = false),
      ParsedLink(Namespace.Main, PageTitle("Example two"), exists = true)
    )
    r.templates shouldBe Vector(
      ParsedLink(Namespace.Template, PageTitle("Template:Example template"), exists = false)
    )
    (r.images, r.externallinks, r.parsewarnings) shouldBe
      ((Vector.empty, Vector("https://example.org"), Vector.empty))
    (r.textdeleted, r.textsuppressed) shouldBe ((false, false))
  }

  private def parsed[N <: Tuple, V <: Tuple](fields: Fields[N, V])(json: String) =
    Parse
      .page(PageTitle("Example page"), fields)
      .decode(response(s"""{"parse":{"title":"Example page","pageid":101,$json}}"""))

  it should "read the links to other languages and wikis, also those that are not valid" in {
    val r = parsed(Parse.langlinks ++ Parse.iwlinks)(
      """"langlinks":[{"lang":"de","url":"https://de.example.org/wiki/Beispiel#Teil",
        |"langname":"German","autonym":"Deutsch","title":"Beispiel#Teil"},
        |{"lang":"xx","url":"https://xx.example.org/wiki/A","langname":"","autonym":"","title":"A"},
        |{"lang":"fr","title":"<"}],
        |"iwlinks":[{"prefix":"de","url":"https://de.example.org/wiki/A_b","title":"de:A b"},
        |{"prefix":"fr"}]""".stripMargin
    )
    r.langlinks shouldBe Vector(
      ParsedLanguageLink(
        "de",
        PageTitle("Beispiel#Teil"),
        Some("https://de.example.org/wiki/Beispiel#Teil"),
        Some("German"),
        Some("Deutsch")
      ),
      ParsedLanguageLink("xx", PageTitle("A"), Some("https://xx.example.org/wiki/A"), None, None),
      ParsedLanguageLink("fr", PageTitle("<"), None, None, None)
    )
    r.iwlinks shouldBe Vector(
      ParsedWikiLink("de", Some(PageTitle("de:A b")), Some("https://de.example.org/wiki/A_b")),
      ParsedWikiLink("fr", None, None)
    )
  }

  it should "read the same sections from both forms" in {
    val r = parsed(Parse.sections ++ Parse.tocdata ++ Parse.showtoc)(
      """"sections":[{"toclevel":1,"level":"2","line":"<i>A</i> b","number":"1","index":"1",
        |"fromtitle":"Example_page","byteoffset":0,"anchor":"A_b","linkAnchor":"A_b"},
        |{"toclevel":2,"level":"3","line":"%","number":"1.1","index":"T-1",
        |"fromtitle":"Template:Example","byteoffset":null,"anchor":"%","linkAnchor":"%25"},
        |{"toclevel":0,"level":"4","line":"","number":"","index":"","fromtitle":false,
        |"byteoffset":null,"anchor":"a_2","linkAnchor":"a_2"}],
        |"tocdata":{"sections":[{"tocLevel":1,"hLevel":2,"line":"<i>A</i> b","number":"1",
        |"index":"1","fromTitle":"Example_page","codepointOffset":0,"anchor":"A_b"},
        |{"tocLevel":2,"hLevel":3,"line":"%","number":"1.1","index":"T-1",
        |"fromTitle":"Template:Example","anchor":"%","linkAnchor":"%25"},
        |{"hLevel":4,"anchor":"a_2"}],"extensionData":[]},"showtoc":true""".stripMargin
    )
    r.tocdata shouldBe Vector(
      ParsedSection(
        level = 2,
        tocLevel = 1,
        line = "<i>A</i> b",
        number = Some("1"),
        index = Some("1"),
        fromTitle = Some(PageTitle("Example page")),
        offset = Some(0),
        anchor = "A_b",
        linkAnchor = "A_b"
      ),
      ParsedSection(
        level = 3,
        tocLevel = 2,
        line = "%",
        number = Some("1.1"),
        index = Some("T-1"),
        fromTitle = Some(PageTitle("Template:Example")),
        offset = None,
        anchor = "%",
        linkAnchor = "%25"
      ),
      ParsedSection(4, 0, "", None, None, None, None, "a_2", "a_2")
    )
    r.sections shouldBe r.tocdata
    r.showtoc shouldBe true
    parsed(Parse.tocdata)(""""tocdata":null""").tocdata shouldBe Vector.empty
    parsed(Parse.sections)(""""sections":[]""").sections shouldBe Vector.empty
  }

  it should "read a section without a level, which only one form leaves out" in {
    val r = parsed(Parse.sections ++ Parse.tocdata)(
      """"sections":[{"toclevel":0,"level":"-1","line":"","number":"","index":"",
        |"fromtitle":false,"byteoffset":null,"anchor":"a","linkAnchor":"a"}],
        |"tocdata":{"sections":[{"anchor":"a"}]}""".stripMargin
    )
    r.tocdata.map(_.level) shouldBe Vector(ParsedSection.NoLevel)
    r.sections shouldBe r.tocdata
  }

  it should "name the field that an older wiki's answer lacks or that does not read" in {
    def failure[N <: Tuple, V <: Tuple](fields: Fields[N, V])(json: String) =
      intercept[IllegalArgumentException](parsed(fields)(json)).getMessage
    failure(Parse.tocdata)(""""text":""""") should include("field tocdata: key tocdata is absent")
    failure(Parse.sections)(""""sections":[{"level":"x"}]""") should include("field sections")
    failure(Parse.properties)(""""properties":"a"""") should include("field properties")
  }

  it should "ask for the newer form of the sections alone to tell whether a page shows them" in {
    def props[N <: Tuple, V <: Tuple](fields: Fields[N, V]) =
      Parse.page(PageTitle("A"), fields).request.params.toMap.apply("prop")
    props(Parse.showtoc) shouldBe Multi(Seq("tocdata"))
    props(Parse.sections ++ Parse.showtoc) shouldBe Multi(Seq("sections"))
  }

  it should "read what a text sets by name, none of it too" in {
    val r = parsed(Parse.properties ++ Parse.indicators ++ Parse.modules ++ Parse.jsconfigvars)(
      """"properties":{"defaultsort":"b","notoc":"","example":2,"part":1.5},
        |"indicators":{"star":"<b>x</b>"},"modules":["ext.example"],"modulescripts":[],
        |"modulestyles":["ext.example.styles"],"jsconfigvars":{"wgExample":[1]}""".stripMargin
    )
    r.properties shouldBe
      Map("defaultsort" -> "b", "notoc" -> "", "example" -> "2", "part" -> "1.5")
    r.indicators shouldBe Map("star" -> "<b>x</b>")
    (r.modules, r.modulestyles) shouldBe ((Vector("ext.example"), Vector("ext.example.styles")))
    r.jsconfigvars("wgExample")(0).num shouldBe 1
    Seq("{}", "[]").foreach { empty =>
      val none = parsed(Parse.properties ++ Parse.indicators)(
        s""""properties":$empty,"indicators":$empty"""
      )
      (none.properties, none.indicators) shouldBe ((Map.empty, Map.empty))
    }
  }

  it should "read the parts that are HTML or another text" in {
    val fields = Parse.headhtml ++ Parse.categorieshtml ++ Parse.subtitle ++
      Parse.parsewarningshtml ++ Parse.limitreporthtml ++ Parse.parsetree ++
      Parse.encodedjsconfigvars ++ Parse.parsedsummary
    val r = parsed(fields)(
      """"headhtml":"<head>","categorieshtml":"<div>","subtitle":"","parsewarningshtml":["<b>"],
        |"limitreporthtml":"<table>","parsetree":"<root/>","encodedjsconfigvars":"[]"""".stripMargin
    )
    (r.headhtml, r.categorieshtml, r.subtitle, r.parsewarningshtml) shouldBe
      (("<head>", "<div>", "", Vector("<b>")))
    (r.limitreporthtml, r.parsetree, r.encodedjsconfigvars, r.parsedsummary) shouldBe
      (("<table>", "<root/>", "[]", None))
    parsed(Parse.parsedsummary)(""""parsedsummary":"a"""").parsedsummary shouldBe Some("a")
    parsed(Parse.parsedsummary)(""""parsedsummary":""""").parsedsummary shouldBe None
  }

  it should "read a page's id and revision, and a deleted revision's flags" in {
    val page = run(
      Parse.page(PageTitle("Example page"), Parse.title ++ Parse.revid ++ Parse.text),
      "action" -> "parse",
      "prop" -> "revid|text",
      "page" -> "Example page"
    )(
      Reply.json(
        """{"parse":{"title":"Example page","pageid":101,"revid":5001,"text":"<p>x</p>"}}"""
      )
    )
    (page.title, page.pageid, page.revid, page.text) shouldBe
      ((PageTitle("Example page"), Some(PageId(101)), Some(RevisionId(5001)), "<p>x</p>"))
    val deleted = run(
      Parse(Parse.revid ++ Parse.text ++ Parse.visibility, revision5001),
      "action" -> "parse",
      "prop" -> "revid|text",
      "oldid" -> "5001"
    )(
      Reply.json(
        """{"parse":{"title":"Example page","pageid":101,"textdeleted":true,""" +
          """"textsuppressed":true,"revid":5001,"text":"<p>x</p>"}}"""
      )
    )
    (deleted.revid, deleted.textdeleted, deleted.textsuppressed) shouldBe
      ((Some(RevisionId(5001)), true, true))
  }

  it should "send the selection's props first, and ignore a prop set in the params" in {
    Parse.page(PageTitle("Example page"), Parse.text).request shouldBe
      ApiRequest("parse", Vector("prop" -> Multi(Seq("text")), "page" -> Single("Example page")))
    Parse.fromWikitext("x", PageTitle("Example page"), Parse.text).request.params shouldBe Vector(
      "prop" -> Multi(Seq("text")),
      "text" -> Single("x"),
      "title" -> Single("Example page"),
      "contentmodel" -> Single("wikitext")
    )
    Parse(
      Parse.links,
      ParseParams()
        .source(ParseParams.Source.Page(PageRef.Title(PageTitle("A"))))
        .prop(ParseParams.Prop.Text)
    ).request.params shouldBe
      Vector("prop" -> Multi(Seq("links")), "page" -> Single("A"))
  }

  it should "leave a missing page and a missing revision to ApiError" in {
    intercept[ApiError](
      run(
        Parse.page(PageTitle("Example page"), Parse.text),
        "action" -> "parse",
        "prop" -> "text",
        "page" -> "Example page"
      )(err("missingtitle"))
    ).code shouldBe "missingtitle"
    intercept[ApiError](
      run(
        Parse(Parse.text, revision5001),
        "action" -> "parse",
        "prop" -> "text",
        "oldid" -> "5001"
      )(err("nosuchrevid"))
    ).code shouldBe "nosuchrevid"
  }

  it should "refuse onlypst, whose answer has no title, before sending anything" in {
    refused(
      Parse(Parse.text, ParseParams().source(ParseParams.Source.Text("x", None, None)).onlypst())
    ).getMessage should
      startWith("onlypst")
  }

  it should "fail loudly, naming the field, for an answer without a selected field or without parse" in {
    val call = Parse.page(PageTitle("Example page"), Parse.text)
    val params = Seq("action" -> "parse", "prop" -> "text", "page" -> "Example page")
    val missing = intercept[DecodeError](
      run(call, params*)(Reply.json("""{"parse":{"title":"Example page","pageid":101}}"""))
    )
    missing.getMessage should include("field text")
    intercept[DecodeError](
      run(call, params*)(Reply.json("""{"batchcomplete":true}"""))
    ).getMessage should include("parse")
    the[NoSuchElementException] thrownBy
      Parse
        .page(PageTitle("Example page"), Parse.title)
        .decode(response("""{"parse":{"pageid":0}}""")) should
      have message "field title: key title is absent"
  }

  it should "not compile a read of a field that was not selected or a duplicate selection" in {
    typeCheckErrors(
      """Parse.page(PageTitle("A"), Parse.text).decode(response("{}")).wikitext"""
    ).head.message should include("value wikitext is not a member of")
    typeCheckErrors("Parse.text ++ Parse.text").head.message should include("selected twice")
    typeCheckErrors("Parse.title ++ Parse.visibility ++ Parse.title").head.message should
      include("selected twice")
  }

  private val everyExpandField =
    ExpandTemplates.wikitext ++ ExpandTemplates.ttl ++ ExpandTemplates.volatile

  "ExpandTemplates" should "decode the expanded text, without a ttl for an output that keeps the default expiry" in {
    val r = run(
      ExpandTemplates(
        everyExpandField,
        ExpandTemplatesParams("{{PAGENAME}} {{#expr:1+1}}").title(PageTitle("Example page"))
      ),
      "action" -> "expandtemplates",
      "prop" -> "ttl|volatile|wikitext",
      "text" -> "{{PAGENAME}} {{#expr:1+1}}",
      "title" -> "Example page"
    )(fixture("expandtemplates"))
    (r.wikitext, r.ttl, r.volatile) shouldBe (("Example page 2", None, false))
  }

  it should "read a reduced expiry and a volatile output" in {
    val r = run(
      ExpandTemplates("{{CURRENTTIME}}", everyExpandField),
      "action" -> "expandtemplates",
      "prop" -> "ttl|volatile|wikitext",
      "text" -> "{{CURRENTTIME}}"
    )(Reply.json("""{"expandtemplates":{"volatile":true,"ttl":3600,"wikitext":"03:04"}}"""))
    (r.wikitext, r.ttl, r.volatile) shouldBe (("03:04", Some(3600L), true))
  }

  it should "read an answer the server writes as an empty array, ttl alone on a cacheable text" in {
    val r = run(
      ExpandTemplates(ExpandTemplates.ttl, ExpandTemplatesParams("plain")),
      "action" -> "expandtemplates",
      "prop" -> "ttl",
      "text" -> "plain"
    )(fixture("expandtemplates-ttl-empty"))
    r.ttl shouldBe None
  }

  it should "still refuse an answer that is an array with items" in {
    intercept[DecodeError](
      run(
        ExpandTemplates(ExpandTemplates.ttl, ExpandTemplatesParams("plain")),
        "action" -> "expandtemplates",
        "prop" -> "ttl",
        "text" -> "plain"
      )(Reply.json("""{"expandtemplates":[3600]}"""))
    ).getMessage should include("not an object")
  }

  it should "select the wikitext for a text alone, and ignore a prop set in the params" in {
    ExpandTemplates("x").request shouldBe ApiRequest(
      "expandtemplates",
      Vector("prop" -> Multi(Seq("wikitext")), "text" -> Single("x"))
    )
    ExpandTemplates("x").request shouldBe
      ExpandTemplates("x", ExpandTemplates.wikitext).request
    ExpandTemplates(
      ExpandTemplates.volatile,
      ExpandTemplatesParams("x").prop(ExpandTemplatesParams.Prop.Wikitext)
    ).request.params shouldBe Vector("prop" -> Multi(Seq("volatile")), "text" -> Single("x"))
  }

  it should "fail loudly, naming the field, for an answer without a selected field" in {
    intercept[DecodeError](
      run(
        ExpandTemplates("x"),
        "action" -> "expandtemplates",
        "prop" -> "wikitext",
        "text" -> "x"
      )(Reply.json("""{"expandtemplates":{}}"""))
    ).getMessage should include("field wikitext")
  }

  it should "not compile a read of a field that was not selected or a duplicate selection" in {
    typeCheckErrors(
      """ExpandTemplates("x").decode(response("{}")).ttl"""
    ).head.message should include("value ttl is not a member of")
    typeCheckErrors("ExpandTemplates.ttl ++ ExpandTemplates.ttl").head.message should
      include("selected twice")
  }

  private val everyCompareField = Compare.ids ++ Compare.title ++ Compare.diff ++
    Compare.diffsize ++ Compare.rel ++ Compare.size ++ Compare.timestamp ++ Compare.user ++
    Compare.comment ++ Compare.parsedcomment ++ Compare.visibility ++ Compare.archive

  "Compare" should "decode a diff of two texts, with no side fields for a text side" in {
    val r = run(
      Compare(
        Compare.diff ++ Compare.diffsize ++ Compare.ids ++ Compare.title ++ Compare.size ++
          Compare.timestamp,
        CompareParams()
          .fromslots("main")
          .fromtextSlot("main", "line one")
          .toslots("main")
          .totextSlot("main", "line two")
      ),
      "action" -> "compare",
      "prop" -> "diff|diffsize|ids|size|timestamp|title",
      "fromslots" -> "main",
      "fromtext-main" -> "line one",
      "toslots" -> "main",
      "totext-main" -> "line two"
    )(fixture("compare"))
    r.body should include("diff-deletedline")
    r.body should include("""<ins class="diffchange diffchange-inline">two</ins>""")
    r.diffsize shouldBe 462L
    (r.fromid, r.fromrevid, r.fromns, r.fromtitle) shouldBe ((None, None, None, None))
    (r.toid, r.torevid, r.tons, r.totitle) shouldBe ((None, None, None, None))
    (r.fromsize, r.tosize, r.fromtimestamp, r.totimestamp) shouldBe ((None, None, None, None))
  }

  private val everyCompareProp =
    "comment|diff|diffsize|ids|parsedcomment|rel|size|timestamp|title|user"

  it should "decode every field of two revisions, a hidden user and comment as None with their flags" in {
    val r = run(
      Compare.revisions(RevisionId(5001), RevisionId(5002), everyCompareField),
      "action" -> "compare",
      "prop" -> everyCompareProp,
      "fromrev" -> "5001",
      "torev" -> "5002"
    )(fixture("compare-revisions"))
    (r.fromid, r.fromrevid, r.fromns, r.fromtitle) shouldBe
      ((Some(PageId(101)), Some(RevisionId(5001)), Some(Namespace.Main), Some("Example page")))
    (r.toid, r.torevid, r.tons, r.totitle) shouldBe
      ((Some(PageId(101)), Some(RevisionId(5002)), Some(Namespace.Main), Some("Example page")))
    (r.fromsize, r.tosize, r.fromtimestamp, r.totimestamp) shouldBe
      ((Some(120L), Some(139L), Some(at(5)), Some(at(6))))
    (r.fromuser, r.fromuserid, r.touser, r.touserid) shouldBe
      ((Some(UserTarget.Ip("192.0.2.1")), None, None, None))
    val named = Compare.user.decode(
      ujson
        .read(
          """{"fromuser":"imported>Example","fromuserid":0,"touser":"ExampleUser","touserid":1001}"""
        )
        .obj
    )
    (named.fromuser, named.touser) shouldBe
      (
        Some(UserTarget.Interwiki("imported>Example")),
        Some(UserTarget.Name(UserName("ExampleUser")))
      )
    (r.fromcomment, r.fromparsedcomment, r.tocomment, r.toparsedcomment) shouldBe
      ((Some("Example edit"), Some("Example edit"), None, None))
    val neighbours: (Option[RevisionId], Option[RevisionId]) = (r.prev, r.next)
    neighbours shouldBe ((Some(RevisionId(5000)), None))
    r.body should include("Example added line")
    r.diffsize shouldBe 335L
    (r.fromtexthidden, r.fromuserhidden, r.fromcommenthidden, r.fromsuppressed) shouldBe
      ((false, false, false, false))
    (r.totexthidden, r.touserhidden, r.tocommenthidden, r.tosuppressed) shouldBe
      ((false, true, true, true))
    (r.fromarchive, r.toarchive) shouldBe ((false, false))
  }

  it should "read a deleted page's revision: no page id, the archive flag" in {
    val r = run(
      Compare.revisions(RevisionId(5001), RevisionId(5002)),
      "action" -> "compare",
      "prop" -> "diff|ids|title",
      "fromrev" -> "5001",
      "torev" -> "5002"
    )(
      Reply.json(
        """{"compare":{"fromid":0,"fromrevid":5001,"fromns":0,"fromtitle":"Example page",""" +
          """"fromtexthidden":true,"fromarchive":true,"toid":101,"torevid":5002,"tons":0,""" +
          """"totitle":"Example page","body":""}}"""
      )
    )
    (r.fromid, r.fromrevid, r.fromtexthidden, r.fromarchive) shouldBe
      ((None, Some(RevisionId(5001)), true, true))
    (r.toid, r.toarchive, r.body) shouldBe ((Some(PageId(101)), false, ""))
  }

  it should "read an answer the server writes as an empty array, rel alone with no neighbour" in {
    val r = run(
      Compare(
        Compare.rel,
        CompareParams()
          .from(Compare.Side.Rev(RevisionId(5001)))
          .to(Compare.Side.Rev(RevisionId(5002)))
      ),
      "action" -> "compare",
      "prop" -> "rel",
      "fromrev" -> "5001",
      "torev" -> "5002"
    )(fixture("compare-rel-empty"))
    (r.prev, r.next) shouldBe ((None, None))
  }

  it should "still refuse an answer that is an array with items" in {
    intercept[DecodeError](
      run(
        Compare(
          Compare.rel,
          CompareParams()
            .from(Compare.Side.Rev(RevisionId(5001)))
            .to(Compare.Side.Rev(RevisionId(5002)))
        ),
        "action" -> "compare",
        "prop" -> "rel",
        "fromrev" -> "5001",
        "torev" -> "5002"
      )(Reply.json("""{"compare":[5000]}"""))
    ).getMessage should include("not an object")
  }

  it should "send the default selection for two revisions" in {
    Compare.revisions(RevisionId(5001), RevisionId(5002)).request shouldBe ApiRequest(
      "compare",
      Vector(
        "prop" -> Multi(Seq("diff", "ids", "title")),
        "fromrev" -> Single("5001"),
        "torev" -> Single("5002")
      )
    )
    Compare.revisions(RevisionId(5001), RevisionId(5002)).request shouldBe
      Compare.revisions(RevisionId(5001), RevisionId(5002), Compare.default).request
    Compare(
      Compare.diffsize,
      CompareParams()
        .from(Compare.Side.Rev(RevisionId(1)))
        .to(Compare.Side.Rev(RevisionId(2)))
        .prop(CompareParams.Prop.Diff)
    ).request.params shouldBe
      Vector("prop" -> Multi(Seq("diffsize")), "fromrev" -> Single("1"), "torev" -> Single("2"))
  }

  it should "leave a side whose text is hidden from the reader to ApiError missingcontent" in {
    intercept[ApiError](
      run(
        Compare.revisions(RevisionId(5001), RevisionId(5002), Compare.diff),
        "action" -> "compare",
        "prop" -> "diff",
        "fromrev" -> "5001",
        "torev" -> "5002"
      )(err("missingcontent"))
    ).code shouldBe "missingcontent"
  }

  it should "fail with IncompleteDiff when the server warns it could not load a side" in {
    val warned = Reply.json(
      """{"warnings":[{"code":"difference-bad-new-revision","text":"cannot load","module":"compare"}],
        |"compare":{"body":"","fromrevid":5001,"torevid":5002}}""".stripMargin
    )
    val e = intercept[CompareError.IncompleteDiff](
      run(
        Compare.revisions(RevisionId(5001), RevisionId(5002), Compare.diff),
        "action" -> "compare",
        "prop" -> "diff",
        "fromrev" -> "5001",
        "torev" -> "5002"
      )(warned)
    )
    e.code shouldBe "difference-bad-new-revision"
    e.getMessage should include("incomplete diff")
  }

  it should "read an empty body without a warning as no difference" in {
    run(
      Compare.revisions(RevisionId(5001), RevisionId(5002), Compare.diff),
      "action" -> "compare",
      "prop" -> "diff",
      "fromrev" -> "5001",
      "torev" -> "5002"
    )(Reply.json("""{"compare":{"body":"","fromrevid":5001,"torevid":5002}}""")).body shouldBe ""
  }

  it should "refuse slots, whose answer has no body, before sending anything" in {
    refused(
      Compare(
        Compare.diff,
        CompareParams()
          .from(Compare.Side.Rev(RevisionId(1)))
          .to(Compare.Side.Rev(RevisionId(2)))
          .slots("main")
      )
    ).getMessage should startWith("slots")
  }

  it should "fail loudly, naming the field, for an answer without a selected field" in {
    intercept[DecodeError](
      run(
        Compare.revisions(RevisionId(5001), RevisionId(5002), Compare.diff),
        "action" -> "compare",
        "prop" -> "diff",
        "fromrev" -> "5001",
        "torev" -> "5002"
      )(Reply.json("""{"compare":{"fromrevid":5001,"torevid":5002}}"""))
    ).getMessage should include("field body")
  }

  it should "not compile a read of a field that was not selected or a duplicate selection" in {
    typeCheckErrors(
      """Compare.revisions(RevisionId(1), RevisionId(2), Compare.diff).decode(response("{}")).diffsize"""
    ).head.message should include("value diffsize is not a member of")
    typeCheckErrors("Compare.default ++ Compare.ids").head.message should include("selected twice")
  }
