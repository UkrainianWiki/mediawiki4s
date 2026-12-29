package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import java.util.concurrent.atomic.AtomicInteger

import scala.collection.immutable.VectorMap

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.Php
import ua.org.wikimedia.mediawiki4s.wikitext.lua.{LuaLimits, LuaModules}

/** What pages with modules do with the items, beside the answers of `SavedWikidataSpec`. */
class WikidataSpec extends AnyFlatSpec with Matchers:

  private def id(text: String): EntityId = EntityId.parse(text).get

  private def item(number: Int): String =
    s"""{"id":"Q$number","type":"item","labels":{"uk":{"language":"uk","value":"назва $number"}}}"""

  private val Changed =
    """{"id":"Q1","type":"item","claims":{"P1":[{"type":"statement","id":"Q1-1","rank":"normal",
      |"mainsnak":{"snaktype":"value","property":"P1","datatype":"string",
      |"datavalue":{"value":"так","type":"string"}}}]}}""".stripMargin

  private val source = EntitySource.of(
    Vector(
      Changed,
      """{"id":"Q2","redirect":"Q1"}""",
      """{"id":"Q3","redirect":"Q2"}""",
      """{"id":"Q4","redirect":"Q99"}"""
    ) ++ (10 to 13).map(item),
    "ukwiki"
  )

  private val saved = SavedWikidata.answers

  private def expanded(
      module: String,
      text: String,
      from: EntitySource = source,
      most: Int = 500,
      limits: LuaLimits = LuaLimits.Default
  ): Expansion =
    val pages = PageCase("", "Сторінка", "", VectorMap("Модуль:M" -> module)).source
    val lua = LuaModules(limits)
      .having(Wikidata(from, WikidataSettings("ukwiki", most, "https://wiki.example.org")))
    Expander(saved.site, pages, Limits.Default, lua).expand(PageTitle("Сторінка"), text, saved.at)

  "An item that a module changed" should "be whole for the next module and the next call" in {
    val module = """
      local p = {}
      function p.spoil()
        local own = mw.wikibase.getEntity('Q1')
        own.labels = 'none'
        local all = mw.wikibase.getAllStatements('Q1', 'P1')
        all[1].mainsnak.datavalue.value = 'ні'
        all[1] = nil
        return #mw.wikibase.getAllStatements('Q1', 'P1')
      end
      function p.read()
        return mw.wikibase.getEntity('Q1').claims.P1[1].mainsnak.datavalue.value
          .. mw.wikibase.getAllStatements('Q1', 'P1')[1].mainsnak.datavalue.value
      end
      return p"""
    expanded(module, "{{#invoke:M|spoil}} {{#invoke:M|read}}").text shouldBe "1 тактак"
  }

  "A merged item" should "be read where it was merged into, but only one step" in {
    val module = """return { read = function(frame)
      local item = mw.wikibase.getEntity(frame.args[1])
      return item and item.id or 'nil'
    end }"""
    val done = expanded(module, "{{#invoke:M|read|Q2}} {{#invoke:M|read|Q3}} {{#invoke:M|read|Q4}}")
    done.text shouldBe "Q1 nil nil"
    done.problems shouldBe empty
  }

  "What the source does not know" should "leave the call as it is, unlike what is missing" in {
    val module = """return { read = function(frame)
      return tostring(mw.wikibase.getLabel(frame.args[1])) .. tostring(mw.wikibase.entityExists(frame.args[1]))
    end }"""
    val partial = new EntitySource:
      def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] = Map.empty
      def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
        ids.filter(_ == id("Q98")).map(_ -> EntityAnswer.Missing).toMap
    val done = expanded(module, "{{#invoke:M|read|Q98}} {{#invoke:M|read|Q99}}", partial)
    done.text shouldBe "nilfalse {{#invoke:M|read|Q99}}"
    done.problems.map(_.kind) shouldBe Vector(Kind.ItemNotKnown("Q99"))
  }

  "A page" should "read no more entities than the wiki lets it, each as often as it likes" in {
    val module = """return { read = function(frame)
      for i = 1, 1000 do mw.wikibase.getEntity('Q10') end
      for i = 11, tonumber(frame.args[1]) do mw.wikibase.getEntity('Q' .. i) end
      return 'read'
    end }"""
    expanded(module, "{{#invoke:M|read|12}}", most = 3).text shouldBe "read"
    // The notice has {{WBREPONAME}}, which is not here
    expanded(module, "{{#invoke:M|read|13}}", most = 3).problems should have size 1
  }

  "An item" should "be asked for and read once a page" in {
    val asked = AtomicInteger()
    val counted = new EntitySource:
      def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] =
        source.itemsOf(titles)
      def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
        asked.incrementAndGet()
        source.entities(ids)
    val kept = KeptEntities(counted, 1)
    val parsed = AtomicInteger()
    def parse(text: String): Option[Php] =
      parsed.incrementAndGet()
      Some(Php.Whole(text.length.toLong))
    Vector.fill(3)(kept.whole(id("Q1"), parse)).distinct should have size 1
    parsed.get shouldBe 1
    asked.get shouldBe 1
  }

  it should "count as memory of the page" in {
    val long = "а" * 3000000
    val large = EntitySource.of(
      Vector(s"""{"id":"Q1","type":"item","labels":{"uk":{"language":"uk","value":"$long"}}}"""),
      "ukwiki"
    )
    val module = """return { read = function() return #mw.wikibase.getEntity('Q1').id end }"""
    expanded(module, "{{#invoke:M|read}}", large).text shouldBe "2"
    val little = LuaLimits.Default.copy(bytes = 5000000)
    expanded(module, "{{#invoke:M|read}}", large, limits = little).text should not be "2"
  }

  "The items" should "not be there without the extension" in {
    val pages =
      PageCase(
        "",
        "Сторінка",
        "",
        VectorMap("Модуль:M" -> "return mw.wikibase.getLabel('Q1')")
      ).source
    Expander(saved.site, pages, Limits.Default, LuaModules())
      .expand(PageTitle("Сторінка"), "{{#invoke:M|x}}", saved.at)
      .problems
      .map(_.kind) shouldBe Vector(Kind.NoLuaLibrary("mw.wikibase"))
  }
