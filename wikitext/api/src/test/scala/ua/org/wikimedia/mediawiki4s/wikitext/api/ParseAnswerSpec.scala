package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.{HtmlCases, PageRules, ReferenceRules, StyleRules}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

class ParseAnswerSpec extends AnswerCases("parse"):

  "action=parse" should "answer as MediaWiki does" in allAnswerAsMediaWiki(150)

  it should "refuse pages that are no wikitext" in:
    val cases = ApiCase.saved.of("parse").filter(one => OfCode(one.id))
    cases.map(one => CasesWiki.api.answer(one.params).errorCode).distinct shouldBe
      Vector(Some("mediawiki4s-unsupported"))
    cases.map(_.id).toSet shouldBe OfCode

  it should "tell what is not known in a text that is saved" in:
    val answer =
      CasesWiki.api.answer(ApiCase.saved.of("parse").find(_.id == "parse-pst-problems").get.params)
    answer.problems should have size 1
    answer.json("warnings")("parse")("warnings").str should include("NoVariable")

  it should "be new each time, so that who gets it may change it" in:
    val asked = Vector("action" -> "parse", "text" -> "a", "contentmodel" -> "wikitext") ++
      Vector("prop" -> "jsconfigvars", "formatversion" -> "2")
    CasesWiki.api.answer(asked).json("parse")("jsconfigvars")("a") = 1
    CasesWiki.api.answer(asked).json("parse")("jsconfigvars") shouldBe ujson.Obj()

  it should "count the pages of which a module asks whether they are of disambiguation" in:
    val wiki = HtmlCases.disambiguation.wiki
    val module = "return { f = function() local a = mw.title.new('A').isDisambiguationPage " +
      "return tostring(mw.title.getCurrentTitle().isDisambiguationPage) .. tostring(a) end }"
    val api = apiOf(wiki, PageCase("a", "Own", "", Map("Модуль:M" -> module, "A" -> "a")).source)
    val asked = Vector("action" -> "parse", "title" -> "Own", "text" -> "{{#invoke:M|f}}") ++
      Vector("contentmodel" -> "wikitext", "prop" -> "text|templates", "formatversion" -> "2")
    val told = api.answer(asked).json("parse")
    told("text").str should include("falsefalse")
    told("templates").arr.map(_("title").str).toVector shouldBe Vector("A", "Модуль:M")

  it should "count the index page of a work among the templates, as MediaWiki does" in:
    val scans = HtmlCases.englishScans
    val (index, scan) = (PageTitle("Index:Book.djvu"), PageTitle("Page:Book.djvu/1"))
    val texts =
      PageSource.of(Map(index -> "", scan -> "text"), scans.wiki.site.syntax)
    val source = new PageSource:
      export texts.{exist, pages}
      override def scans(asked: PageTitle): Option[ScansOf] =
        Option.when(asked == index)(ScansOf.of(index, Vector(Scan(scan, "1"))))
    val asked = Vector("action" -> "parse", "title" -> "Own", "contentmodel" -> "wikitext") ++
      Vector("text" -> "<pages index=\"Book.djvu\" from=1 to=1 />", "prop" -> "templates") :+
      ("formatversion" -> "2")
    val told = apiOf(scans.wiki, source).answer(asked).json("parse")
    told("templates").arr.map(_("title").str) should contain allOf (index.value, scan.value)

  "A title" should "be of a module when no message tells of documentation" in:
    val page = CasesWiki(ApiCase.saved).site.syntax.titles.parse("Модуль:X/doc").toOption.get
    ContentModels.of(page, "") shouldBe "Scribunto"
    ContentModels.of(page, "Module:$1/doc") shouldBe "wikitext"

  private def apiOf(wiki: Answers, pages: PageSource): WikitextApi =
    val served = new ServedWiki:
      val site: ExpansionSite = wiki.site
      val rules: PageRules =
        PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)
      val source: PageSource = pages
      def saved(page: PageAsked): Option[SavedPage] = None
    WikitextApi(served, LuaModules(), Limits.Default, () => wiki.at)

  private val OfCode =
    Set("css", "user", "module", "module-page").map(name => s"parse-model-$name")
