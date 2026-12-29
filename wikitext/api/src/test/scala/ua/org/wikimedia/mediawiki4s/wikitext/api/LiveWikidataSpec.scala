package ua.org.wikimedia.mediawiki4s.wikitext.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ExpansionSite, Limits, PageSource}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageRules

/** Pages of a live wiki that take something from Wikidata. */
class LiveWikidataSpec extends AnyFlatSpec with Matchers:

  import LiveEntitiesSpec.{usageAsked, usageOf}
  import LiveWikidataSpec.*
  import LiveWikiSpec.Asked

  "A page of a live wiki" should "have the values of its item" in:
    val asked = Asked.withWikidata(
      LiveEntitiesSpec.wholeOf("Q1")(Item),
      LiveEntitiesSpec.namesOf("uk|mul|en", "P1")(Property)
    )(site("WikibaseClient"), usageOf("Example")("Q1" -> "C.P1", "Q1" -> "S"))
    val api = apiOf(asked)
    api.answer(Request).problems shouldBe empty
    textOf(api.answer(Request)) should include("a value of it")
    asked.isWhole()

  it should "be made with a problem when Wikidata does not answer, and be asked for again" in:
    val asked = Asked.withWikidata(
      LiveEntitiesSpec.wholeOf("Q1")(Reply.status(503)),
      LiveEntitiesSpec.wholeOf("Q1")(Item),
      LiveEntitiesSpec.namesOf("uk|mul|en", "P1")(Property)
    )(site("WikibaseClient"), usageOf("Example")("Q1" -> "C.P1", "Q1" -> "S"))
    val api = apiOf(asked)
    val without = api.answer(Request)
    without.errorCode shouldBe None
    without.problems.map(_.kind) should matchPattern { case Vector(Kind.ItemNotKnown(_)) => }
    textOf(without) should include("{{#property:P1}}")
    asked.now = asked.now.plus(LiveEntities.Pause)
    textOf(api.answer(Request)) should include("a value of it")
    asked.isWhole()

  "A page of a wiki without Wikibase" should "be as it is without the items of Wikidata" in:
    val unknown = Reply.json(
      """{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues","text":"x",
        |"data":{"values":["wbentityusage"]},"module":"query"}],"query":{}}""".stripMargin
    )
    val asked = Asked(site("Cite"), Step.api(usageAsked("Example")*)(unknown))
    val answer = apiOf(asked, hasItems = false).answer(Request)
    val before = CasesWiki.api.answer(Request)
    textOf(answer) shouldBe textOf(before)
    answer.problems shouldBe before.problems
    asked.isWhole()

private object LiveWikidataSpec:

  private val Request = Vector(
    "action" -> "parse",
    "format" -> "json",
    "formatversion" -> "2",
    "title" -> "Example",
    "contentmodel" -> "wikitext",
    "prop" -> "text",
    "text" -> "It has {{#property:P1}}."
  )

  private val Item = "Q1" ->
    """{"type":"item","id":"Q1","labels":{},"descriptions":{},"aliases":{},"sitelinks":{
      |"ukwiki":{"site":"ukwiki","title":"Example","badges":[]}},"claims":{"P1":[
      |{"mainsnak":{"snaktype":"value","property":"P1","datatype":"string",
      |"datavalue":{"value":"a value of it","type":"string"}},"type":"statement",
      |"id":"Q1$1","rank":"normal"}]}}""".stripMargin

  private val Property = "P1" ->
    """{"type":"property","id":"P1","datatype":"string","labels":{},"descriptions":{}}"""

  private def textOf(answer: ApiAnswer): String = answer.json("parse")("text").str

  /** What the wiki says of itself: that it is `ukwiki`, in Ukrainian, with `extension`. */
  private def site(extension: String): Step =
    val answer = ujson.read(Fixtures.load("/siteinfo", "site"))
    answer("query")("general")("wikiid") = "ukwiki"
    answer("query")("extensions") = ujson.Arr(ujson.Obj("type" -> "wikibase", "name" -> extension))
    LiveEntitiesSpec.Site.copy(reply = Reply.json(ujson.write(answer)))

  /** The API of the cases' wiki, whose pages and items come from the wiki that is `asked`. */
  private def apiOf(asked: LiveWikiSpec.Asked, hasItems: Boolean = true): WikitextApi =
    val cases = CasesWiki(ApiCase.saved, hasItems)
    val wiki = new ServedWiki:
      def site: ExpansionSite = cases.site
      def rules: PageRules = cases.rules
      def source: PageSource = cases.source
      def saved(page: PageAsked): Option[SavedPage] = cases.saved(page)
      override def expect(page: PageTitle, called: Vector[PageTitle]): Unit =
        asked.live.expect(page, called)
    WikitextApi(wiki, asked.live.scripting, Limits.Default, () => ApiCase.saved.wiki.at)
