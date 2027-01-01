package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.*
import ua.org.wikimedia.mediawiki4s.bots.topics.{
  SmallCategory,
  SmallLink,
  SmallStatement,
  SmallWiki
}
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class SelectionsSpec extends AnyFlatSpec with Matchers:

  private val Link = "?child mediawiki:isInCategory ?parent ."

  /** The clauses of a rule whose pattern has `lines` after the link, one clause in each. */
  private def rule(lines: String*): Rule =
    val text = (Vector("# stop", "# reason: a test", Link) ++ lines).mkString("\n")
    RuleParser.parse("a-rule", text).fold(error => fail(error.toString), identity)

  private val About = "?child schema:about/wdt:P31 wd:Q5 ."
  private val NotTopic = "FILTER NOT EXISTS { ?topic schema:about/wdt:P31 wd:Q5 }"

  /** Which of the clauses `lines`, by their places, are the topic's part of their rule. */
  private def ofTopic(lines: String*): Set[Int] =
    val whole = rule(lines*)
    val parts = Parts(whole)
    parts.link should contain(rule().where.head)
    whole.where.filter(parts.topic.contains) shouldBe parts.topic
    whole.where.filterNot(parts.topic.contains) shouldBe parts.link
    parts.topic.map(whole.where.indexOf(_) - 1).toSet

  "The topic's part of a rule" should "be the clauses that only the topic joins" in {
    ofTopic(About, NotTopic) shouldBe Set(1)
    ofTopic("?topic schema:about ?t .", About, "?t wdt:P31 ?k .", "FILTER(?k != wd:Q5)") shouldBe
      Set(0, 2, 3)
    ofTopic("?topic rdfs:label ?t .", "FILTER(STRLEN(?t) > 4)") shouldBe Set(0, 1)
  }

  it should "hold nothing that a chain of variables joins to the link" in {
    ofTopic(About) shouldBe Set.empty
    ofTopic("FILTER(?topic != ?child)") shouldBe Set.empty
    ofTopic("FILTER NOT EXISTS { ?topic schema:about ?i . ?parent schema:about ?i }") shouldBe
      Set.empty
    ofTopic(
      "?topic schema:about ?t .",
      "?t wdt:P31 ?k .",
      "?k wdt:P279 ?m .",
      "?child schema:about ?m ."
    ) shouldBe Set.empty
    // One clause of the topic alone beside one that joins it to the link.
    ofTopic(NotTopic, "FILTER(?topic != ?child)") shouldBe Set(0)
  }

  it should "tell a name in two EXISTS from one variable" in {
    ofTopic(
      "FILTER EXISTS { ?child schema:about ?x }",
      "FILTER EXISTS { ?topic schema:about ?x }"
    ) shouldBe Set(1)
    ofTopic("?child schema:about ?x .", "FILTER EXISTS { ?topic schema:about ?x }") shouldBe
      Set.empty
  }

  // Selecting

  private val wiki = SmallWiki(
    Vector(
      SmallCategory(CategoryName("Root"), None, 0),
      SmallCategory(CategoryName("Person"), Some(101), 0),
      SmallCategory(CategoryName("Thing"), Some(102), 0)
    ),
    Vector(SmallLink(0, 1), SmallLink(0, 2)),
    Vector(SmallStatement(Property.InstanceOf, 101, 5))
  )

  private final class Recorded:
    private val asked = ConcurrentLinkedQueue[(String, Option[CategoryNode])]()
    private val facts = wiki.facts
    private val engine = RuleEngine(facts)

    val selections: Selections = Selections(
      facts,
      (rule, topic) =>
        asked.add("run" -> topic): Unit
        engine.run(rule, topic)
      ,
      (rule, topic) =>
        asked.add("holds" -> topic): Unit
        engine.holds(rule, topic)
    )

    def all: Vector[(String, Option[CategoryNode])] = asked.asScala.toVector

  private val person = Some(wiki.node("Person"))
  private val thing = Some(wiki.node("Thing"))

  "Selections" should "judge the topic's part once for a topic and run the rest once" in {
    val recorded = Recorded()
    val stop = rule(About, NotTopic)
    def size(topic: Option[CategoryNode]): Int = recorded.selections(stop, topic).size
    size(person) shouldBe 0
    recorded.all shouldBe Vector("holds" -> person)
    size(thing) shouldBe 1
    size(None) shouldBe 1
    Vector(person, thing, None).foreach(size)
    // The rest is this rule.
    recorded.selections(rule(About), person).size shouldBe 1
    recorded.all shouldBe
      Vector("holds" -> person, "holds" -> thing, "run" -> None, "holds" -> None)
  }

  it should "run a rule whole for each topic when the topic is joined to the link" in {
    val recorded = Recorded()
    val stop = rule(NotTopic, "FILTER(?topic != ?child)")
    Vector(person, thing, person, None).map(recorded.selections(stop, _).size) shouldBe
      Vector(0, 1, 0, 2)
    recorded.all shouldBe Vector("run" -> person, "run" -> thing, "run" -> None)
  }
