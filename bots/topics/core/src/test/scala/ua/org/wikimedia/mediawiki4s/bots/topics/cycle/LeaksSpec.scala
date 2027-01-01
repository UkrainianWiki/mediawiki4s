package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{ForeignPair, Mark, TopicFile}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.MadeGraph
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class LeaksSpec extends AnyFlatSpec with Matchers:

  private val Many = 20

  // Three subjects come to Ranks by Notions, a vague category that a loop leads back to.
  private val titles =
    Vector("Physics", "Optics", "Biology", "Music", "Songs", "Notions", "Order", "Ranks")
  private val links = Vector(
    "Physics" -> "Optics",
    "Optics" -> "Notions",
    "Biology" -> "Notions",
    "Music" -> "Songs",
    "Songs" -> "Notions",
    "Notions" -> "Order",
    "Order" -> "Notions",
    "Order" -> "Ranks"
  )
  private val made = MadeGraph(titles, links, Vector.empty)
  private val subjects = Vector("Physics", "Biology", "Music")
  private val foreign =
    subjects.map(title => ForeignPair(CategoryName(title), CategoryName("Ranks")))

  private def found(of: MadeGraph, marks: Mark*): Leaks =
    Leaks.of(MadeBook.of(subjects, marks.toVector).copy(foreign = foreign).decider(of), Many)

  private def titlesOf(of: MadeGraph, leaks: Leaks): Vector[(String, Int, Int)] =
    leaks.findings.map(leak => (of.graph.name(leak.category).value, leak.ways, leak.subjects))

  private def names(of: MadeGraph, way: Vector[LinkId]): Vector[String] =
    way.map(MadeTopic.name(of, _))

  "The first leak" should "be the category that the ways of all subjects come together in" in {
    titlesOf(made, found(made)) shouldBe
      Vector(("Notions", 3, 3), ("Order", 3, 3), ("Optics", 1, 1), ("Songs", 1, 1))
    found(made).ways shouldBe 3
  }

  it should "come with the longest way as its example" in {
    names(made, found(made).findings.head.example) shouldBe
      Vector("Physics > Optics", "Optics > Notions", "Notions > Order", "Order > Ranks")
  }

  it should "be gone after the lock that it offers" in {
    val lock = found(made).findings.head.lock.fold(no => fail(no.reason), identity)
    lock.line shouldBe
      "lock\tCategory:Notions\t3 ways lead through it to categories foreign to 3 subjects"
    found(made, lock) shouldBe Leaks(Vector.empty, 0, 0, 3, Vector.empty)
  }

  "A lock" should "be offered neither for a subject nor where one subject alone goes astray" in {
    val locks = found(made).findings.map(leak => made.graph.name(leak.category).value -> leak.lock)
    locks.collect { case (title, Left(no)) => title -> no } shouldBe
      Vector("Optics" -> NoLock.OneSubject, "Songs" -> NoLock.OneSubject)
    val more = MadeBook.of(subjects :+ "Notions", Vector.empty).copy(foreign = foreign)
    Leaks
      .of(more.decider(made), Many)
      .findings
      .map(leak => leak.lock.left.toOption)
      .take(2) shouldBe
      Vector(Some(NoLock.IsSubject), None)
  }

  // Ranks lies two links below each subject by Teams, and three by Notions and Order.
  private val twoWays = MadeGraph(
    Vector("Physics", "Biology", "Notions", "Order", "Teams", "Ranks"),
    Vector("Physics", "Biology").flatMap(s => Vector(s -> "Notions", s -> "Teams")) ++
      Vector("Notions" -> "Order", "Order" -> "Ranks", "Teams" -> "Ranks"),
    Vector.empty
  )
  private val twoSubjects = MadeBook
    .of(Vector("Physics", "Biology"), Vector.empty)
    .copy(foreign = foreign.take(2))

  "Of a short and a long way the short one" should "be read" in {
    titlesOf(twoWays, Leaks.of(twoSubjects.decider(twoWays), Many)) shouldBe
      Vector(("Teams", 2, 2))
  }

  "A stop in a subject's own file" should "turn the way of that subject alone" in {
    val stop = MadeTopic.marks(Direction.Stop, Vector("Physics" -> "Teams"))
    val file =
      TopicFile(CategoryName("Physics"), Vector.empty, Vector.empty, Vector.empty, stop, None, None)
    val leaks = Leaks.of(twoSubjects.copy(topics = Vector(file)).decider(twoWays), Many)
    titlesOf(twoWays, leaks) shouldBe
      Vector(("Notions", 1, 1), ("Order", 1, 1), ("Teams", 1, 1))
  }

  "Ways" should "not be taken over a stopped link" in {
    val stop = MadeTopic.marks(Direction.Stop, Vector("Biology" -> "Notions"))
    titlesOf(made, found(made, stop*)).head shouldBe (("Notions", 2, 2))
  }

  they should "count more than subjects" in {
    val pairs =
      Vector("Ranks", "Order").map(to => ForeignPair(CategoryName("Physics"), CategoryName(to))) :+
        ForeignPair(CategoryName("Biology"), CategoryName("Notions"))
    val leaks =
      Leaks.of(MadeBook.of(subjects, Vector.empty).copy(foreign = pairs).decider(made), Many)
    titlesOf(made, leaks) shouldBe Vector(("Optics", 2, 1), ("Notions", 2, 1), ("Order", 1, 1))
    // A foreign category right below its subject has no place between.
    names(made, leaks.direct) shouldBe Vector("Biology > Notions")
    leaks.ways shouldBe 3
  }

  "The leaks" should "be as many as asked for, the others counted" in {
    val book = MadeBook.of(subjects, Vector.empty).copy(foreign = foreign)
    val leaks = Leaks.of(book.decider(made), 1)
    titlesOf(made, leaks) shouldBe Vector(("Notions", 3, 3))
    leaks.leftOut shouldBe 3
  }

  they should "count the pairs looked for, which are those that the run has" in {
    val gone = ForeignPair(CategoryName("Physics"), CategoryName("Gone"))
    val book = MadeBook.of(subjects, Vector.empty).copy(foreign = foreign :+ gone)
    Leaks.of(book.decider(made), Many).looked shouldBe 3
  }

  they should "be what plain walks tell, on graphs made at random" in {
    val random = MadeAtRandom(20261228)
    val ways = (0 until 300).map { _ =>
      val one = random.graph()
      val graph = one.graph
      val names = one.categories.take(3)
      val pairs = for
        name <- names
        other <- one.categories.drop(3).takeRight(4)
      yield ForeignPair(CategoryName(name), CategoryName(other))
      val book =
        MadeBook.of(names, random.locks(one) ++ random.stops(one)).copy(foreign = pairs)
      val decider = book.decider(one)
      val every = (0 until graph.links).toVector.map(LinkId(_))

      /** The shortest way whose links, from the last to the first, have the lowest numbers. */
      def way(from: CategoryNode, to: CategoryNode): Option[Vector[LinkId]] =
        val open = every.filterNot(decider.topic(from).stopped.contains)
        val rounds = Vector.iterate(Set(from), one.categories.size) { at =>
          at ++ open.filter(link => at(graph.parent(link))).map(graph.child(_))
        }
        Option.when(rounds.last(to)) {
          (rounds.indexWhere(_(to)) to 1 by -1)
            .foldLeft((to, Vector.empty[LinkId])) { case ((at, below), step) =>
              val last = open
                .filter(link => graph.child(link) == at && rounds(step - 1)(graph.parent(link)))
                .minBy(_.value)
              (graph.parent(last), last +: below)
            } match { case (_, links) => links }
        }

      val found = pairs.flatMap { pair =>
        val subject = one.named(pair.subject)
        way(subject, one.named(pair.category)).map(subject -> _)
      }
      val expected = found
        .flatMap((subject, links) => links.dropRight(1).map(graph.child(_) -> (subject -> links)))
        .groupMap((category, _) => category)((_, of) => of)
        .map { (category, of) =>
          val subjects = of.map((subject, _) => subject).distinct
          category -> (of.size, subjects.size, of.map((_, links) => links.size).max)
        }
      val leaks = Leaks.of(decider, 100)
      withClue(s"${one.links.toString}: ") {
        leaks.findings
          .map(leak => leak.category -> (leak.ways, leak.subjects, leak.example.size))
          .toMap shouldBe expected
        leaks.ways shouldBe found.size
        leaks.direct.size shouldBe found.count((_, links) => links.size == 1)
        leaks.findings.foreach { leak =>
          found.map((_, links) => links) should contain(leak.example)
          leak.example.dropRight(1).map(graph.child(_)) should contain(leak.category)
        }
        val order = leaks.findings.map(l => (-l.ways, -l.subjects, -l.example.size))
        order shouldBe order.sorted
      }
      leaks.findings.size
    }
    ways.count(_ > 1) should be > 10
  }

  they should "not depend on the order of the input" in {
    val turned = MadeGraph(titles.reverse, links.reverse, Vector.empty)
    val other = MadeBook.of(subjects.reverse, Vector.empty).copy(foreign = foreign.reverse)
    val leaks = Leaks.of(other.decider(turned), Many)
    titlesOf(turned, leaks).take(2) shouldBe titlesOf(made, found(made)).take(2)
    titlesOf(turned, leaks).toSet shouldBe titlesOf(made, found(made)).toSet
  }
