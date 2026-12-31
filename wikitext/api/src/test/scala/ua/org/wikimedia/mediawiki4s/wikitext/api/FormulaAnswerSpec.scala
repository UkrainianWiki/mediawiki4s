package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, EntitySource}
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Limits
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.{Wikidata, WikidataSettings}

class FormulaAnswerSpec extends AnswerCases("formula", ApiCase.formulas, FormulaAnswerSpec.api):

  "action=parse" should "tell the modules and styles of formulas" in allAnswerAsMediaWiki(40)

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
