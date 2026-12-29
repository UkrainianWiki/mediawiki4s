package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import java.util.concurrent.atomic.AtomicLong

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

class EntitySourceSpec extends AnyFlatSpec with Matchers:

  private def id(text: String): EntityId = EntityId.parse(text).get

  private val example =
    """{"id":"Q2","type":"item","labels":{"uk":{"language":"uk","value":"Зразок"}},
      |"descriptions":{"en":{"language":"en","value":"made up"}},"claims":[],
      |"sitelinks":{"ukwiki":{"site":"ukwiki","title":"Зразок","badges":[]},
      |"enwiki":{"site":"enwiki","title":"Example","badges":[]}}}""".stripMargin

  // PHP writes an empty object as a list
  private val bare = """{"id":"P31","type":"property","datatype":"string","labels":[]}"""
  private val named =
    """{"id":"P2","type":"property","labels":{"en":{"language":"en","value":"kind"}}}"""

  private val source =
    EntitySource.of(Vector(example, """{"id":"Q5","redirect":"Q2"}""", bare, named), "ukwiki")

  "A map of entities" should "tell an item, a redirect and what is missing" in {
    source.entities(Vector(id("Q2"), id("Q5"), id("Q9"))) shouldBe Map(
      id("Q2") -> EntityAnswer.Found(example),
      id("Q5") -> EntityAnswer.Redirect(id("Q2")),
      id("Q9") -> EntityAnswer.Missing
    )
  }

  it should "find an item by its page" in {
    source.itemsOf(Vector(PageTitle("Зразок"), PageTitle("Example"))) shouldBe
      Map(PageTitle("Зразок") -> Some(id("Q2")), PageTitle("Example") -> None)
    source.itemsWith("enwiki", Vector("Example", "Зразок")) shouldBe
      Map("Example" -> Some(id("Q2")), "Зразок" -> None)
    source.itemsWith("dewiki", Vector("Example")) shouldBe Map("Example" -> None)
  }

  it should "find a property by its label in a language" in {
    source.properties(Vector("kind", "Зразок"), "en") shouldBe
      Map("kind" -> Some(id("P2")), "Зразок" -> None)
    source.properties(Vector("kind"), "uk") shouldBe Map("kind" -> None)
  }

  "The names of entities" should "be read from the whole entities, once each" in {
    val counted = AtomicLong()
    val kept = KeptEntities(source, 1)
    def terms(of: String, languages: String*) =
      kept.terms(id(of), languages.toVector, length => counted.addAndGet(length): Unit)
    val names = Terms(Map("uk" -> "Зразок"), Map("en" -> "made up"), None)
    terms("Q2", "uk", "de") shouldBe names
    terms("Q2", "en") shouldBe names
    terms("Q5", "uk") shouldBe names.copy(mergedInto = Some(id("Q2")))
    terms("P31", "uk") shouldBe Terms.Empty
    terms("Q9", "uk") shouldBe Terms.Empty
    counted.get shouldBe (example.length + bare.length).toLong
  }

  it should "be those that the source has apart" in {
    val apart = new EntitySource:
      def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] = Map.empty
      def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] = Map.empty
      override def terms(ids: Vector[EntityId], languages: Vector[String]): Map[EntityId, Terms] =
        ids.map(_ -> Terms(languages.map(code => code -> code).toMap, Map.empty, None)).toMap
    val kept = KeptEntities(apart, 1)
    kept.terms(id("Q2"), Vector("uk"), _ => ()).labels shouldBe Map("uk" -> "uk")
    kept.terms(id("Q2"), Vector("en"), _ => ()).labels shouldBe Map("uk" -> "uk", "en" -> "en")
  }

  "A source" should "leave out what it does not know" in {
    val partial = new EntitySource:
      def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] = Map.empty
      def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
        ids.collect { case one if one == id("Q5") => one -> EntityAnswer.Redirect(id("Q2")) }.toMap
    partial.terms(Vector(id("Q5"), id("Q2")), Vector("uk")) shouldBe empty
    partial.properties(Vector("kind"), "en") shouldBe empty
    partial.itemsWith("enwiki", Vector("Example")) shouldBe empty
  }
