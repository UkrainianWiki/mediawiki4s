package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import java.util.concurrent.atomic.{AtomicLong, AtomicReference}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, EntitySource, Summary}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

class EntityTextsSpec extends AnyFlatSpec with Matchers:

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
    EntityTexts.of(Vector(example, """{"id":"Q5","redirect":"Q2"}""", bare, named), "ukwiki")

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
    val kept = KeptEntities(source, 1, Vector("uk"), "ukwiki")
    def names(of: String, languages: String*) =
      kept.names(id(of), languages.toVector, length => counted.addAndGet(length): Unit)
    val pages = Map("ukwiki" -> "Зразок", "enwiki" -> "Example")
    val all = Summary(Map("uk" -> "Зразок"), Map("en" -> "made up"), pages, None, isThere = true)
    names("Q2", "uk", "de") shouldBe all
    names("Q2", "en") shouldBe all
    names("Q5", "uk") shouldBe all.copy(mergedInto = Some(id("Q2")))
    names("P31", "uk") shouldBe Summary.Missing.copy(isThere = true)
    names("Q9", "uk") shouldBe Summary.Missing
    counted.get shouldBe (example.length + bare.length).toLong
  }

  it should "be those that the source has apart, each asked for once" in {
    val asked = AtomicReference(Vector.empty[(Vector[String], Vector[String])])
    val apart = new EntitySource:
      def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] = Map.empty
      def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] = Map.empty
      override def summaries(
          ids: Vector[EntityId],
          languages: Vector[String],
          sites: Vector[String]
      ): Map[EntityId, Summary] =
        asked.updateAndGet(_ :+ (languages -> sites)): Unit
        def named(all: Vector[String]) = all.map(code => code -> code).toMap
        ids
          .map(_ -> Summary(named(languages), Map.empty, named(sites), None, isThere = true))
          .toMap
    val kept = KeptEntities(apart, 1, Vector("uk", "mul"), "ukwiki")
    kept.exists(id("Q2")) shouldBe true
    kept.names(id("Q2"), Vector("uk"), _ => ()).labels shouldBe Map("uk" -> "uk", "mul" -> "mul")
    kept.names(id("Q2"), Vector("en"), _ => ()).labels.keySet shouldBe Set("uk", "mul", "en")
    kept.pageOf(id("Q2"), "ukwiki", _ => ()) shouldBe Some("ukwiki")
    kept.pageOf(id("Q2"), "dewiki", _ => ()) shouldBe Some("dewiki")
    asked.get shouldBe Vector(
      Vector("uk", "mul") -> Vector("ukwiki"),
      Vector("en") -> Vector.empty,
      Vector.empty -> Vector("dewiki")
    )
  }

  "A source" should "leave out what it does not know" in {
    val partial = new EntitySource:
      def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] = Map.empty
      def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
        ids.collect { case one if one == id("Q5") => one -> EntityAnswer.Redirect(id("Q2")) }.toMap
    partial.summaries(Vector(id("Q5"), id("Q2")), Vector("uk"), Vector("ukwiki")) shouldBe empty
    partial.properties(Vector("kind"), "en") shouldBe empty
    partial.itemsWith("enwiki", Vector("Example")) shouldBe empty
  }
