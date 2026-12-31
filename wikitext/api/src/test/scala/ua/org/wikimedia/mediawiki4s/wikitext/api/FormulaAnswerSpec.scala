package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, EntitySource}
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Limits
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.{Wikidata, WikidataSettings}

class FormulaAnswerSpec extends AnswerCases("formula", ApiCase.formulas, FormulaAnswerSpec.api):

  "action=parse" should "tell the modules and styles of formulas" in allAnswerAsMediaWiki(40)

  // `differs.tsv` lets the order of some differ, and with it all that they name.
  it should "name the same ones as MediaWiki, whatever their order" in {
    for
      one <- ApiCase.formulas.of("formula")
      list <- Vector("modules", "modulestyles")
    do
      withClue(s"${one.id} $list: "):
        named(FormulaAnswerSpec.api.answer(one.params).json, list) shouldBe named(one.answer, list)
  }

  private def named(answer: ujson.Value, list: String): Vector[String] =
    val found =
      for
        parse <- answer.objOpt.flatMap(_.get("parse"))
        all <- parse.obj.get(list)
      yield all.arr.map(_.str).toVector.sorted
    found.getOrElse(Vector.empty)

private object FormulaAnswerSpec:

  /** The wiki had no items, which is the same as one whose items are not there. */
  private val withoutItems = new EntitySource:
    def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] = Map.empty
    def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
      ids.map(_ -> EntityAnswer.Missing).toMap

  lazy val api: WikitextApi =
    WikitextApi(
      CasesWiki(ApiCase.formulas),
      LuaModules().having(Wikidata(withoutItems, WikidataSettings.wikimedia("ukwiki"))),
      Limits.Default,
      () => ApiCase.formulas.wiki.at
    )
