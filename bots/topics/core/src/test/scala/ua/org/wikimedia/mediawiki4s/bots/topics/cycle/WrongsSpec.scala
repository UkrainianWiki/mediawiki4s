package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{Judges, MadeGraph, WhyWrong}
import ua.org.wikimedia.mediawiki4s.bots.topics.{
  Property,
  Scope,
  SmallCategory,
  SmallLink,
  SmallStatement,
  SmallWiki,
  Statements,
  Wanted
}
import ua.org.wikimedia.mediawiki4s.dumps.categories.LinkId

class WrongsSpec extends AnyFlatSpec with Matchers:

  private val Many = 20

  private def found(made: MadeTopic, stopped: (String, String)*): Vector[Wrong] =
    Wrongs.of(made.decider(stopped*), made.judges, 0, Many).findings

  // Physics leaves itself at Sight; Football is beside it, and both lead on to Painters.
  private val physics = MadeTopic(
    Vector(
      Filled("Physics", 40, 5, 0),
      Filled("Optics", 90, 10, 0),
      Filled("Sight", 5, 5, 20),
      Filled("Art", 0, 2, 30),
      Filled("Painters", 0, 0, 10),
      Filled("Teams", 0, 0, 25)
    ),
    Vector(
      "Physics" -> "Optics",
      "Optics" -> "Sight",
      "Sight" -> "Art",
      "Art" -> "Painters",
      "Art" -> "Sight",
      "Optics" -> "Teams",
      "Teams" -> "Painters"
    ),
    Vector.empty
  )

  "A finding" should "be the link where the way leaves the topic, and what only it brings" in {
    val first = found(physics).head
    physics.name(first.link) shouldBe "Optics > Sight"
    // The painters come by Teams too.
    (first.brings, first.loses) shouldBe ((50, 5))
    // Of the places behind it the one with the most wrong articles.
    physics.titles(first.way) shouldBe Vector("Physics", "Optics", "Sight", "Art")
    first.way.map(tally => (tally.belong, tally.differ, tally.wrong)) shouldBe
      Vector((40, 5, 0), (90, 10, 0), (5, 5, 20), (0, 2, 30))
    first.marked shouldBe 2
  }

  it should "be counted again without those before it" in {
    // With Sight stopped, the painters come by Teams alone.
    found(physics).map(one => (physics.name(one.link), one.brings)) shouldBe
      Vector("Optics > Sight" -> 50, "Optics > Teams" -> 35)
  }

  it should "be ranked by that, not by what it brought at first" in {
    // Alone A brings 12, B 10 and C 6. Without A, C brings the ten it shared with it.
    val made = MadeTopic(
      Vector(
        Filled("Topic", 40, 0, 0),
        Filled("A", 0, 0, 12),
        Filled("B", 0, 0, 10),
        Filled("C", 0, 0, 6)
      ),
      Vector("Topic" -> "A", "Topic" -> "B", "Topic" -> "C"),
      Vector.fill(10)(Vector("A", "C"))
    )
    found(made).map(one => (made.name(one.link), one.brings)) shouldBe
      Vector("Topic > A" -> 12, "Topic > C" -> 16, "Topic > B" -> 10)
  }

  it should "stand for all the ways through its link" in {
    val made = MadeTopic(
      Vector(
        Filled("Topic", 40, 0, 0),
        Filled("Gate", 0, 0, 10),
        Filled("Left", 0, 0, 20),
        Filled("Right", 0, 0, 30)
      ),
      Vector("Topic" -> "Gate", "Gate" -> "Left", "Gate" -> "Right"),
      Vector.empty
    )
    found(made).map(one => (made.name(one.link), one.brings)) shouldBe
      Vector("Topic > Gate" -> 60)
  }

  it should "not be made of a mere difference between the wikis, nor of few articles" in {
    val made = MadeTopic(
      Vector(
        Filled("Topic", 40, 0, 0),
        Filled("Differing", 0, 780, 0),
        Filled("Small", 0, 0, 4)
      ),
      Vector("Topic" -> "Differing", "Topic" -> "Small"),
      Vector.empty
    )
    found(made) shouldBe empty
  }

  it should "be made of what is wrong below a place where the wikis only differ" in {
    val made = MadeTopic(
      Vector(
        Filled("Topic", 50, 0, 0),
        Filled("Differing", 0, 780, 0),
        Filled("Goal", 0, 0, 1000)
      ),
      Vector("Topic" -> "Differing", "Differing" -> "Goal"),
      Vector.empty
    )
    found(made).map(one => (made.name(one.link), one.brings)) shouldBe
      Vector("Differing > Goal" -> 1000)
  }

  it should "not be made of a link that is stopped" in {
    found(physics, "Optics" -> "Sight", "Optics" -> "Teams") shouldBe empty
  }

  it should "show some of its wrong articles, each with the reason" in {
    val first = found(physics).head
    first.examples.size shouldBe Wrongs.Examples
    first.examples.map(_.article).distinct.size shouldBe Wrongs.Examples
    first.examples.map(_.why).distinct shouldBe
      Vector(WhyWrong.Nowhere(Vector("de.example", "fr.example")))
  }

  it should "offer the lines that stop the link and that want it" in {
    val first = found(physics).head
    first.stop.line shouldBe
      "link\tstop\tCategory:Optics\tCategory:Sight\tleads out of Physics"
    first.follow.line shouldBe
      "link\tfollow\tCategory:Optics\tCategory:Sight\tbelongs here, though it leads out of Physics"
  }

  "The findings" should "be as many as are asked for" in {
    Wrongs.of(physics.decider(), physics.judges, 0, 1).findings.size shouldBe 1
  }

  they should "not depend on the order of the input" in {
    def told(made: MadeTopic) =
      found(made).map(one => (made.name(one.link), made.titles(one.way), one.brings, one.loses))
    val turned = MadeTopic(
      physics.categories.head +: physics.categories.tail.reverse,
      physics.links.reverse,
      Vector.empty
    )
    told(turned) shouldBe told(physics)
  }

  they should "come with the wrong places on whose way nothing falls" in {
    val made = MadeTopic(
      Vector(Filled("Topic", 5, 0, 40), Filled("Below", 1, 0, 9), Filled("Beside", 0, 0, 60)),
      Vector("Topic" -> "Below", "Topic" -> "Beside"),
      Vector.empty
    )
    val told = Wrongs.of(made.decider(), made.judges, 0, Many)
    told.findings.map(one => made.name(one.link)) shouldBe Vector("Topic > Beside")
    told.unmarked.map(made.titles) shouldBe Vector(Vector("Topic"), Vector("Topic", "Below"))
    Wrongs.of(physics.decider(), physics.judges, 0, Many).unmarked shouldBe empty
  }

  they should "be none without a judge" in {
    Wrongs.of(physics.decider(), Judges.of(None, None), 0, Many) shouldBe
      Wrongs(Vector.empty, Vector.empty)
  }

  "A link's relation" should "be what Wikidata says of its two main topics" in {
    val wiki = SmallWiki(
      Vector(
        SmallCategory("Physics", Some(11), 0),
        SmallCategory("Optics", Some(12), 0),
        SmallCategory("Lamps", Some(13), 0),
        SmallCategory("Other", None, 0)
      ),
      Vector(SmallLink(0, 1), SmallLink(1, 2), SmallLink(1, 3)),
      Vector(
        SmallStatement(Property.MainTopic, 11, 1),
        SmallStatement(Property.MainTopic, 12, 2),
        SmallStatement(Property.MainTopic, 13, 3),
        SmallStatement(Property.PartOf, 2, 1),
        SmallStatement(Property.StudiedBy, 2, 1),
        SmallStatement(Property.HasUse, 2, 3)
      )
    )
    val facts = wiki.facts
    (0 until facts.graph.links).toVector.map { link =>
      Relation.of(facts.graph, facts.statements, LinkId(link)).found
    } shouldBe Vector(
      Vector(Relation(Property.PartOf, true), Relation(Property.StudiedBy, true)),
      Vector(Relation(Property.HasUse, false)),
      Vector.empty
    )
  }

  it should "tell which properties were not fetched" in {
    val made = MadeGraph(Vector("Topic", "Goal"), Vector("Topic" -> "Goal"), Vector.empty)
    def relations(fetched: Property*): Relations =
      val sets = fetched.toVector.map(Wanted(_, Scope.Whole))
      val statements = Statements.builder("en.example", made.graph.date, sets).result()
      Relation.of(made.graph, statements, LinkId(0))
    relations(Relation.Read*) shouldBe Relations(Vector.empty, Vector.empty)
    relations(Relation.Read.filter(_ != Property.HasUse)*) shouldBe
      Relations(Vector.empty, Vector(Property.HasUse))
  }
