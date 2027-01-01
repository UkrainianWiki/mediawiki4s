package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.concurrent.duration.*
import scala.util.Random

import org.apache.jena.query.QueryFactory
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark, OwnProject, TopicFile}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.*
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.MadeGraph
import ua.org.wikimedia.mediawiki4s.bots.topics.project.*
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{
  ComparedWithJena,
  Direction,
  Rule,
  RuleVocabulary
}
import ua.org.wikimedia.mediawiki4s.bots.topics.SmallLink
import ua.org.wikimedia.mediawiki4s.dumps.categories.RatingNames.{Kind, Level, Weight}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{LinkId, RatingNames}
import ua.org.wikimedia.mediawiki4s.record.{Importance, Quality}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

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
    val before = made.decider(
      Vector(Mark.Link(Direction.Follow, CategoryName("Physics"), CategoryName("Light"), "made up"))
    )
    val after = before.withEntry(Entry.OfMark(Mark.Lock(CategoryName("Light"), "made up")))
    val changed = Blame.changed(before, after)
    changed shouldBe MadeBlame.of(before, after).changed
    changed.map(of => (made.name(of.link), of.before.state, of.after.state)) shouldBe
      Vector(("Light > Ray", State.Undecided, State.Stopped))
    Blame.changed(before, before) shouldBe empty
  }

  "The difference of two rulebooks" should "tell two texts of a rule that are shown alike" in {
    val made = MadeTopic(Vector(Filled("Physics", 1, 0, 0)), Vector.empty, Vector.empty)
    val one = MadeBook.stopsNamed("Light")
    val other = one.copy(text = one.text + "# the same\n")
    val before = made.decider(Vector.empty, "Light")
    val difference =
      BookDifference.of(before, before.withEntry(Entry.OfRule(other)))
    val shown = Vector("rules/Light-stop.rq, a rule: made up, with another text on the other side")
    (difference.onlyBefore, difference.onlyAfter) shouldBe ((shown, shown))
    (difference.changed, difference.lists) shouldBe ((Vector.empty, Vector.empty))
  }

  it should "compare the topics that only have a file" in {
    val made = MadeGraph(
      Vector("Physics", "Light"),
      Vector("Physics" -> "Light"),
      MadeGraph.in(3, "Light")
    )
    def of(files: TopicFile*): Decider = MadeTopic.decider(
      made,
      Vector.empty,
      Vector("Physics" -> "Light"),
      Vector.empty,
      files.toVector
    )
    val own = Mark.Link(Direction.Follow, CategoryName("Physics"), CategoryName("Light"), "made up")
    val file = TopicFile(
      CategoryName("Physics"),
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector(own),
      None,
      None
    )
    val difference = BookDifference.of(of(), of(file))
    difference.changed.map(_.topic) shouldBe Vector(Some(made.node("Physics")))
    difference.lists.map(_.certain) shouldBe Vector(ListChange(0, 3, 3, 0))
    difference.blame.certain.opened.causes.map(_.articles) shouldBe Vector(3)
    difference.onlyAfter shouldBe Vector(
      "topic Physics: a file of its own",
      "topic Physics: link follow Physics > Light, made up"
    )
  }

  it should "tell a file of a topic that says nothing but its topic" in {
    val made = MadeGraph(Vector("Physics"), Vector.empty, Vector.empty)
    def of(files: TopicFile*) =
      MadeTopic.decider(made, Vector.empty, Vector.empty, Vector.empty, files.toVector)
    val none = Vector.empty
    val file = TopicFile(CategoryName("Physics"), none, none, none, none, None, None)
    val difference = BookDifference.of(of(), of(file))
    difference.onlyBefore shouldBe empty
    difference.onlyAfter shouldBe Vector("topic Physics: a file of its own")
  }

  it should "tell the lines about projects and ratings, which decide no link" in {
    val made = MadeGraph(Vector("Physics"), Vector.empty, Vector.empty)
    def file(project: Option[OwnProject], beside: Option[ProjectName]) = TopicFile(
      CategoryName("Physics"),
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      project,
      beside
    )
    def of(topic: TopicFile, ratings: Option[RatingNames]): Decider =
      val decider = MadeTopic.decider(made, Vector.empty, Vector.empty, Vector.empty, Vector(topic))
      Decider(
        decider.facts,
        MadeBook
          .of(Vector.empty, Vector.empty)
          .book
          .copy(
            topics = Vector(topic),
            ratings = ratings
          )
      )
    val kinds = Vector(Kind(Some(Quality("FA", 0)), "Featured"), Kind(None, "Articles"))
    val names = RatingNames(
      "of the project",
      kinds,
      Vector(Level(Some(Quality("I", 1)), "of level I")),
      Vector(Weight(Some(Importance("top", 0)), "of importance"), Weight(None, "of none"))
    )
    val before = of(file(None, None), None)
    val after = of(
      file(Some(OwnProject.Named("Light")), Some(ProjectName("en.example", "Optics"))),
      Some(names)
    )
    val difference = BookDifference.of(before, after)
    difference.onlyBefore shouldBe empty
    difference.onlyAfter shouldBe Vector(
      "ratings.tsv: project of the project",
      "ratings.tsv: kind FA: Featured",
      "ratings.tsv: kind -: Articles",
      "ratings.tsv: level I: of level I",
      "ratings.tsv: importance top: of importance",
      "ratings.tsv: importance -: of none",
      "ratings.tsv: qualities, the best first: FA, I",
      "ratings.tsv: importances, the best first: top",
      "topic Physics: project Light",
      "topic Physics: project of en.example, Optics"
    )
    val none = BookDifference.of(after, of(file(Some(OwnProject.NoProject), None), Some(names)))
    none.onlyAfter shouldBe Vector("topic Physics: project -")
    // Which quality is the better is told too, and the order of other lines is not.
    val ranks = Vector(Kind(None, "Articles"), Kind(Some(Quality("FA", 1)), "Featured"))
    val turned =
      names.copy(kinds = ranks, levels = Vector(Level(Some(Quality("I", 0)), "of level I")))
    BookDifference
      .of(of(file(None, None), Some(names)), of(file(None, None), Some(turned)))
      .onlyAfter shouldBe Vector("ratings.tsv: qualities, the best first: I, FA")
  }
