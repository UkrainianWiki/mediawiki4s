package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import scala.collection.immutable.VectorMap

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, EntitySource, Summary}
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.Php
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.LuaString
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

  private val source = EntityTexts.of(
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
      .having(
        Wikidata(
          from,
          WikidataSettings("ukwiki", most, "https://wiki.example.org", "Example", hasMaps = true)
        )
      )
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
    val stopped = expanded(module, "{{#invoke:M|read|13}}", most = 3)
    stopped.problems shouldBe empty
    stopped.text should (include("class=\"error\"") and include(
      "Example"
    ) and not include "WBREPONAME")
  }

  "The name of the repository" should "be the wiki's own where it has one" in {
    val lua = LuaModules().having(Wikidata(source, WikidataSettings.wikimedia("ukwiki")))
    def name(messages: Map[String, String]): String =
      val site = saved.site.copy(messages = saved.site.messages ++ messages)
      val pages = PageCase("", "Сторінка", "", VectorMap.empty).source
      Expander(site, pages, Limits.Default, lua)
        .expand(PageTitle("Сторінка"), "{{WBREPONAME}}", saved.at)
        .text
    name(Map.empty) shouldBe "Wikidata"
    name(Map("wikibase-repo-name" -> "Вікідані")) shouldBe "Вікідані"
    Wikidata.MessageKeys should contain("wikibase-repo-name")
  }

  "A value with a map, a formula or notes" should "be a tag, as on Wikimedia's wikis" in {
    def item(value: String, datatype: String): EntitySource = EntityTexts.of(
      Vector(
        s"""{"id":"Q1","type":"item","claims":{"P1":[{"type":"statement","id":"Q1-1",
        |"rank":"normal","mainsnak":{"snaktype":"value","property":"P1","datatype":"$datatype",
        |"datavalue":$value}}]}}""".stripMargin,
        """{"id":"P1","type":"property","datatype":"string"}"""
      ),
      "ukwiki"
    )
    def shown(value: String, datatype: String): String =
      expanded("", "{{#statements:P1|from=Q1}}", item(value, datatype)).text
    def place(
        globe: String,
        latitude: String = "48.85666666666667",
        longitude: String = "2.352222222222222"
    ): String =
      s"""{"type":"globecoordinate","value":{"latitude":$latitude,
         |"longitude":$longitude,"precision":0.0002777777777777778,
         |"globe":"http://www.wikidata.org/entity/$globe"}}""".stripMargin
    shown(place("Q2"), "globe-coordinate") shouldBe
      """<span><span><maplink latitude="48.856666666667" longitude="2.3522222222222">""" +
      """{"type":"Feature","geometry":{"type":"Point",""" +
      """"coordinates":[2.352222222222222,48.85666666666667]}}</maplink></span></span>"""
    shown(place("Q405"), "globe-coordinate") shouldBe
      "<span><span>48°51&#39;24&#34;N, 2°21&#39;8&#34;E</span></span>"
    def onMap(latitude: String, longitude: String): String =
      shown(place("Q2", latitude, longitude), "globe-coordinate")
        .replaceAll(""".*<maplink (.*?)>.*"coordinates":(.*?)}.*""", "$1 $2")
    onMap("0", "-50") shouldBe """latitude="0" longitude="-50" [-50,0]"""
    onMap("50.0", "-1e-7") shouldBe """latitude="50" longitude="-1.0E-7" [-1.0e-7,50]"""
    val text = """{"type":"string","value":"E = m c^2"}"""
    shown(text, "math") shouldBe "<span><span><math>E = m c^2</math></span></span>"
    shown(text, "musical-notation") shouldBe "<span><span><score>E = m c^2</score></span></span>"
  }

  "The wiki's words for no value" should "be wikitext where links are" in {
    val words = "wikibase-snakview-snaktypeselector-novalue" -> "''нема''"
    val site = saved.site.copy(messages = saved.site.messages + words)
    val none = EntityTexts.of(
      Vector(
        """{"id":"Q1","type":"item","claims":{"P1":[{"type":"statement","id":"Q1-1",
          |"rank":"normal","mainsnak":{"snaktype":"novalue","property":"P1"}}]}}""".stripMargin,
        """{"id":"P1","type":"property","datatype":"string"}"""
      ),
      "ukwiki"
    )
    val settings = WikidataSettings.wikimedia("ukwiki")
    val pages = PageCase("", "Сторінка", "", VectorMap.empty).source
    Expander(site, pages, Limits.Default, LuaModules().having(Wikidata(none, settings)))
      .expand(
        PageTitle("Сторінка"),
        "{{#property:P1|from=Q1}} {{#statements:P1|from=Q1}}",
        saved.at
      )
      .text shouldBe "&#39;&#39;нема&#39;&#39; <span><span>''нема''</span></span>"
  }

  "The name and the page of an item" should "be asked for apart from the whole item" in {
    def linked(number: Int, text: String): String =
      s"""{"id":"Q$number","type":"item","labels":{"uk":{"language":"uk","value":"$text"}},
         |"sitelinks":{"ukwiki":{"site":"ukwiki","title":"Друга","badges":[]}}}""".stripMargin
    val first =
      """{"id":"Q1","type":"item","claims":{"P1":[{"type":"statement","id":"Q1-1","rank":"normal",
        |"mainsnak":{"snaktype":"value","property":"P1","datatype":"wikibase-item",
        |"datavalue":{"value":{"id":"Q2"},"type":"wikibase-entityid"}}}]},
        |"sitelinks":{"ukwiki":{"site":"ukwiki","title":"Сторінка","badges":[]}}}""".stripMargin
    val property = """{"id":"P1","type":"property","datatype":"wikibase-item"}"""
    val module = """return { read = function()
      return mw.wikibase.getLabel('Q2') .. ' ' .. tostring(mw.wikibase.getSitelink('Q2')) .. ' ' ..
        tostring(mw.wikibase.entityExists('Q2')) .. ' ' ..
        tostring(mw.wikibase.getLabelByLang('Q2', 'de')) .. ' ' ..
        tostring(mw.wikibase.getSitelink('Q2', 'dewiki')) .. ' ' ..
        tostring(mw.wikibase.entityExists('Q9'))
    end }"""
    val text = "{{#statements:P1}} {{#invoke:M|read}}"
    val own = Vector(first, linked(2, "друга"), property)
    val merged = Vector(first, """{"id":"Q2","redirect":"Q3"}""", linked(3, "друга"), property)
    for (entities, link) <- Vector(own -> "[[Друга|друга]]", merged -> "друга") do
      val whole = EntityTexts.of(entities, "ukwiki")
      val apart = Apart(whole)
      val done = expanded(module, text, apart)
      done.text shouldBe s"<span><span>$link</span></span> друга Друга true nil nil false"
      done.problems shouldBe empty
      val same = expanded(module, text, whole)
      done.text shouldBe same.text
      done.used.entities shouldBe same.used.entities
      apart.askedWhole shouldBe Vector(id("Q1"))
      // at first, for German and for the German wiki
      apart.asked.count(Set("Q2", "Q3").map(id)) shouldBe 3
      done.used.entities.map(_.entity.value) should contain allElementsOf
        (if entities == merged then Vector("Q2", "Q3") else Vector("Q2"))
  }

  it should "be those of the whole item when that is here" in {
    val module = """return { read = function()
      return mw.wikibase.getEntity('Q10').id .. mw.wikibase.getLabel('Q10')
    end }"""
    val apart = Apart(source)
    expanded(module, "{{#invoke:M|read}}", apart).text shouldBe "Q10назва 10"
    apart.asked shouldBe empty
  }

  "An item whose statements or badges are read" should "be asked for only whole" in {
    val module = """return { read = function()
      return #mw.wikibase.getAllStatements('Q1', 'P1') .. #mw.wikibase.getBadges('Q2') ..
        tostring(mw.wikibase.getReferencedEntityId('Q11', 'P1', {'Q1'}))
    end }"""
    val apart = Apart(source)
    expanded(module, "{{#invoke:M|read}}", apart).text shouldBe "10nil"
    apart.asked shouldBe empty
    apart.askedWhole shouldBe Vector("Q1", "Q2", "Q11").map(id)
  }

  "A label or a description in a language written in several ways" should
    "be none when no other way to write it has one" in {
      val terms = """"uk":{"language":"uk","value":"назва"},"de":{"language":"de","value":"Name"}"""
      val named = EntitySource.of(
        Vector(s"""{"id":"Q1","type":"item","labels":{$terms},"descriptions":{$terms}}"""),
        "ukwiki"
      )
      for
        from <- Vector(named, Apart(named))
        read <- Vector("getLabelByLang", "getDescriptionByLang")
        code <- Vector("zh-hans", "sr")
      do
        val module = s"""return { read = function()
          return mw.wikibase.$read('Q1', 'uk') .. tostring(mw.wikibase.$read('Q1', '$code'))
        end }"""
        val done = expanded(module, "{{#invoke:M|read}}", from)
        withClue(s"$read in $code: "):
          done.text shouldBe "назваnil"
          done.problems shouldBe empty
    }

  it should "leave the call as it is when another way to write it has one" in {
    val terms =
      """"uk":{"language":"uk","value":"назва"},"zh-hant":{"language":"zh-hant","value":"名"}"""
    val named = EntitySource.of(
      Vector(s"""{"id":"Q1","type":"item","labels":{$terms},"descriptions":{$terms}}"""),
      "ukwiki"
    )
    for
      from <- Vector(named, Apart(named))
      read <- Vector("getLabelByLang", "getDescriptionByLang")
    do
      val module =
        s"return { read = function() return tostring(mw.wikibase.$read('Q1', 'zh-hans')) end }"
      val done = expanded(module, "{{#invoke:M|read}}", from)
      done.text shouldBe "{{#invoke:M|read}}"
      done.problems.map(_.kind) shouldBe Vector(Kind.NoLanguage("zh-hans"))
  }

  "An item merged twice" should "have no name and no page, also apart" in {
    val module = """return { read = function()
      return tostring(mw.wikibase.getLabel('Q3')) .. tostring(mw.wikibase.getSitelink('Q3')) ..
        tostring(mw.wikibase.entityExists('Q3')) .. tostring(mw.wikibase.entityExists('Q2'))
    end }"""
    for from <- Vector(source, Apart(source)) do
      expanded(module, "{{#invoke:M|read}}", from).text shouldBe "nilnilfalsetrue"
  }

  "An item" should "be asked for and read once a page" in {
    val asked = AtomicInteger()
    val counted = new EntitySource:
      def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] =
        source.itemsOf(titles)
      def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
        asked.incrementAndGet()
        source.entities(ids)
    val kept = KeptEntities(counted, 1, Vector("uk"), "ukwiki")
    val parsed = AtomicInteger()
    val parse: String => Option[Php] = _ =>
      parsed.incrementAndGet()
      Some(Php.Entries(Vector(LuaString.of("id") -> EntityTables.text("Q1"))))
    Vector.fill(3)(kept.whole(id("Q1"), parse)).distinct should have size 1
    parsed.get shouldBe 1
    asked.get shouldBe 1
  }

  it should "count as memory of the page" in {
    val long = "а" * 3000000
    val large = EntityTexts.of(
      Vector(s"""{"id":"Q1","type":"item","labels":{"uk":{"language":"uk","value":"$long"}}}"""),
      "ukwiki"
    )
    val module = """return { read = function() return #mw.wikibase.getEntity('Q1').id end }"""
    expanded(module, "{{#invoke:M|read}}", large).text shouldBe "2"
    val little = LuaLimits.Default.copy(bytes = 5000000)
    expanded(module, "{{#invoke:M|read}}", large, limits = little).text should not be "2"
  }

  "The searches of a page" should "be counted on after a call was given up" in {
    val module = """
      local p = {}
      function p.look()
        local all = {}
        for i = 1, 3 do
          local ok, found = pcall(mw.wikibase.getReferencedEntityId, 'Q1', 'P1', {'Q1'})
          all[i] = ok and tostring(found) or 'too many'
        end
        return table.concat(all, ' ')
      end
      function p.show()
        local snak = mw.wikibase.getBestStatements('Q1', 'P1')[1].mainsnak
        snak.datatype = 'wikibase-lexeme'
        return mw.wikibase.formatValue(snak)
      end
      return p"""
    expanded(module, "{{#invoke:M|look}} {{#invoke:M|show}} {{#invoke:M|look}}").text shouldBe
      "nil nil nil {{#invoke:M|show}} too many too many too many"
  }

  "Labels and pages of items" should "cost what reading the items once does, however often asked" in {
    val long = "а" * 150000
    val large = EntityTexts.of(
      (1 to 20).toVector.map: number =>
        s"""{"id":"Q$number","type":"item","labels":{"uk":{"language":"uk","value":"назва"},
           |"de":{"language":"de","value":"$long"}},
           |"sitelinks":{"ukwiki":{"site":"ukwiki","title":"Сторінка $number","badges":[]}}}""".stripMargin,
      "ukwiki"
    )
    val module = """return { read = function()
      local all = 0
      for i = 1, 20 do
        for _, code in ipairs({'uk', 'en', 'fr', 'pl', 'it', 'es'}) do
          if mw.wikibase.getLabelByLang('Q' .. i, code) then all = all + 1 end
        end
        if mw.wikibase.getSitelink('Q' .. i) then all = all + 1 end
      end
      return all
    end }"""
    def within(work: Long) =
      expanded(module, "{{#invoke:M|read}}", large, limits = LuaLimits.Default.copy(work = work))
    within(12000000).text shouldBe "40"
    within(3000000).problems.map(_.kind) shouldBe Vector(Kind.OverLimit("luaWork"))
  }

  "A property" should "not be looked for by its label when it is asked by its id" in {
    val nameless = new EntitySource:
      def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] = Map.empty
      def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
        ids.map(_ -> EntityAnswer.Missing).toMap
    val module =
      "return { read = function() return tostring(mw.wikibase.resolvePropertyId('P999')) end }"
    expanded(module, "{{#invoke:M|read}}", nameless).text shouldBe "nil"
  }

  "A text that is no entity" should "leave the call as it is, and not look like a missing item" in {
    val texts = Vector("{cut", """{"entities":{"Q1":{"id":"Q1","type":"item"}}}""", "[]")
    val questions = Vector("getEntity('Q1')", "getLabel('Q1')", "getSitelink('Q1')")
    for text <- texts; question <- questions do
      val broken = new EntitySource:
        def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] =
          titles.map(_ -> None).toMap
        def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
          ids.map(_ -> EntityAnswer.Found(text)).toMap
      val module = s"return { read = function() return tostring(mw.wikibase.$question) end }"
      val done = expanded(module, "{{#invoke:M|read}}", broken)
      withClue(s"$question of $text: "):
        done.text shouldBe "{{#invoke:M|read}}"
        done.problems.map(_.kind) shouldBe Vector(Kind.ItemNotKnown("Q1"))
  }

  "The settings of Wikimedia's wikis" should "be stricter for Commons" in {
    WikidataSettings.wikimedia("ukwiki").entitiesOfPage shouldBe 500
    WikidataSettings.wikimedia("commonswiki").entitiesOfPage shouldBe 400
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

/** `whole` with the names and pages of entities apart, and what was asked of it. */
final private class Apart(whole: EntitySource) extends EntitySource:

  private val apart = AtomicReference(Vector.empty[EntityId])
  private val entire = AtomicReference(Vector.empty[EntityId])

  /** The entities whose summaries were asked for, one after another. */
  def asked: Vector[EntityId] = apart.get

  def askedWhole: Vector[EntityId] = entire.get

  def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] = whole.itemsOf(titles)

  def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
    entire.updateAndGet(_ ++ ids): Unit
    whole.entities(ids)

  override def summaries(
      ids: Vector[EntityId],
      languages: Vector[String],
      sites: Vector[String]
  ): Map[EntityId, Summary] =
    apart.updateAndGet(_ ++ ids): Unit
    ids.map(id => id -> summary(id, languages.toSet, sites.toSet)).toMap

  private def summary(id: EntityId, languages: Set[String], sites: Set[String]): Summary =
    whole.entities(Vector(id))(id) match
      case EntityAnswer.Found(json) =>
        val all = EntityJson.summary(json).get
        all.copy(
          labels = all.labels.filter((code, _) => languages(code)),
          descriptions = all.descriptions.filter((code, _) => languages(code)),
          pages = all.pages.filter((site, _) => sites(site))
        )
      case EntityAnswer.Missing      => Summary.Missing
      case EntityAnswer.Redirect(to) =>
        val next = summary(to, languages, sites)
        val shown = if next.mergedInto.isDefined then Summary.Missing else next
        shown.copy(mergedInto = Some(to))
