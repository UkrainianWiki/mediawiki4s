package ua.org.wikimedia.mediawiki4s.bots.topics.decide

import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.*
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{
  Property,
  StatementSource,
  Statements,
  Wanted
}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{Direction, Rule, RuleParser}
import ua.org.wikimedia.mediawiki4s.bots.topics.{SmallCategory, SmallLink, SmallWiki}
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class EntryCountSpec extends AnyFlatSpec with Matchers:

  private val small = SmallWiki(
    Vector("A", "B_за_C", "D", "E").map(title => SmallCategory(CategoryName(title), None, 0)),
    Vector(SmallLink(0, 1), SmallLink(1, 2), SmallLink(1, 3), SmallLink(2, 3)),
    Vector.empty
  )

  private def rule(name: String, direction: String, pattern: String): Rule =
    RuleParser
      .parse(
        name,
        s"# $direction\n# reason: a test\n?child mediawiki:isInCategory ?parent .\n$pattern"
      )
      .fold(error => fail(error.message), identity)

  private val book = Rulebook(
    WikiFile("en.example", "Category", CategoryName("A"), Vector.empty, None),
    Vector(
      rule("split", "follow", "?parent rdfs:label ?p . FILTER(CONTAINS(?p, \" за \"))"),
      rule("all", "stop", ""),
      rule("instance", "stop", "?child schema:about/wdt:P31 wd:Q5 .")
    ),
    Vector(
      new Mark.Link(Direction.Stop, CategoryName("B за C"), CategoryName("D"), "made up"),
      Mark.Discuss(CategoryName("A"), CategoryName("B за C"), "made up"),
      Mark.Lock(CategoryName("D"), "made up"),
      Mark.Lock(CategoryName("Gone"), "made up")
    ),
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Set.empty,
    None,
    "0123456789ab",
    Map.empty
  )

  "The counts" should "say of each entry how many links it selects and decides" in {
    val facts = small.facts
    EntryCount.all(facts.graph, Decider(facts, book)) shouldBe Vector(
      EntryCount("all", Some(Direction.Stop), 4, 0),
      EntryCount("instance", Some(Direction.Stop), 0, 0),
      EntryCount("split", Some(Direction.Follow), 2, 1),
      EntryCount("lock D", Some(Direction.Stop), 1, 1),
      EntryCount("link discuss A > B за C", None, 1, 1),
      EntryCount("link stop B за C > D", Some(Direction.Stop), 1, 1)
    )
  }

  "The notes" should "name what the rules and the topics' files ask for and the statements lack" in {
    val country = Statement(Property.parse("P17").get, ItemId(1), false, "made up")
    val topic =
      TopicFile(
        CategoryName("A"),
        Vector.empty,
        Vector(country),
        Vector.empty,
        Vector.empty,
        None,
        None
      )
    val asking = book.copy(topics = Vector(topic))
    def notes(fetched: Vector[Wanted]) =
      val none = Statements.builder("en.example", LocalDate.of(2026, 1, 1), fetched).result()
      Lacking.notes(none, asking).map(_.text)
    notes(Vector.empty) shouldBe Vector(
      "rules/instance.rq: no P31 statements: fetch them",
      "topic A: no P17 statements: fetch them"
    )
    // What was fetched and has no rows is told of no more.
    notes(StatementSource.forRules("en.example")) shouldBe
      Vector("topic A: no P17 statements: fetch them")
    notes(StatementSource.forTopics("en.example", Set(country.property))) shouldBe
      Vector("rules/instance.rq: no P31 statements: fetch them")
  }
