package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.util.concurrent.atomic.AtomicReference

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ExpansionSite, Limits, PageSource}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageRules
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

class ExpectedPagesSpec extends AnyFlatSpec with Matchers:

  private type Told = Vector[(PageTitle, Vector[PageTitle])]

  private def toldBy(params: (String, String)*): Told =
    val told = AtomicReference[Told](Vector.empty)
    val cases = CasesWiki(ApiCase.saved)
    val wiki = new ServedWiki:
      def site: ExpansionSite = cases.site
      def rules: PageRules = cases.rules
      def source: PageSource = cases.source
      def saved(page: PageAsked): Option[SavedPage] = cases.saved(page)
      override def expect(page: PageTitle, called: Vector[PageTitle]): Unit =
        told.updateAndGet(_ :+ (page -> called)): Unit
    WikitextApi(wiki, LuaModules(), Limits.Default, () => ApiCase.saved.wiki.at)
      .answer(params.toVector): Unit
    told.get

  private val text = "text" -> "{{B|{{A}}}} {{A}} {{#if:x|{{C}}}}"

  "A wiki" should "be told before a text is rendered what the text calls" in:
    val called = Vector("B", "A", "C").map(name => PageTitle(s"Шаблон:$name"))
    toldBy("action" -> "parse", "title" -> "X", "contentmodel" -> "wikitext", text) shouldBe
      Vector(PageTitle("X") -> called)
    toldBy("action" -> "expandtemplates", "title" -> "X", "prop" -> "wikitext", text) shouldBe
      Vector(PageTitle("X") -> called)

  it should "not be told of a text without a call, whatever its page has" in:
    toldBy(
      "action" -> "expandtemplates",
      "title" -> "X",
      "prop" -> "wikitext",
      "text" -> "a [[b]]"
    ) shouldBe
      empty
    // one that calls no page may take something from Wikidata
    toldBy(
      "action" -> "expandtemplates",
      "title" -> "X",
      "prop" -> "wikitext",
      "text" -> "{{lc:A}}"
    ) shouldBe Vector(PageTitle("X") -> Vector.empty)

  it should "not be told of a text that is not rendered" in:
    toldBy(
      "action" -> "parse",
      "title" -> "X",
      "contentmodel" -> "wikitext",
      "prop" -> "wikitext",
      text
    ) shouldBe empty
