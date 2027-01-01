package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Mark, TopicFile}
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.{MadeAtRandom, MadeBook, MadeLines, MadeTopic}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleNode, CategoryNode, LinkId}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class BehindSpec extends AnyFlatSpec with Matchers:

  private val links = Vector(
    "Biology" -> "Zoology",
    "Biology" -> "Organisms",
    "Biology" -> "History",
    "History" -> "Described",
    "Organisms" -> "Birds",
    "Described" -> "Birds",
    "Organisms" -> "Fish",
    "Zoology" -> "Fish"
  )

  // Article 0 is a bird, 1 a fish, 2 and 3 are in the two categories themselves, 4 in the topic.
  private val made = MadeGraph(
    Vector("Biology", "Zoology", "Organisms", "History", "Described", "Birds", "Fish"),
    links,
    Vector("Birds", "Fish", "Organisms", "Described", "Biology").map(Vector(_))
  )

  private val asked = Vector("Biology" -> "Organisms", "History" -> "Described")

  private def discuss(links: Vector[(String, String)]): Vector[Mark] =
    links.map { (parent, child) =>
      Mark.Discuss(CategoryName(parent), CategoryName(child), "a question")
    }

  private def follow(links: Vector[(String, String)]): Vector[Mark] =
    MadeTopic.marks(Direction.Follow, links)

  private def behind(decider: Decider, topic: CategoryNode): Behind =
    SubjectList.of(decider, Walks(decider.facts.graph), topic).behind

  private def behind(topic: String, marks: Vector[Mark]): Behind =
    behind(MadeBook.of(Vector(topic), marks).decider(made), made.node(topic))

  private def numbers(set: ArticleSet): Vector[Int] =
    (0 until set.articles).toVector.filter(at => set.contains(ArticleNode(at)))

  private def told(of: Behind): Vector[(String, Vector[Int], Vector[Int])] =
    of.links.map { link =>
      (MadeTopic.name(made, link.link), numbers(link.certain), numbers(link.undecided))
    }

  "What is behind links to discuss" should "count an article behind two of them once" in {
    val found = behind("Biology", discuss(asked) ++ follow(links.diff(asked)))
    numbers(found.certain) shouldBe Vector(0, 2, 3)
    numbers(found.undecided) shouldBe empty
    numbers(found.all) shouldBe Vector(0, 2, 3)
    told(found) shouldBe Vector(
      ("Biology > Organisms", Vector(0, 2), Vector.empty),
      ("History > Described", Vector(0, 3), Vector.empty)
    )
  }

  it should "not hold an article that is certain another way" in {
    val marks = discuss(asked) ++ follow(links.diff(asked))
    numbers(behind("Biology", marks).all) should not contain 1
  }

  it should "tell of an article that is undecided another way that it would be certain" in {
    // The fish are certain over Organisms, and undecided over Zoology.
    val marks = discuss(asked) ++ follow(links.diff(asked :+ ("Zoology" -> "Fish")))
    val found = behind("Biology", marks)
    numbers(found.certain) shouldBe Vector(0, 1, 2, 3)
    numbers(found.undecidedNow) shouldBe Vector(1)
    told(found).head shouldBe (("Biology > Organisms", Vector(0, 1, 2), Vector.empty))
  }

  it should "give a link what comes over it, not what another one makes certain" in {
    // The birds are certain over Organisms, and would be undecided over Described.
    val marks = discuss(asked) ++ follow(links.diff(asked :+ ("Described" -> "Birds")))
    val found = behind("Biology", marks)
    (numbers(found.certain), numbers(found.undecided)) shouldBe ((Vector(0, 2, 3), Vector.empty))
    told(found) shouldBe Vector(
      ("Biology > Organisms", Vector(0, 2), Vector.empty),
      ("History > Described", Vector(3), Vector.empty)
    )
  }

  it should "be undecided where an undecided link is on every way" in {
    val found = behind("Biology", discuss(asked) ++ follow(Vector("Biology" -> "History")))
    numbers(found.certain) shouldBe Vector(2, 3)
    numbers(found.undecided) shouldBe Vector(0)
    told(found).head shouldBe (("Biology > Organisms", Vector(2), Vector(0)))
  }

  it should "be nothing for a topic that starts below the link" in {
    val marks = discuss(asked) ++ follow(links.diff(asked))
    val found = behind("Organisms", marks)
    (found.all.size, found.links) shouldBe ((0, Vector.empty))
  }

  it should "count what lies behind one link behind another for both" in {
    val nested = Vector("Biology" -> "Organisms", "Organisms" -> "Birds")
    val stop = MadeTopic.marks(Direction.Stop, Vector("Biology" -> "History"))
    val found =
      behind("Biology", discuss(nested) ++ stop ++ follow(Vector("Biology" -> "Zoology")))
    told(found).map((name, certain, _) => name -> certain) shouldBe Vector(
      "Biology > Organisms" -> Vector(0, 2),
      "Organisms > Birds" -> Vector(0)
    )
    found.all.size shouldBe 2
  }

  it should "not hold what a topic's own link lets in" in {
    val own = TopicFile(
      CategoryName("Biology"),
      Vector.empty,
      Vector.empty,
      Vector.empty,
      follow(Vector("Biology" -> "Organisms")),
      None,
      None
    )
    val book = MadeBook.of(Vector("Biology"), discuss(asked) ++ follow(links.diff(asked)))
    val found = behind(book.copy(topics = Vector(own)).decider(made), made.node("Biology"))
    told(found) shouldBe Vector(("History > Described", Vector(3), Vector.empty))
  }

  it should "not hold an article that a line of the topic's file speaks of" in {
    val made = MadeLines.graph(
      Vector("Biology", "Organisms"),
      Vector("Biology" -> "Organisms"),
      Vector(MadeLines.inside("Organisms"), MadeLines.outside("Organisms")) ++
        MadeLines.plain(1, "Organisms")
    )
    val decider = MadeBook
      .of(Vector("Biology"), discuss(Vector("Biology" -> "Organisms")))
      .copy(topics = Vector(MadeLines.file("Biology")))
      .decider(MadeLines.facts(made))
    numbers(behind(decider, made.node("Biology")).all) shouldBe Vector(2)
  }

  /** The categories that steps from link to link reach. */
  private def below(made: MadeGraph, from: CategoryNode, open: Set[LinkId]): Set[CategoryNode] =
    val graph = made.graph
    @annotation.tailrec
    def grown(nodes: Set[CategoryNode]): Set[CategoryNode] =
      val next =
        nodes ++ open.filter(link => nodes(graph.parent(link))).map(graph.child(_))
      if next == nodes then nodes else grown(next)
    grown(Set(from))

  /** The articles of these categories. */
  private def reached(made: MadeGraph, from: CategoryNode, open: Set[LinkId]): Set[Int] =
    below(made, from, open).flatMap { node =>
      made.articles.zipWithIndex.collect {
        case (in, at) if in.contains(made.categories(node.value)) => at
      }
    }

  it should "be what plain walks tell, on graphs made at random" in {
    val counts = (1 to 200).map { seed =>
      val random = MadeAtRandom(seed)
      val made = random.graph()
      val marks = random.marks(made).map {
        case Mark.Link(_, parent, child, why) if random.below(2) == 0 =>
          Mark.Discuss(parent, child, why)
        case mark => mark
      }
      val topic = made.categories.head
      val decider = MadeBook.of(Vector(topic), marks).decider(made)
      val node = made.node(topic)
      val decisions = decider.topic(node)
      val asked = decisions.discussed.keySet
      val followed = decisions.followed.toVector.toSet
      val open = (0 until made.graph.links).map(LinkId(_)).toSet -- decisions.stopped.toVector
      val now = reached(made, node, open)
      val sure = reached(made, node, followed ++ asked)
      val certain = sure -- reached(made, node, followed)
      val undecided = reached(made, node, open ++ asked) -- now -- certain
      val all = certain ++ undecided
      val found = behind(decider, node)
      withClue(s"seed ${seed.toString}: ") {
        numbers(found.certain).toSet shouldBe certain
        numbers(found.undecided).toSet shouldBe undecided
        numbers(found.undecidedNow).toSet shouldBe (certain & now)
        found.links.foreach { of =>
          val child = made.graph.child(of.link)
          numbers(of.undecided).toSet shouldBe (reached(made, child, open ++ asked) & undecided)
          val surely = below(made, node, followed ++ asked).contains(made.graph.parent(of.link))
          numbers(of.certain).toSet shouldBe
            (if surely then reached(made, child, followed ++ asked) & certain else Set.empty)
        }
        found.links.flatMap(of => numbers(of.certain) ++ numbers(of.undecided)).toSet shouldBe all
      }
      all.size
    }
    counts.count(_ > 0) should be > 20
  }
