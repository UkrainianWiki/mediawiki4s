package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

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

  "Terms" should "be read from the entities in the languages asked" in {
    val asked = Vector(id("Q2"), id("Q5"), id("P31"), id("Q9"))
    val terms = Terms(Map("uk" -> "Зразок"), Map.empty, None)
    source.terms(asked, Vector("uk", "de")) shouldBe Map(
      id("Q2") -> terms,
      id("Q5") -> terms.copy(mergedInto = Some(id("Q2"))),
      id("P31") -> Terms.Empty,
      id("Q9") -> Terms.Empty
    )
    source.terms(Vector(id("Q2")), Vector("en")) shouldBe
      Map(id("Q2") -> Terms(Map.empty, Map("en" -> "made up"), None))
  }

  it should "leave out what the source does not know" in {
    val partial = new EntitySource:
      def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] = Map.empty
      def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
        ids.collect { case one if one == id("Q5") => one -> EntityAnswer.Redirect(id("Q2")) }.toMap
    partial.terms(Vector(id("Q5"), id("Q2")), Vector("uk")) shouldBe empty
    partial.properties(Vector("kind"), "en") shouldBe empty
    partial.itemsWith("enwiki", Vector("Example")) shouldBe empty
  }
