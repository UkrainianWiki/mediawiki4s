package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ExpansionSite, Limits, PageCase, PageSource}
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
    val served = new ServedWiki:
      val site: ExpansionSite = wiki.site
      val rules: PageRules =
        PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)
      val source: PageSource =
        PageCase("a", "Own", "", Map("Модуль:M" -> module, "A" -> "a")).source
      def saved(page: PageAsked): Option[SavedPage] = None
    val api = WikitextApi(served, LuaModules(), Limits.Default, () => wiki.at)
    val asked = Vector("action" -> "parse", "title" -> "Own", "text" -> "{{#invoke:M|f}}") ++
      Vector("contentmodel" -> "wikitext", "prop" -> "text|templates", "formatversion" -> "2")
    val told = api.answer(asked).json("parse")
    told("text").str should include("falsefalse")
    told("templates").arr.map(_("title").str).toVector shouldBe Vector("A", "Модуль:M")

  "A title" should "be of a module when no message tells of documentation" in:
    val page = CasesWiki(ApiCase.saved).site.syntax.titles.parse("Модуль:X/doc").toOption.get
    ContentModels.of(page, "") shouldBe "Scribunto"
    ContentModels.of(page, "Module:$1/doc") shouldBe "wikitext"

  private val OfCode =
    Set("css", "user", "module", "module-page").map(name => s"parse-model-$name")
