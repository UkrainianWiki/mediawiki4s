package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.util.concurrent.atomic.AtomicBoolean

import scala.collection.mutable
import scala.concurrent.duration.*
import scala.jdk.CollectionConverters.*

import org.scalatest.concurrent.{Eventually, Signaler, ThreadSignaler, TimeLimits}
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

class RuleEngineSpec extends AnyFlatSpec with Matchers with Eventually with TimeLimits:

  given PatienceConfig = PatienceConfig(10.seconds, 5.millis)

  private val Place = 27096213L
  private val Clef = "Clef \uD834\uDD1E music"

  private def category(title: String, item: Long, articles: Int): SmallCategory =
    SmallCategory(CategoryName(title), Some(item).filter(_ > 0), articles)

  private val categories = Vector(
    category("Physics", 101, 2),
    category("Optics", 102, 0),
    category("Physics by country", 103, 0),
    category("Physics in Exampleland", 104, 1),
    category("Exampleland", 105, 5),
    category("No item", 0, 0),
    category("Example City", 106, 0),
    category(Clef, 107, 0)
  )

  private val named = Vector(
    "Physics" -> "Optics",
    "Physics" -> "Physics by country",
    "Physics by country" -> "Physics in Exampleland",
    "Exampleland" -> "Physics in Exampleland",
    "Exampleland" -> "Example City",
    "Physics" -> "No item",
    "No item" -> Clef,
    // A loop of two.
    "Optics" -> "Physics"
  )

  private def says(property: Property, item: Long, value: Long): SmallStatement =
    SmallStatement(property, item, value)

  /** Items: 1 physics, 2 optics, 3 a country, 4 a city; classes: 10 country, 11 city. */
  private val statements = Vector(
    says(Property.MainTopic, 101, 1),
    says(Property.MainTopic, 102, 2),
    says(Property.MainTopic, 105, 3),
    says(Property.MainTopic, 106, 4),
    says(Property.CombinesTopics, 103, 1),
    says(Property.CombinesTopics, 104, 1),
    says(Property.CombinesTopics, 104, 3),
    says(Property.Contains, 101, 20),
    says(Property.Contains, 102, 20),
    says(Property.SubclassOf, 2, 1),
    says(Property.InstanceOf, 3, 10),
    says(Property.InstanceOf, 4, 11),
    // Two classes that are each a subclass of the other.
    says(Property.SubclassOf, 10, 12),
    says(Property.SubclassOf, 12, 10),
    says(Property.SubclassOf, 12, Place),
    says(Property.SubclassOf, 11, 10),
    says(Property.FieldOfOccupation, 4, 3)
  )

  private val wiki =
    def at(title: String): Int = categories.indexWhere(_.name == CategoryName(title))
    SmallWiki(
      categories,
      named.map((parent, child) => SmallLink(at(parent), at(child))),
      statements
    )

  private val all = named.toSet

  private def rule(pattern: String): Rule =
    val text = s"# stop\n# reason: a test\n?child mediawiki:isInCategory ?parent .\n$pattern"
    RuleParser.parse("a-rule", text).fold(error => fail(error.toString), identity)

  private def selected(found: LinkSet, facts: Facts): Set[(String, String)] =
    val links = mutable.Set.empty[(String, String)]
    val graph = facts.graph
    found.foreach { link =>
      links += graph.name(graph.parent(link)).value -> graph.name(graph.child(link)).value
    }
    links.toSet

  private def run(pattern: String, topic: Option[CategoryNode]): Set[(String, String)] =
    val facts = wiki.facts
    selected(RuleEngine(facts).run(rule(pattern), topic), facts)

  private def run(pattern: String): Set[(String, String)] = run(pattern, None)

  private def children(pattern: String): Set[String] = run(pattern).map((_, child) => child)
  private def parents(pattern: String): Set[String] = run(pattern).map((parent, _) => parent)

  "A rule" should "select every link when it asks for nothing more" in {
    run("") shouldBe all
  }

  it should "read a name with spaces and without a prefix" in {
    parents("?parent rdfs:label \"Physics by country\" .") shouldBe Set("Physics by country")
    run("?parent rdfs:label \"Physics_by_country\" .") shouldBe Set.empty
    run("?parent rdfs:label \"Category:Physics\" .") shouldBe Set.empty
    run("?parent rdfs:label ?p . FILTER(CONTAINS(?p, \" by \"))") shouldBe
      Set("Physics by country" -> "Physics in Exampleland")
  }

  it should "find no category by a name with an underscore" in {
    val facts = wiki.facts
    facts.labelled("Physics by country") shouldBe Some(wiki.node("Physics by country"))
    facts.labelled("Physics_by_country") shouldBe None
  }

  it should "read a name back to its category" in {
    run(
      "?child rdfs:label ?c . ?other rdfs:label ?c . ?parent mediawiki:isInCategory ?other ."
    ) shouldBe Set("Physics" -> "Optics", "Optics" -> "Physics")
  }

  it should "read a category's item, and none of a category without one" in {
    children("?child schema:about wd:Q106 .") shouldBe Set("Example City")
    children("?child schema:about ?i .") shouldBe all.map((_, child) => child) - "No item"
    parents("FILTER NOT EXISTS { ?parent schema:about ?i }") shouldBe Set("No item")
  }

  it should "read an item back to every category that has it" in {
    val shared = wiki.copy(categories = categories.map { found =>
      if found.name == CategoryName("No item") then found.copy(item = Some(105)) else found
    })
    val facts = shared.facts
    val pattern = "?parent schema:about ?i . ?other schema:about ?i . FILTER(?other != ?parent)"
    val found = selected(RuleEngine(facts).run(rule(pattern), None), facts)
    found.map((parent, _) => parent) shouldBe Set("No item", "Exampleland")
  }

  it should "count a category's articles and its subcategories" in {
    parents("?parent mediawiki:pages ?n . FILTER(?n > 2)") shouldBe Set("Exampleland")
    children("?child mediawiki:pages 1 .") shouldBe Set("Physics in Exampleland")
    parents("?parent mediawiki:subcategories 3 .") shouldBe Set("Physics")
    children("?child mediawiki:subcategories 0 .") shouldBe
      Set("Physics in Exampleland", "Example City", Clef)
    // From a number back to the categories that have it.
    parents(
      "?parent mediawiki:pages ?n . ?other mediawiki:subcategories ?n . FILTER(?n > 0)"
    ) shouldBe Set("Physics")
  }

  it should "see all the categories the child is in" in {
    run(
      "?child mediawiki:isInCategory ?other . ?other rdfs:label \"Exampleland\" . " +
        "FILTER(?other != ?parent)"
    ) shouldBe Set("Physics by country" -> "Physics in Exampleland")
  }

  it should "follow a path of several steps and of either of two" in {
    children("?child schema:about/wdt:P301 wd:Q2 .") shouldBe Set("Optics")
    run("?parent schema:about/wdt:P301 ?x . ?child schema:about/wdt:P301/wdt:P279 ?x .") shouldBe
      Set("Physics" -> "Optics")
    children("?child schema:about/(wdt:P301|wdt:P971) wd:Q3 .") shouldBe
      Set("Physics in Exampleland")
    run(
      "?parent schema:about/wdt:P301 ?f . ?child schema:about/(wdt:P301|wdt:P971) ?o . " +
        "?o wdt:P425 ?f ."
    ) shouldBe Set("Exampleland" -> "Example City")
  }

  it should "repeat a step, ending in a loop of classes" in {
    val place = "Example City"
    children("?child schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q27096213 .") shouldBe Set(place)
    children("?child schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q11 .") shouldBe Set(place)
    children("?child schema:about/wdt:P301/wdt:P31/wdt:P279+ wd:Q11 .") shouldBe Set.empty
    // On the loop a class is below itself.
    parents("?parent schema:about/wdt:P301/wdt:P31/wdt:P279+ wd:Q10 .") shouldBe Set("Exampleland")
    // Between two variables.
    run(
      "?parent schema:about/wdt:P301/wdt:P31 ?x . " +
        "?child schema:about/wdt:P301/wdt:P31/wdt:P279* ?x ."
    ) shouldBe Set("Exampleland" -> place)
    run(
      "?parent schema:about/wdt:P301 ?x . ?child schema:about/wdt:P301 ?y . ?x wdt:P279* ?y ."
    ) shouldBe Set("Optics" -> "Physics")
  }

  it should "take an item without a statement as the end of its own path" in {
    children("?child schema:about/wdt:P279* wd:Q107 .") shouldBe Set(Clef)
    children("?child schema:about/wdt:P279+ wd:Q107 .") shouldBe Set.empty
  }

  it should "start from a constant item" in {
    children("wd:Q2 wdt:P279* ?x . ?child schema:about/wdt:P301 ?x .") shouldBe
      Set("Optics", "Physics")
    run("wd:Q2 wdt:P279 wd:Q1 .") shouldBe all
    run("wd:Q1 wdt:P279 wd:Q2 .") shouldBe Set.empty
  }

  it should "take an item too large for a statement" in {
    run("?child schema:about/wdt:P279* wd:Q99999999999 .") shouldBe Set.empty
  }

  private val Labelled = "?parent rdfs:label ?p . ?child rdfs:label ?c . "

  it should "put each test of a text" in {
    children(s"$Labelled FILTER(STRSTARTS(?c, \"Physics\"))") shouldBe
      Set("Physics", "Physics by country", "Physics in Exampleland")
    children(s"$Labelled FILTER(STRENDS(?c, \"land\"))") shouldBe Set("Physics in Exampleland")
    children(Labelled + "FILTER(REGEX(?c, \"^[A-Z][a-z]+$\"))") shouldBe Set("Physics", "Optics")
    run(s"$Labelled FILTER(CONTAINS(?c, ?p))") shouldBe
      Set("Physics" -> "Physics by country", "Exampleland" -> "Physics in Exampleland")
    run(s"$Labelled FILTER(?p = \"Optics\" || STRENDS(?c, \"City\"))") shouldBe
      Set("Optics" -> "Physics", "Exampleland" -> "Example City")
    children(s"$Labelled FILTER(!CONTAINS(?c, \"s\") && ?c != \"No item\")") shouldBe
      Set("Example City")
  }

  it should "compare numbers in each way" in {
    def counts(test: String): Set[String] = parents(s"?parent mediawiki:pages ?n . FILTER($test)")
    val none = Set("Optics", "Physics by country", "No item")
    counts("?n = 2") shouldBe Set("Physics")
    counts("?n != 0") shouldBe Set("Physics", "Exampleland")
    counts("?n < 2") shouldBe none
    counts("?n <= 2") shouldBe none + "Physics"
    counts("?n > 2") shouldBe Set("Exampleland")
    counts("?n >= 2") shouldBe Set("Physics", "Exampleland")
    counts("?n - 3 + 1 = 0") shouldBe Set("Physics")
  }

  it should "compute each function, a character outside the plane being one" in {
    def child(test: String): Set[String] = children(s"$Labelled FILTER($test)")
    child("STRLEN(?c) = 12 && STRENDS(?c, \"music\")") shouldBe Set(Clef)
    child("SUBSTR(?c, 7) = \" music\"") shouldBe Set(Clef)
    child("SUBSTR(?c, 6, 1) = \"\uD834\uDD1E\"") shouldBe Set(Clef)
    child("SUBSTR(?c, 13) = \"\" && STRSTARTS(?c, \"Clef\")") shouldBe Set(Clef)
    child("SUBSTR(?c, 1, STRLEN(?c) - 20) = \"\"") shouldBe
      all.map((_, title) => title) - "Physics in Exampleland"
    child("LCASE(?c) = \"example city\"") shouldBe Set("Example City")
    child("STRBEFORE(?c, \" \") = \"Example\"") shouldBe Set("Example City")
    child("STRBEFORE(?c, \" \") = \"\"") shouldBe Set("Optics", "Physics")
    child("REPLACE(?c, \"[a-z]+\", \"-\") = \"E- C-\"") shouldBe Set("Example City")
    child("CONCAT(\"(\", ?c, \")\") = \"(Optics)\"") shouldBe Set("Optics")
  }

  it should "ask for all with a NOT EXISTS in a NOT EXISTS" in {
    run(
      """?parent schema:about ?pi . ?child schema:about ?ci .
        |FILTER EXISTS { ?pi wdt:P971 ?a }
        |FILTER NOT EXISTS { ?pi wdt:P971 ?t . FILTER NOT EXISTS { ?ci wdt:P971 ?t } }
        |""".stripMargin
    ) shouldBe Set("Physics by country" -> "Physics in Exampleland")
  }

  it should "let two EXISTS use one name for two things" in {
    run(
      """?child schema:about ?ci . ?parent schema:about ?pi .
        |FILTER EXISTS { ?ci wdt:P301 ?x }
        |FILTER EXISTS { ?pi wdt:P4224 ?x }
        |""".stripMargin
    ) shouldBe Set("Physics" -> "Optics", "Optics" -> "Physics")
  }

  private val places =
    """?child schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q27096213 .
      |FILTER NOT EXISTS { ?topic schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q27096213 }
      |""".stripMargin

  "An engine" should "close a tree of classes once for all the runs of its rules" in {
    val facts = wiki.facts
    val engine = RuleEngine(facts)
    val tree = s"?child schema:about/wdt:P31/wdt:P279* wd:Q${Place.toString} ."
    val first = selected(engine.run(rule(tree), None), facts)
    val kept = engine.closed
    kept should be > 0
    selected(engine.run(rule(tree), None), facts) shouldBe first
    selected(engine.run(rule(s"$tree ?child rdfs:label ?c ."), None), facts) shouldBe first
    engine.closed shouldBe kept
    first shouldBe selected(RuleEngine(facts).run(rule(tree), None), facts)
  }

  "The topic" should "be a place for the place rule, or stop places" in {
    val city = Set("Exampleland" -> "Example City")
    run(places) shouldBe city
    run(places, Some(wiki.node("Physics"))) shouldBe city
    run(places, Some(wiki.node("Exampleland"))) shouldBe Set.empty
  }

  it should "have no facts and equal nothing when there is none" in {
    run("FILTER EXISTS { ?topic rdfs:label ?t }") shouldBe Set.empty
    run("FILTER EXISTS { ?topic mediawiki:pages ?t }") shouldBe Set.empty
    run("FILTER EXISTS { ?topic mediawiki:subcategories ?t }") shouldBe Set.empty
    run("FILTER EXISTS { ?x mediawiki:isInCategory ?topic }") shouldBe Set.empty
    run("FILTER EXISTS { ?topic mediawiki:isInCategory ?x }") shouldBe Set.empty
    run("FILTER(?topic = ?parent || ?topic = ?child)") shouldBe Set.empty
    run("FILTER(?topic != ?parent && ?topic = ?topic)") shouldBe all
  }

  it should "be read as any category when there is one" in {
    val physics = Some(wiki.node("Physics"))
    run("FILTER(?topic = ?parent)", physics).map((_, child) => child) shouldBe
      Set("Optics", "Physics by country", "No item")
    run("?child mediawiki:isInCategory ?topic .", physics).map((_, child) => child) shouldBe
      Set("Optics", "Physics by country", "No item")
    run("?topic mediawiki:isInCategory ?parent .", physics) shouldBe Set("Optics" -> "Physics")
  }

  it should "be judged by what a rule says of it alone" in {
    val engine = RuleEngine(wiki.facts)
    def holds(clauses: String, topic: Option[CategoryNode]): Boolean =
      val whole = rule(clauses)
      engine.holds(whole.copy(where = Parts(whole).topic), topic)
    val physics = Some(wiki.node("Physics"))
    holds("?topic schema:about/wdt:P301 ?t .", physics) shouldBe true
    holds("?topic schema:about/wdt:P301 ?t . ?t wdt:P31 ?k .", physics) shouldBe false
    holds("?topic schema:about ?t .", None) shouldBe false
    holds("FILTER NOT EXISTS { ?topic schema:about ?t }", None) shouldBe true
  }

  /** One parent with more links than one thread is given. */
  private def broad(size: Int): SmallWiki =
    val children =
      Vector.tabulate(size)(at => SmallCategory(CategoryName(s"Child ${at.toString}"), None, 0))
    SmallWiki(
      SmallCategory(CategoryName("Parent"), None, 0) +: children,
      Vector.tabulate(size)(at => SmallLink(0, at + 1)),
      Vector.empty
    )

  private val Broad = 50000

  "A run" should "give each thread's links in their places" in {
    val facts = broad(Broad).facts
    val found =
      RuleEngine(facts).run(rule("?child rdfs:label ?c . FILTER(STRENDS(?c, \"7\"))"), None)
    found.size shouldBe Broad / 10
    val numbers = mutable.ArrayBuffer.empty[Int]
    found.foreach(link => numbers += link.value)
    numbers.toVector shouldBe Vector.range(0, Broad).filter(_ % 10 == 7)
  }

  it should "select nothing in a graph without links" in {
    val facts = SmallWiki(categories, Vector.empty, Vector.empty).facts
    RuleEngine(facts).run(rule(""), None) shouldBe LinkSet.empty(0)
  }

  /** The threads of a run of this spec's rule, whatever another spec runs meanwhile. */
  private def workers: Vector[String] =
    Thread.getAllStackTraces.keySet.asScala.toVector
      .map(_.getName)
      .filter(_.startsWith(RuleEngine.threadName("a-rule")))

  /** Three categories, each in all three: a path of many steps has 3 to their power ways. */
  private val tangle =
    val ends = Vector(0, 1, 2)
    SmallWiki(
      ends.map(at => SmallCategory(CategoryName("a" * 60 + at.toString), None, 0)),
      for
        parent <- ends
        child <- ends
      yield SmallLink(parent, child),
      Vector.empty
    )

  private val endless =
    s"?child ${Vector.fill(60)("mediawiki:isInCategory").mkString("/")}/rdfs:label \"none\" ."

  // The reference to a group keeps Java from remembering where it has failed.
  private val backtracking = "?child rdfs:label ?c . FILTER(REGEX(?c, \"^(a|aa)+\\\\1b$\"))"

  it should "stop at its limit, in a search and in a pattern, and name the rule" in {
    val engine = RuleEngine(tangle.facts, 100.millis)
    Vector(endless, backtracking).foreach { pattern =>
      withClue(pattern.take(60)) {
        intercept[RuleTimeout](engine.run(rule(pattern), None)) shouldBe RuleTimeout("a-rule")
      }
    }
    RuleTimeout("a-rule").getMessage should include("a-rule")
  }

  it should "end when its caller is interrupted, with no thread left" in {
    val interrupted = AtomicBoolean(false)
    val engine = RuleEngine(tangle.facts)
    val slow = rule(endless)
    val caller = Thread.ofPlatform().start { () =>
      try engine.run(slow, None): Unit
      catch case _: InterruptedException => interrupted.set(true)
    }
    eventually(workers should not be empty)
    caller.interrupt()
    caller.join(5000)
    caller.isAlive shouldBe false
    interrupted.get shouldBe true
    eventually(workers shouldBe empty)
  }

  it should "not start for a caller that is interrupted already" in {
    val engine = RuleEngine(wiki.facts)
    Thread.currentThread.interrupt()
    try intercept[InterruptedException](engine.run(rule(""), None))
    finally Thread.interrupted(): Unit
  }

  it should "stop at its limit in a REPLACE that goes back over its text" in {
    // Java remembers where a repeated group has failed, but not where a repeated character has.
    val pattern = ".*" * 12 + "!"
    val replacing = s"?child rdfs:label ?c . FILTER(REPLACE(?c, \"$pattern\", \"\") = \"\")"
    val engine = RuleEngine(tangle.facts, 100.millis)
    intercept[RuleTimeout](engine.run(rule(replacing), None)) shouldBe RuleTimeout("a-rule")
  }

  it should "fail with a reason when a text grows too long" in {
    val copies = "a" * 32
    def nested(depth: Int)(grow: String => String): String =
      Iterator.iterate("?c")(grow).drop(depth).next()
    val replaced = nested(5)(inner => s"REPLACE($inner, \"a\", \"$copies\")")
    val joined = nested(5)(inner => s"CONCAT($inner, $inner, $inner, $inner)")
    Vector(replaced, joined).foreach { grown =>
      val pattern = s"?child rdfs:label ?c . FILTER($grown = \"\")"
      intercept[RuleFailed](RuleEngine(tangle.facts).run(rule(pattern), None)).getMessage shouldBe
        "the rule a-rule failed: a text it makes has more than 10,000 characters"
    }
  }

  /** Many links, the first of them to a category whose name is too long for a pattern that Java
    * goes down the stack for, once for each repetition of a group.
    */
  private val deep =
    val many = broad(Broad)
    many.copy(categories =
      many.categories.updated(1, SmallCategory(CategoryName("ab" * 1000000), None, 0))
    )

  private val Overflowing = "REGEX(?c, \"^(a|b)*$\")"

  it should "fail with the rule's name when one of its threads fails" in {
    val engine = RuleEngine(deep.facts)
    val failure = intercept[RuleFailed] {
      engine.run(rule(s"?child rdfs:label ?c . FILTER($Overflowing)"), None)
    }
    failure.rule shouldBe "a-rule"
    failure.getMessage should include("a-rule")
    failure.getMessage should include("StackOverflowError")
    failure.getCause shouldBe a[StackOverflowError]
    eventually(workers shouldBe empty)
  }

  it should "end all its threads soon after one fails" in {
    // Every other link is searched for longer than anybody waits: its parent is in three
    // categories, each of which is in all three.
    val slow = endless.replace("?child", "?parent")
    val pattern = s"?child rdfs:label ?c . FILTER($Overflowing || EXISTS { $slow })"
    val round = Vector(2, 3, 4)
    val above =
      for
        parent <- round
        child <- 0 +: round
      yield SmallLink(parent, child)
    val tangled = deep.copy(links = deep.links ++ above)
    val engine = RuleEngine(tangled.facts, 1.hour)
    // It interrupts the run when the time is over, which then fails otherwise.
    given Signaler = ThreadSignaler
    failAfter(20.seconds) {
      intercept[RuleFailed](engine.run(rule(pattern), None)).rule shouldBe "a-rule"
    }
    eventually(workers shouldBe empty)
  }
