package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.annotation.tailrec
import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.TopicFile
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{By, Decider, State}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{ArticleCategories, LinkSet}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{ArticleSet, MadeGraph, Walks}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class BlameSpec extends AnyFlatSpec with Matchers:

  private type Links = Vector[(String, String)]

  // Physics and Medicine; Art leads on to Painters and back, and Teams to Painters too.
  private val made = MadeGraph(
    Vector("Physics", "Medicine", "Sight", "Art", "Painters", "Teams", "Rare"),
    Vector(
      "Physics" -> "Sight",
      "Medicine" -> "Sight",
      "Sight" -> "Art",
      "Art" -> "Painters",
      "Painters" -> "Art",
      "Physics" -> "Teams",
      "Teams" -> "Painters",
      "Physics" -> "Rare"
    ),
    MadeGraph.in(10, "Physics") ++ MadeGraph.in(5, "Medicine") ++ MadeGraph.in(20, "Sight") ++
      MadeGraph.in(300, "Art") ++ MadeGraph.in(50, "Painters") ++ MadeGraph.in(90, "Teams") ++
      MadeGraph.in(1, "Rare")
  )

  private def blame(before: Links, after: Links): Blame =
    val subjects = Vector("Physics", "Medicine")
    MadeBlame.of(
      MadeTopic.decider(made, subjects, before, Vector.empty),
      MadeTopic.decider(made, subjects, after, Vector.empty)
    )

  private def told(shift: Shift): Vector[(String, Int, Int)] =
    shift.causes.map(c => (MadeTopic.name(made, c.link), c.categories, c.articles))

  "The blame" should "name every link whose state differs, with what decides it" in {
    val changed = blame(Vector("Sight" -> "Art"), Vector("Physics" -> "Rare")).changed
    changed.map(c => (MadeTopic.name(made, c.link), c.topic)) shouldBe
      Vector("Physics > Rare" -> None, "Sight > Art" -> None)
    changed(1).before shouldBe
      Decided(State.Stopped, Some(By("link stop Sight > Art", false)))
    changed(1).after shouldBe Decided(State.Undecided, None)
  }

  it should "rank the links that open ways by what each brings, counted again after each" in {
    val stops = Vector("Sight" -> "Art", "Physics" -> "Teams", "Physics" -> "Rare")
    val opened = blame(stops, Vector.empty).possible.opened
    // Physics gains 300 and 50, 90 and 1, Medicine 300 and 50. Teams alone would bring 440.
    opened.whole shouldBe 350 + 91 + 350
    told(opened) shouldBe Vector(("Sight > Art", 4, 700), ("Physics > Teams", 1, 90))
    opened.causes.map(_.soFar) shouldBe Vector(700.0 / 791, 790.0 / 791)
    // One article is under 1% of it.
    opened.remainder shouldBe 1
    val physics = made.node("Physics")
    val medicine = made.node("Medicine")
    opened.causes.head.parts shouldBe Vector(Part(physics, 2, 350), Part(medicine, 2, 350))
    opened.causes.head.way.map(MadeTopic.name(made, _)) shouldBe
      Vector("Physics > Sight", "Sight > Art")
  }

  it should "tell what closes as well as what opens" in {
    val possible = blame(Vector("Physics" -> "Rare"), Vector("Physics" -> "Sight")).possible
    told(possible.closed) shouldBe Vector(("Physics > Sight", 1, 20))
    told(possible.opened) shouldBe Vector(("Physics > Rare", 1, 1))
    val both = blame(Vector.empty, Vector("Sight" -> "Art", "Physics" -> "Teams")).possible
    both.opened shouldBe Shift(0, Vector.empty, 0, 0)
    // Physics has Art by Teams too, so at first only Medicine loses it; then Teams is the only way.
    told(both.closed) shouldBe Vector(("Sight > Art", 2, 350), ("Physics > Teams", 3, 440))
    (both.closed.whole, both.closed.remainder) shouldBe ((440 + 350, 0))
  }

  it should "leave as a remainder what no link moves alone" in {
    // Art can be reached by Sight and by Teams: closing one of the two closes nothing there.
    val twoWays = MadeGraph(
      Vector("Topic", "Left", "Right", "Goal"),
      Vector("Topic" -> "Left", "Topic" -> "Right", "Left" -> "Goal", "Right" -> "Goal"),
      MadeGraph.in(40, "Goal")
    )
    val open = MadeTopic.decider(twoWays, Vector("Topic"), Vector.empty, Vector.empty)
    val shut = MadeTopic.decider(
      twoWays,
      Vector("Topic"),
      Vector("Left" -> "Goal", "Right" -> "Goal"),
      Vector.empty
    )
    MadeBlame.of(open, shut).possible.closed shouldBe Shift(40, Vector.empty, 40, 0)
    // Opening is enough by one of them.
    val opened = MadeBlame.of(shut, open).possible.opened
    (opened.whole, opened.causes.map(_.articles), opened.remainder) shouldBe
      ((40, Vector(40), 0))
    // Two links in a row, the first of which leads to nothing by itself.
    val row = MadeGraph(
      Vector("Topic", "Empty", "Goal"),
      Vector("Topic" -> "Empty", "Empty" -> "Goal"),
      MadeGraph.in(40, "Goal")
    )
    val rowShut = MadeTopic.decider(row, Vector("Topic"), row.links, Vector.empty)
    val rowOpen = MadeTopic.decider(row, Vector("Topic"), Vector.empty, Vector.empty)
    MadeBlame.of(rowShut, rowOpen).possible.opened shouldBe Shift(40, Vector.empty, 40, 0)
  }

  it should "leave a link open for a topic whose own file follows it" in {
    val kept = MadeGraph(
      Vector("Other", "Keep", "A", "B"),
      Vector("Other" -> "Keep", "Keep" -> "A", "Keep" -> "B", "A" -> "B"),
      MadeGraph.in(40, "A") ++ MadeGraph.in(30, "B")
    )
    val subjects = Vector("Other", "Keep")
    val own = TopicFile(
      CategoryName("Keep"),
      Vector.empty,
      Vector.empty,
      Vector.empty,
      MadeTopic.marks(Direction.Follow, Vector("Keep" -> "A")),
      None,
      None
    )
    val before = MadeTopic.decider(kept, subjects, Vector.empty, Vector.empty, Vector(own))
    val stops = Vector("Keep" -> "A", "Keep" -> "B")
    val after = MadeTopic.decider(kept, subjects, stops, Vector.empty, Vector(own))
    // Keep still has A, and B by it; only the other topic loses both.
    val closed = MadeBlame.of(before, after).possible.closed
    closed.whole shouldBe 70
    closed.causes.map(c => (MadeTopic.name(kept, c.link), c.categories, c.articles)) shouldBe
      Vector(("Keep > A", 1, 40), ("Keep > B", 1, 30))
    closed.causes.map(_.parts.map(_.topic)) shouldBe
      Vector.fill(2)(Vector(kept.node("Other")))
    closed.remainder shouldBe 0
  }

  it should "tell what is left of both when one link takes the place of another" in {
    val twoWays = MadeGraph(
      Vector("Topic", "Left", "Right", "Goal"),
      Vector("Topic" -> "Left", "Topic" -> "Right", "Left" -> "Goal", "Right" -> "Goal"),
      MadeGraph.in(40, "Goal") ++ MadeGraph.in(3, "Left") ++ MadeGraph.in(2, "Right")
    )
    def stopping(links: (String, String)*): Decider =
      MadeTopic.decider(twoWays, Vector("Topic"), links.toVector, Vector.empty)
    val swapped = MadeBlame.of(stopping("Left" -> "Goal"), stopping("Right" -> "Goal")).possible
    (swapped.opened.whole, swapped.closed.whole) shouldBe ((40, 40))
    (swapped.gained, swapped.lost) shouldBe ((0, 0))
    val other = MadeBlame.of(
      stopping("Left" -> "Goal", "Topic" -> "Left"),
      stopping("Right" -> "Goal", "Topic" -> "Right")
    )
    (other.possible.gained, other.possible.lost) shouldBe ((3, 2))
  }

  it should "not depend on the order of the input" in {
    val stops = Vector("Sight" -> "Art", "Physics" -> "Teams", "Physics" -> "Rare")
    def all(of: MadeGraph, stopped: Links) =
      val subjects = Vector("Physics", "Medicine")
      val open = MadeTopic.decider(of, subjects, Vector.empty, Vector.empty)
      val shut = MadeTopic.decider(of, subjects, stopped, Vector.empty)
      Vector(MadeBlame.of(open, shut), MadeBlame.of(shut, open)).map(_.possible).map { moved =>
        Vector(moved.opened, moved.closed).map { shift =>
          val causes = shift.causes.map { cause =>
            val parts = cause.parts.map(p => (of.graph.name(p.topic).value, p.articles)).toSet
            (MadeTopic.name(of, cause.link), parts, cause.soFar)
          }
          (shift.whole, causes, shift.remainder)
        }
      }
    val turned = MadeGraph(made.categories.reverse, made.links.reverse, made.articles.reverse)
    all(turned, stops.reverse) shouldBe all(made, stops)
  }

  it should "tell the certain lists apart from the possible ones" in {
    val subjects = Vector("Physics")
    val follow = Vector("Physics" -> "Sight")
    val found = MadeBlame.of(
      MadeTopic.decider(made, subjects, Vector.empty, Vector.empty),
      MadeTopic.decider(made, subjects, Vector.empty, follow)
    )
    told(found.certain.opened) shouldBe Vector(("Physics > Sight", 1, 20))
    found.possible.opened.whole shouldBe 0
    found.changed.map(_.after) shouldBe
      Vector(Decided(State.Followed, Some(By("link follow Physics > Sight", false))))
  }

  it should "name ten links at most" in {
    val titles = Vector.tabulate(12)(at => s"C${at.toString}")
    val star = MadeGraph(
      "Topic" +: titles,
      titles.map("Topic" -> _),
      titles.flatMap(title => MadeGraph.in(5, title))
    )
    val shut = MadeTopic.decider(star, Vector("Topic"), star.links, Vector.empty)
    val open = MadeTopic.decider(star, Vector("Topic"), Vector.empty, Vector.empty)
    val found = MadeBlame.of(shut, open).possible.opened
    (found.causes.size, found.remainder) shouldBe ((Blame.Most, 10))
  }

  it should "refuse rulebooks of two graphs" in {
    val other = MadeGraph(Vector("Topic"), Vector.empty, Vector.empty)
    an[IllegalArgumentException] should be thrownBy MadeBlame.of(
      MadeTopic.decider(made, Vector.empty, Vector.empty, Vector.empty),
      MadeTopic.decider(other, Vector.empty, Vector.empty, Vector.empty)
    )
  }

  "The opening of links" should "not take a loop as reached that the topic does not reach" in {
    // Far and Back lead to each other; opening Far > Back brings the topic nothing.
    val loop = MadeGraph(
      Vector("Topic", "Goal", "Far", "Back"),
      Vector("Topic" -> "Goal", "Far" -> "Back", "Back" -> "Far"),
      MadeGraph.in(3, "Goal", "Back") ++ MadeGraph.in(4, "Goal")
    )
    val shut = loop.allBut("Topic" -> "Goal", "Far" -> "Back")
    val opening = Openings(
      loop.graph,
      Vector(Turn.walked(loop.graph, loop.node("Topic"), shut, loop.all, None))
    )
    val farBack = loop.graph.linksFrom(loop.node("Far")).map(LinkId(_)).head
    val afterwards = opening.done(farBack).best
    afterwards.map(_.articles) shouldBe Some(7)
  }

  it should "tell how many articles it moves that no link decides" in {
    val line = MadeGraph(
      Vector("Topic", "Goal"),
      Vector("Topic" -> "Goal"),
      MadeGraph.in(10, "Goal")
    )
    val shut = line.allBut("Topic" -> "Goal")
    val spoken = Some(ArticleSet.where(10)(_.value < 4))
    val opening =
      Openings(
        line.graph,
        Vector(Turn.walked(line.graph, line.node("Topic"), shut, line.all, spoken))
      )
    (opening.whole, opening.leftOut) shouldBe ((6, 4))
    val closing =
      Closings(
        line.graph,
        ArticleCategories(line.graph),
        Vector(Turn.walked(line.graph, line.node("Topic"), line.all, shut, spoken))
      )
    (closing.whole, closing.leftOut) shouldBe ((6, 4))
  }

  it should "count what walks count, on graphs made at random" in {
    atRandom { (graph, turns, random) =>
      val start = Openings(graph, turns)
      start.whole shouldBe
        turns.map(turn => reach(graph, turn, turn.after) - reach(graph, turn, turn.common)).sum
      follows(graph, turns, random)(
        start,
        _.common,
        (over, turn, more) => over | (more & turn.opened)
      )
    }
  }

  "The closing of links" should "count what walks count, on graphs made at random" in {
    atRandom { (graph, turns, random) =>
      val start = Closings(graph, ArticleCategories(graph), turns)
      start.whole shouldBe
        turns.map(turn => reach(graph, turn, turn.before) - reach(graph, turn, turn.common)).sum
      follows(graph, turns, random)(
        start,
        _.before,
        (over, turn, more) => over - (more & turn.closed)
      )
    }
  }

  /** Runs `test` on graphs made at random, with two topics whose links change each in its own way.
    */
  private def atRandom(test: (CategoryGraph, Vector[Turn], Random) => Unit): Unit =
    val random = Random(20261224)
    (0 until 200).foreach { _ =>
      val count = 3 + random.nextInt(9)
      val titles = Vector.tabulate(count)(at => s"C${at.toString}")
      def any(): String = titles(random.nextInt(count))
      val links = Vector.fill(random.nextInt(3 * count))(any() -> any()).distinct
      val graph =
        MadeGraph(titles, links, Vector.fill(30)(Vector.fill(2)(any()).distinct)).graph
      val every = LinkSet.all(graph.links)
      def some(): LinkSet =
        val left = Vector.newBuilder[LinkId]
        every.foreach(link => if random.nextInt(3) > 0 then left += link)
        LinkSet.of(graph.links, left.result())
      val turns = Vector(0, 1).map(at => Turn.walked(graph, CategoryNode(at), some(), some(), None))
      test(graph, turns, random)
    }

  private def reach(graph: CategoryGraph, turn: Turn, over: LinkSet): Int =
    Walks(graph).articles(turn.topic, over).size

  /** Moves link after link, each time comparing the best with what walks say of every link. It
    * moves the best, or as often any other: for one topic of several the best of all may lead
    * nowhere yet.
    *
    * @param from
    *   the links open to a topic at first
    * @param moved
    *   those open to it, when some more are moved
    */
  private def follows(graph: CategoryGraph, turns: Vector[Turn], random: Random)(
      start: Movement,
      from: Turn => LinkSet,
      moved: (LinkSet, Turn, LinkSet) => LinkSet
  ): Unit =
    @tailrec def next(movement: Movement, open: Vector[LinkSet]): Unit =
      def after(link: LinkId): Vector[LinkSet] =
        val more = LinkSet.of(graph.links, Vector(link))
        turns.zip(open).map((turn, over) => moved(over, turn, more))
      val expected = (0 until graph.links).toVector
        .map { link =>
          val changes = turns.zip(open.zip(after(LinkId(link)))).map { case (turn, (over, now)) =>
            (reach(graph, turn, over) - reach(graph, turn, now)).abs
          }
          link -> changes.sum
        }
        .filter((_, articles) => articles > 0)
        .minByOption((link, articles) => (-articles, link))
      val best = movement.best
      best.map(one => one.link.value -> one.articles) shouldBe expected
      best match
        case None      => ()
        case Some(one) =>
          val link = if random.nextBoolean() then one.link else LinkId(random.nextInt(graph.links))
          next(movement.done(link), after(link))
    next(start, turns.map(from))
