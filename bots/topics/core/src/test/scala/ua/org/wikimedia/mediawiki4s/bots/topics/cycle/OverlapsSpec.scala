package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Mark, Percent, TopicFile}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.LinkSet
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{ArticleSet, MadeGraph, Walks}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class OverlapsSpec extends AnyFlatSpec with Matchers:

  private val Many = 20

  // Chemistry gets the gases of Physics by Matter, and three articles are in both by themselves.
  private val made = MadeGraph(
    Vector("Physics", "Chemistry", "Matter", "Gases", "Acids", "Poems"),
    Vector(
      "Physics" -> "Gases",
      "Chemistry" -> "Acids",
      "Acids" -> "Matter",
      "Matter" -> "Gases",
      "Gases" -> "Matter"
    ),
    MadeGraph.in(20, "Physics") ++ MadeGraph.in(10, "Gases") ++ MadeGraph.in(30, "Chemistry") ++
      MadeGraph.in(30, "Acids") ++
      MadeGraph.in(3, "Physics", "Chemistry") ++ MadeGraph.in(5, "Poems")
  )
  private val subjects = Vector("Physics", "Chemistry", "Poems")

  private def found(of: MadeGraph, marks: Mark*): Overlaps =
    Overlaps.of(MadeBook.of(subjects, marks.toVector).decider(of), Many, Many)

  private def follow(links: (String, String)*): Vector[Mark] =
    MadeTopic.marks(Direction.Follow, links.toVector)

  private def percent(text: String): Percent = Percent.parse(text).get

  private def links(of: MadeGraph, shared: Shared): Vector[(String, Int, Int)] =
    shared.links.map(one => (MadeTopic.name(of, one.link), one.shared, one.others))

  "An overlap" should "name the one link that brings the shared branch" in {
    val finding = found(made).findings.head
    (finding.a, finding.b) shouldBe ((made.node("Physics"), made.node("Chemistry")))
    val shared = finding.possible.get
    shared.overlap.shared shouldBe 13
    // Chemistry > Acids brings the gases too, but with it thirty acids would go.
    links(made, shared) shouldBe Vector(("Physics > Gases", 10, 0))
    // The three stay whatever is stopped.
    (shared.further, shared.together, shared.staying) shouldBe ((0, 0, 3))
    shared.links.head.from.map(part => (part.topic, part.shared, part.others)) shouldBe
      Vector((made.node("Physics"), 10, 0))
    finding.certain.map(_.overlap.shared) shouldBe Some(3)
  }

  it should "come with the way, and the lines that stop the link or allow the share" in {
    val shared = found(made).findings.head.possible.get
    shared.links.head.way.map(MadeTopic.name(made, _)) shouldBe Vector("Physics > Gases")
    shared.links.head.stop.map(_.line) shouldBe Right(
      "link\tstop\tCategory:Physics\tCategory:Gases\tbrings what Physics and Chemistry share"
    )
    // Thirteen of the 33 of Physics.
    shared.declare.line shouldBe
      "share\tCategory:Physics\tCategory:Chemistry\t40%\t13 articles belong to both"
  }

  it should "be none for a nested pair or one below its ceiling" in {
    val nested = Mark.Nested(CategoryName("Physics"), CategoryName("Chemistry"), "made up")
    found(made, nested) shouldBe Overlaps(Vector.empty, 0, Vector.empty)
    val declared = found(made).findings.head.possible.get.declare
    found(made, declared) shouldBe Overlaps(Vector.empty, 0, Vector.empty)
    val less =
      Mark.Share(CategoryName("Physics"), CategoryName("Chemistry"), percent("39%"), "made up")
    // The three certain ones, of 23, are below it.
    found(made, less).findings.map(of => (of.certain, of.possible.map(_.overlap.shared))) shouldBe
      Vector((None, Some(13)))
  }

  it should "tell what is certain apart" in {
    val marks = follow("Physics" -> "Gases", "Acids" -> "Matter", "Matter" -> "Gases")
    val finding = found(made, marks*).findings.head
    finding.certain.map(_.overlap.shared) shouldBe Some(3)
    finding.possible.map(_.overlap.shared) shouldBe Some(13)
    val whole = found(made, (marks ++ follow("Chemistry" -> "Acids"))*).findings.head
    whole.certain.map(links(made, _)) shouldBe Some(Vector(("Physics > Gases", 10, 0)))
  }

  it should "count once what a link takes from both subjects" in {
    val both = MadeGraph(
      Vector("Physics", "Chemistry", "Poems", "Matter", "Gases"),
      Vector("Physics" -> "Matter", "Chemistry" -> "Matter", "Matter" -> "Gases"),
      MadeGraph.in(4, "Gases") ++ MadeGraph.in(9, "Matter")
    )
    // Each of the two into Matter brings all; the one below it, which both have, four.
    val shared = found(both).findings.head.possible.get
    links(both, shared) shouldBe Vector(("Physics > Matter", 13, 0))
    val stopped = found(both, follow("Physics" -> "Matter")*).findings.head
    stopped.possible.map(_.overlap.shared) shouldBe Some(13)
  }

  it should "say that both subjects lose what comes to them by one link" in {
    val both = MadeGraph(
      Vector("Physics", "Chemistry", "Poems", "Matter", "Gases"),
      Vector("Physics" -> "Chemistry", "Chemistry" -> "Physics", "Physics" -> "Gases"),
      MadeGraph.in(4, "Gases")
    )
    val link = found(both).findings.head.possible.get.links.head
    (MadeTopic.name(both, link.link), link.shared) shouldBe (("Physics > Gases", 4))
    link.from.map(part => (part.topic, part.shared, part.others)) shouldBe
      Vector((both.node("Physics"), 4, 0), (both.node("Chemistry"), 4, 0))
  }

  it should "tell for each subject what it loses, also of what is not shared" in {
    // Both come to Hall by one link, for Chemistry leads to Physics. Each stops one category for
    // itself: the lamps are in Physics alone, and the tales in Chemistry.
    val both = MadeGraph(
      Vector("Physics", "Chemistry", "Poems", "Hall", "Lamps", "Tales"),
      Vector(
        "Chemistry" -> "Physics",
        "Physics" -> "Hall",
        "Hall" -> "Lamps",
        "Physics" -> "Tales"
      ),
      MadeGraph.in(9, "Hall") ++ MadeGraph.in(4, "Lamps") ++ MadeGraph.in(6, "Tales")
    )
    def own(subject: String, stopped: (String, String)): TopicFile =
      val stop = MadeTopic.marks(Direction.Stop, Vector(stopped))
      TopicFile(CategoryName(subject), Vector.empty, Vector.empty, Vector.empty, stop, None, None)
    val files = Vector(own("Chemistry", "Hall" -> "Lamps"), own("Physics", "Physics" -> "Tales"))
    val book = MadeBook.of(subjects, Vector.empty).copy(topics = files)
    val link =
      Overlaps.of(book.decider(both), Many, Many).findings.head.possible.get.links.head
    (MadeTopic.name(both, link.link), link.shared, link.others) shouldBe (("Physics > Hall", 9, 4))
    link.from shouldBe
      Vector(Losing(both.node("Physics"), 9, 4), Losing(both.node("Chemistry"), 9, 0))
  }

  // Ten articles of Hall are in Side too, and Side has five of its own; all are of Chemistry.
  private val sides = MadeGraph(
    Vector("Physics", "Chemistry", "Poems", "Hall", "Side"),
    Vector("Physics" -> "Hall", "Physics" -> "Side"),
    MadeGraph.in(20, "Hall", "Chemistry") ++ MadeGraph.in(10, "Hall", "Side", "Chemistry") ++
      MadeGraph.in(5, "Side", "Chemistry") ++ MadeGraph.in(2, "Side")
  )

  it should "count each link alone too" in {
    val both = found(sides).findings.head.possible.get.links
    both.map(of => MadeTopic.name(sides, of.link)) shouldBe
      Vector("Physics > Hall", "Physics > Side")
    val physics = sides.node("Physics")
    both.map(of => Loss(of.shared, of.from)) shouldBe Vector(
      Loss(20, Vector(Losing(physics, 20, 0))),
      Loss(15, Vector(Losing(physics, 15, 2)))
    )
    both.map(_.alone) shouldBe Vector(
      Loss(20, Vector(Losing(physics, 20, 0))),
      Loss(5, Vector(Losing(physics, 5, 2)))
    )
  }

  it should "offer no line that alone ends no sharing" in {
    val made = sides.copy(articles =
      MadeGraph.in(20, "Hall", "Chemistry") ++ MadeGraph.in(10, "Hall", "Side", "Chemistry")
    )
    val both = found(made).findings.head.possible.get.links
    both.map(of => (of.shared, of.alone.shared, of.stop.left.toOption)) shouldBe
      Vector((20, 20, None), (10, 0, Some(NoLine.NeedsStops)))
  }

  it should "name the lines that decide its link for the two already" in {
    val follow = this.follow("Physics" -> "Hall")
    val own = TopicFile(
      CategoryName("Physics"),
      Vector.empty,
      Vector.empty,
      Vector.empty,
      this.follow("Physics" -> "Side"),
      None,
      None
    )
    val book = MadeBook.of(subjects, follow).copy(topics = Vector(own))
    val links = Overlaps.of(book.decider(sides), Many, Many).findings.head.possible.get.links
    links.map(_.standing.map(line => (line.mark.name, line.topic))) shouldBe Vector(
      Vector(("link follow Physics > Hall", None)),
      Vector(("link follow Physics > Side", Some(sides.node("Physics"))))
    )
  }

  it should "tell apart what goes only when several links are stopped" in {
    // Each subject comes to Gases by two ways, and by one to Metals.
    val ways = MadeGraph(
      Vector("Physics", "Chemistry", "Poems", "Old", "New", "Gases", "Metals"),
      Vector("Physics", "Chemistry").flatMap(s => Vector("Old", "New", "Metals").map(s -> _)) ++
        Vector("Old" -> "Gases", "New" -> "Gases"),
      MadeGraph.in(4, "Gases") ++ MadeGraph.in(2, "Metals") ++
        MadeGraph.in(1, "Physics", "Chemistry")
    )
    val shared = found(ways).findings.head.possible.get
    links(ways, shared) shouldBe Vector(("Physics > Metals", 2, 0))
    (shared.further, shared.together, shared.staying) shouldBe ((0, 4, 1))
    val none = Overlaps.of(MadeBook.of(subjects, Vector.empty).decider(ways), 1, 0)
    val unnamed = none.findings.head.possible.get
    (unnamed.further, unnamed.together, unnamed.staying) shouldBe ((2, 4, 1))
  }

  it should "leave to a line of a subject's file what it speaks of" in {
    val lined = MadeLines.graph(
      Vector("Physics", "Chemistry", "Gases"),
      Vector("Physics" -> "Gases", "Chemistry" -> "Gases"),
      MadeLines.plain(10, "Gases") ++ Vector(
        MadeLines.inside("Gases"),
        MadeLines.outside("Gases"),
        MadeLines.inside("Chemistry")
      )
    )
    val book = MadeBook
      .of(Vector("Physics", "Chemistry"), Vector.empty)
      .copy(topics = Vector(MadeLines.file("Physics")))
    val shared =
      Overlaps.of(book.decider(MadeLines.facts(lined)), Many, Many).findings.head.possible.get
    shared.overlap.shared shouldBe 12
    // Physics keeps the one inside whatever is stopped; the one outside is Chemistry's alone.
    shared.links.map(of => (lined.graph.parent(of.link), of.shared, of.others)) shouldBe
      Vector((CategoryNode(1), 11, 1))
    (shared.further, shared.together, shared.staying) shouldBe ((0, 0, 1))
  }

  "Overlaps" should "not compare a local subject" in {
    val book = MadeBook.of(subjects, Vector.empty).copy(local = Set("Chemistry"))
    Overlaps.of(book.decider(made), Many, Many) shouldBe Overlaps(
      Vector.empty,
      0,
      Vector(made.node("Chemistry"))
    )
  }

  they should "be as many as asked for, the others counted" in {
    val decider = MadeBook.of(subjects, Vector.empty).decider(made)
    Overlaps.of(decider, 0, Many) shouldBe Overlaps(Vector.empty, 1, Vector.empty)
    val none = Overlaps.of(decider, 1, 0).findings.head.possible.get
    none.links shouldBe empty
    (none.further, none.together, none.staying) shouldBe ((10, 0, 3))
  }

  they should "be what walks tell apart, on graphs made at random" in {
    val random = MadeAtRandom(20261227)
    (0 until 100).foreach { _ =>
      val one = random.graph()
      val graph = one.graph
      // A lock on one of the two holds for the other only.
      val marks = random.marks(one) ++ random.locks(one)
      val decider = MadeBook.of(one.categories.take(2), marks).decider(one)
      val walks = Walks(graph)
      val a = one.nodes(one.categories(0)).head
      val b = one.nodes(one.categories(1)).head
      val every = (0 until graph.links).toVector.map(LinkId(_))

      /** What both hold, and what one alone holds. */
      def held(over: (LinkSet, LinkSet)): (ArticleSet, ArticleSet) =
        val (overA, overB) = over
        val ofA = walks.articles(a, overA)
        val ofB = walks.articles(b, overB)
        (ofA & ofB, (ofA | ofB) - (ofA & ofB))
      def without(over: (LinkSet, LinkSet), link: LinkId): (LinkSet, LinkSet) =
        val closed = LinkSet.of(graph.links, Vector(link))
        val (overA, overB) = over
        (overA - closed, overB - closed)
      def moved(over: (LinkSet, LinkSet), link: LinkId): Int =
        val (before, _) = held(over)
        val (after, _) = held(without(over, link))
        before.size - after.size

      def check(shared: Shared, over: (LinkSet, LinkSet)): Unit =
        val (start, _) = held(over)
        shared.overlap.shared shouldBe start.size
        val (left, last) = shared.links.foldLeft((start.size, over)) { case ((count, at), of) =>
          val best = every.map(moved(at, _)).max
          of.shared shouldBe best
          of.shared shouldBe moved(at, of.link)
          val (both, single) = held(at)
          val (bothAfter, singleAfter) = held(without(at, of.link))
          // What was shared and is one's alone now is no other article that left.
          of.others shouldBe (single - singleAfter).size
          val (overA, overB) = at
          val (lessA, lessB) = without(at, of.link)
          def losing(topic: CategoryNode, over: LinkSet, less: LinkSet): Losing =
            val lost = walks.articles(topic, over) - walks.articles(topic, less)
            Losing(topic, (both & lost).size, (lost - both).size)
          of.from.toSet shouldBe
            Set(losing(a, overA, lessA), losing(b, overB, lessB)).filter(_.articles > 0)
          (both - bothAfter).size shouldBe of.shared
          // The same when no other link is stopped.
          val (firstA, firstB) = over
          val (onlyA, onlyB) = without(over, of.link)
          val (shared, _) = held(over)
          val (kept, _) = held((onlyA, onlyB))
          def losingAlone(topic: CategoryNode, over: LinkSet, less: LinkSet): Losing =
            val lost = walks.articles(topic, over) - walks.articles(topic, less)
            Losing(topic, (shared & lost).size, (lost - shared).size)
          of.alone.shared shouldBe (shared - kept).size
          of.alone.from.toSet shouldBe
            Set(losingAlone(a, firstA, onlyA), losingAlone(b, firstB, onlyB))
              .filter(_.articles > 0)
          (count - of.shared, without(at, of.link))
        }
        shared.further shouldBe 0
        val own = one.articles.count { in =>
          in.contains(one.categories(0)) && in.contains(one.categories(1))
        }
        shared.staying shouldBe own
        shared.together shouldBe left - own
        every.map(moved(last, _)).maxOption.getOrElse(0) shouldBe 0

      withClue(s"${one.links.toString}: ") {
        Overlaps.of(decider, Many, Many).findings.foreach { finding =>
          val ofA = decider.topic(a)
          val ofB = decider.topic(b)
          finding.certain.foreach(check(_, (ofA.followed, ofB.followed)))
          finding.possible.foreach(check(_, (one.all - ofA.stopped, one.all - ofB.stopped)))
        }
        // Without a link named, what one link alone takes away is told, each article once.
        Overlaps.of(decider, Many, 0).findings.flatMap(_.possible).foreach { shared =>
          val over = (one.all - decider.topic(a).stopped, one.all - decider.topic(b).stopped)
          val (start, _) = held(over)
          val going = every.map { link =>
            val (left, _) = held(without(over, link))
            start - left
          }
          shared.further shouldBe going.reduceOption(_ | _).fold(0)(_.size)
          shared.further + shared.together + shared.staying shouldBe start.size
        }
      }
    }
  }

  they should "not depend on the order of the input" in {
    val turned = MadeGraph(made.categories.reverse, made.links.reverse, made.articles)
    def told(of: MadeGraph) =
      val shared = found(of).findings.head.possible.get
      (shared.overlap.shared, links(of, shared).map((_, both, others) => (both, others)))
    told(turned) shouldBe told(made)
  }
