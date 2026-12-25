package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.concurrent.duration.*
import scala.util.Random

import org.apache.jena.query.QueryFactory
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.*
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{
  ComparedWithJena,
  Direction,
  Rule,
  RuleVocabulary
}
import ua.org.wikimedia.mediawiki4s.dumps.categories.LinkId

class DifferenceSpec extends AnyFlatSpec with Matchers with ComparedWithJena:

  private val Seed = 20261225L
  private val Graphs = 50
  private val Enough = 60.seconds

  /** `one MINUS { other }`, each rule giving its links alone, so that no other variable of the same
    * name joins the two.
    */
  private def minus(one: Compared, other: Compared): Compared =
    val prefixes = RuleVocabulary.Prefixes.map((prefix, iri) => s"PREFIX $prefix: <$iri>")
    def links(rule: Rule) = s"{ SELECT DISTINCT ?parent ?child WHERE {\n${rule.text}\n} }"
    val query = s"${prefixes.mkString(" ")} SELECT ?parent ?child WHERE " +
      s"{ ${links(one.rule)} MINUS ${links(other.rule)} }"
    Compared(one.rule, QueryFactory.create(query))

  "The difference of two rules" should "be the one MINUS the other, both ways" in {
    val one = patterned("one", "?child schema:about/wdt:P301 ?m .")
    val other = patterned("other", "?child mediawiki:pages ?n . FILTER(?n > 1)")
    val random = Random(Seed)
    val sizes = Vector.fill(Graphs)(made(random, Vector.empty)).map { wiki =>
      val facts = wiki.facts
      val decider = MadeBook.of(Vector.empty, Vector.empty).decider(facts)
      val difference = RuleDifference.of(decider, one.rule, other.rule)
      def named(links: Vector[LinkId]) = links.map { link =>
        SmallLink(facts.graph.parent(link).value, facts.graph.child(link).value)
      }.toSet
      val graph = jenaGraph(wiki)
      jena(graph, minus(one, other), None, Enough) shouldBe Some(named(difference.onlyA))
      jena(graph, minus(other, one), None, Enough) shouldBe Some(named(difference.onlyB))
      difference.both shouldBe decider.selects(one.rule).size - difference.onlyA.size
      (difference.onlyA.size, difference.onlyB.size, difference.both)
    }
    // Not of nothing.
    sizes.count((a, b, both) => a > 0 && b > 0 && both > 0) should be > Graphs / 2
  }

  "The links that two rulebooks decide otherwise" should "be those that their blame counts" in {
    val made = MadeTopic(
      Vector(Filled("Physics", 1, 0, 0), Filled("Light", 1, 0, 0), Filled("Ray", 1, 0, 0)),
      Vector("Physics" -> "Light", "Light" -> "Ray"),
      Vector.empty
    )
    val before = made.decider(Vector(Mark.Link(Direction.Follow, "Physics", "Light", "made up")))
    val after = before.withEntry(Entry.OfMark(Mark.Lock("Light", "made up")))
    val changed = Blame.changed(before, after)
    changed shouldBe Blame.of(before, after).changed
    changed.map(of => (made.name(of.link), of.before.state, of.after.state)) shouldBe
      Vector(("Light > Ray", State.Undecided, State.Stopped))
    Blame.changed(before, before) shouldBe empty
  }
