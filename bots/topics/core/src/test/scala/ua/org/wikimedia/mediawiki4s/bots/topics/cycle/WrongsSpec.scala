package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Property, Scope, Statements, Wanted}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{Judges, MadeGraph, WhyWrong}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.bots.topics.{
  SmallCategory,
  SmallLink,
  SmallStatement,
  SmallWiki
}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ItemId, LinkId}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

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

  it should "tell what each link below it on the way would bring" in {
    found(physics).head.lower.map(step =>
      (physics.name(step.link), step.brings, step.loses)
    ) shouldBe
      Vector(("Sight > Art", 30, 0))
  }

  it should "be counted again without those before it" in {
    // With Sight stopped, the painters come by Teams alone.
    found(physics).map(one => (physics.name(one.link), one.brings)) shouldBe
      Vector("Optics > Sight" -> 50, "Optics > Teams" -> 35)
  }

  it should "not be made of what is behind a link to discuss, also when another way brings it" in {
    val made = MadeTopic(
      Vector(Filled("Topic", 40, 0, 0), Filled("Songs", 0, 0, 30), Filled("Verse", 5, 0, 12)),
      Vector("Topic" -> "Songs", "Topic" -> "Verse", "Verse" -> "Songs"),
      Vector.empty
    )
    // Verse is undecided, and so are the songs that it brings too.
    val asked = made.decider(
      Vector(Mark.Discuss(CategoryName("Topic"), CategoryName("Songs"), "every song?"))
    )
    val of = Wrongs.of(asked, made.judges, 0, Many)
    (of.whole, of.toDiscuss) shouldBe ((12, 30))
    of.findings.map(one => (made.name(one.link), one.brings)) shouldBe
      Vector("Topic > Verse" -> 12)
    of.findings.flatMap(_.examples).map(_.article.value).forall(_ >= 70) shouldBe true
    Wrongs.of(made.decider(), made.judges, 0, Many).whole shouldBe 42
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

  it should "offer the line that stops the link, and tell all that leaves with it" in {
    val first = found(physics).head
    first.stop.map(_.line) shouldBe
      Right("link\tstop\tCategory:Optics\tCategory:Sight\tleads out of Physics")
    first.takes shouldBe Judged(62, 5, 7, 50)
    first.standing shouldBe None
  }

  it should "offer no line where more that belongs would leave than is clearly wrong" in {
    val made = MadeTopic(
      Vector(Filled("Topic", 40, 0, 0), Filled("Gate", 0, 0, 20), Filled("Good", 30, 0, 0)),
      Vector("Topic" -> "Gate", "Gate" -> "Good"),
      Vector.empty
    )
    found(made).map(one => (made.name(one.link), one.loses, one.stop)) shouldBe
      Vector(("Topic > Gate", 30, Left(NoLine.LosesMore)))
  }

  /** Gate has thirty wrong articles and ten that are in Side too, where `own` are besides. */
  private def sharing(own: Filled): MadeTopic =
    MadeTopic(
      Vector(Filled("Topic", 40, 0, 0), Filled("Gate", 0, 0, 30), own),
      Vector("Topic" -> "Gate", "Topic" -> own.title),
      Vector.fill(10)(Vector("Gate", own.title))
    )

  it should "be counted alone too, and offer no line that does harm alone" in {
    def second(own: Filled) =
      val made = sharing(own)
      val both = found(made)
      both.map(one => made.name(one.link)) shouldBe Vector("Topic > Gate", "Topic > Side")
      both.head.alone shouldBe both.head.takes
      (both.last.takes, both.last.alone, both.last.stop.left.toOption)
    // The ten come by Gate as well until it is stopped.
    second(Filled("Side", 3, 0, 0)) shouldBe
      ((Judged(13, 3, 0, 10), Judged(3, 3, 0, 0), Some(NoLine.LosesMore)))
    second(Filled("Side", 0, 2, 0)) shouldBe
      ((Judged(12, 0, 2, 10), Judged(2, 0, 2, 0), Some(NoLine.NeedsStops)))
    second(Filled("Side", 3, 0, 5)) shouldBe
      ((Judged(18, 3, 0, 15), Judged(8, 3, 0, 5), None))
  }

  it should "come with the line that follows its link already" in {
    val marks = MadeTopic.marks(Direction.Follow, Vector("Optics" -> "Sight"))
    val of = Wrongs.of(physics.decider(marks), physics.judges, 0, Many).findings
    of.map(one => (physics.name(one.link), one.standing)) shouldBe Vector(
      "Optics > Sight" -> marks.collectFirst { case mark: Mark.Link => Standing(mark, None) },
      "Optics > Teams" -> None
    )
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

  they should "tell a place that loses its mark once a link is stopped" in {
    // Goal's short way falls at Gate. With Gate stopped it comes by three categories without an
    // article, on which nothing falls: the topic's own few articles are mostly wrong.
    val made = MadeTopic(
      Vector(
        Filled("Topic", 1, 0, 8),
        Filled("Good", 40, 0, 0),
        Filled("Gate", 0, 0, 90),
        Filled("A", 0, 0, 0),
        Filled("B", 0, 0, 0),
        Filled("C", 0, 0, 0),
        Filled("Goal", 1, 0, 9)
      ),
      Vector(
        "Topic" -> "Good",
        "Good" -> "Gate",
        "Gate" -> "Goal",
        "Topic" -> "A",
        "A" -> "B",
        "B" -> "C",
        "C" -> "Goal"
      ),
      Vector.empty
    )
    def told(count: Int) = Wrongs.of(made.decider(), made.judges, 0, count)
    told(0).unmarked.map(made.titles) shouldBe Vector(Vector("Topic"))
    told(Many).findings.map(one => made.name(one.link)) shouldBe Vector("Good > Gate")
    told(Many).unmarked.map(made.titles) shouldBe
      Vector(Vector("Topic", "A", "B", "C", "Goal"), Vector("Topic"))
    told(Many).unmarkedHold shouldBe 17
  }

  they should "leave what is told of a rulebook that has them stopped, on graphs made at random" in {
    val random = MadeAtRandom(20270101)
    val told = (0 until 500).map { _ =>
      val titles = Vector.tabulate(5 + random.below(5))(at => s"C${at.toString}")
      def any(): String = titles(random.below(titles.size))
      def few(): Int = random.below(2) * random.below(20)
      val made = MadeTopic(
        titles.map(Filled(_, few(), few(), few())),
        Vector.fill(3 * titles.size)(any() -> any()).distinct,
        Vector.fill(5)(Vector(any(), any()).distinct)
      )
      val all = Wrongs.of(made.decider(), made.judges, 0, Many)
      val links = all.findings.map { one =>
        made.name(one.link).split(" > ") match
          case Array(parent, child) => parent -> child
          case other                => fail(other.mkString)
      }
      val after = Wrongs.of(made.decider(links*), made.judges, 0, Many)
      withClue(s"${made.toString}: ") {
        after.findings shouldBe empty
        all.findings.zipWithIndex.foreach { (one, at) =>
          one.takes shouldBe made.leaves(one.link, all.findings.take(at).map(_.link))
          one.alone shouldBe made.leaves(one.link, Vector.empty)
          val harms = Vector(one.takes, one.alone).exists(of => of.belong > of.wrong)
          one.stop.isRight shouldBe (!harms && one.alone.wrong > 0)
        }
        after.whole shouldBe all.left
        // So a place without a mark that is told is still reached.
        after.unmarked shouldBe all.unmarked
        after.unmarkedHold shouldBe all.unmarkedHold
      }
      val turned = all.findings.exists(one => one.alone != one.takes)
      (all.findings.size, all.unmarked.size, turned)
    }
    told.count((found, unmarked, _) => found > 0 && unmarked > 0) should be > 10
    told.count((_, _, turned) => turned) should be > 10
  }

  they should "say how many wrong articles are in no place that is mostly wrong" in {
    val made = MadeTopic(
      Vector(
        Filled("Topic", 40, 0, 2),
        Filled("Few", 0, 0, 2),
        Filled("Mixed", 20, 0, 9),
        Filled("Bad", 0, 0, 30)
      ),
      Vector("Topic" -> "Few", "Topic" -> "Mixed", "Topic" -> "Bad"),
      // One in a mostly wrong place, and one in a mixed one.
      Vector(Vector("Few", "Bad"), Vector("Few", "Mixed"))
    )
    val told = Wrongs.of(made.decider(), made.judges, 0, Many)
    told.findings.map(one => (made.name(one.link), one.brings)) shouldBe
      Vector("Topic > Bad" -> 30)
    (told.whole, told.left, told.marked) shouldBe ((45, 15, 1))
    told.unplaced shouldBe Unplaced(12, 3)
    // What a limit leaves out is in such a place.
    Wrongs.of(made.decider(), made.judges, 0, 0).unplaced shouldBe Unplaced(12, 2)
  }

  they should "tell the marked links that bring nothing alone, with the steps below them" in {
    // Rulers come by Power and by State, so neither brings them alone; Kings only by Rulers.
    val made = MadeTopic(
      Vector(
        Filled("Topic", 40, 0, 0),
        Filled("Power", 1, 0, 9),
        Filled("State", 40, 0, 0),
        Filled("Rulers", 0, 0, 30),
        Filled("Kings", 0, 0, 50)
      ),
      Vector(
        "Topic" -> "Power",
        "Topic" -> "State",
        "State" -> "Power",
        "Power" -> "Rulers",
        "Rulers" -> "Kings"
      ),
      Vector.empty
    )
    val told = Wrongs.of(made.decider(), made.judges, 0, Many)
    told.findings shouldBe empty
    told.whole shouldBe 89
    told.left shouldBe 89
    told.silentHold shouldBe 89
    told.silent.map(one => (made.name(one.link), one.places, one.holds)) shouldBe
      Vector(("Topic > Power", 3, 89))
    val first = told.silent.head
    made.titles(first.way) shouldBe Vector("Topic", "Power", "Rulers", "Kings")
    first.marked shouldBe 1
    first.lower.map(step => (made.name(step.link), step.brings, step.loses)) shouldBe
      Vector(("Power > Rulers", 80, 0), ("Rulers > Kings", 50, 0))
  }

  they should "say how many further links the limit leaves out" in {
    val told = Wrongs.of(physics.decider(), physics.judges, 0, 1)
    (told.whole, told.left, told.further) shouldBe ((85, 35, 1))
    val all = Wrongs.of(physics.decider(), physics.judges, 0, Many)
    (all.left, all.further, all.silent) shouldBe ((0, 0, Vector.empty))
  }

  they should "be none without a judge" in {
    Wrongs.of(physics.decider(), Judges.of(None, None), 0, Many) shouldBe Wrongs.Nothing
  }

  "A link's relation" should "be what Wikidata says of its two main topics" in {
    val wiki = SmallWiki(
      Vector(
        SmallCategory(CategoryName("Physics"), Some(11), 0),
        SmallCategory(CategoryName("Optics"), Some(12), 0),
        SmallCategory(CategoryName("Lamps"), Some(13), 0),
        SmallCategory(CategoryName("Other"), None, 0)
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

  it should "tell of a property that was fetched, but not of the topics" in {
    // Both topics have a page, of which the statements of the pages do tell.
    val wiki = SmallWiki(
      Vector("Physics", "Optics", "Lamps").zip(11 to 13).map { (title, item) =>
        SmallCategory(CategoryName(title), Some(item), 0)
      },
      Vector(SmallLink(0, 1), SmallLink(1, 2)),
      Vector.empty
    )
    val graph = wiki.facts.graph
    def missing(link: Int, scopes: (String => Scope)*): Vector[Property] =
      val others = Relation.Read.filter(_ != Property.PartOf).map(Wanted(_, Scope.Whole))
      val sets = scopes.map(of => Wanted(Property.PartOf, of(graph.wiki)))
      val statements = Statements.builder(graph.wiki, graph.date, others ++ sets)
      (1 to 3).foreach(at => statements.add(Property.MainTopic, ItemId(10 + at), ItemId(at)))
      statements.add(Property.PartOf, ItemId(2), ItemId(1))
      Relation.of(graph, statements.result(), LinkId(link)).notFetched
    missing(1, Scope.PagesOf(_)) shouldBe Vector(Property.PartOf)
    missing(1, Scope.PagesOf(_), Scope.TopicsOf(_)) shouldBe empty
    missing(1, _ => Scope.Whole) shouldBe empty
    // What is found all the same is not missing.
    missing(0, Scope.PagesOf(_)) shouldBe empty
  }
