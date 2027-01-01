package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.annotation.tailrec

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Mark, TopicFile}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.LinkSet
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.*
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class CutsSpec extends AnyFlatSpec with Matchers:

  private val Many = 20

  private def cuts(made: MadeTopic, marks: Mark*): Cuts =
    Cuts.of(made.decider(marks.toVector), made.judges, Many, Many)

  private def stop(links: (String, String)*): Vector[Mark] =
    MadeTopic.marks(Direction.Stop, links.toVector)

  private def lock(category: String): Mark = Mark.Lock(CategoryName(category), "made up")

  // Physics has lost Optics by one stop, and is rightly kept from Teams by another.
  private val physics = MadeTopic(
    Vector(
      Filled("Physics", 40, 0, 0),
      Filled("Optics", 4, 2, 0),
      Filled("Lenses", 1, 0, 1),
      Filled("Teams", 0, 0, 50)
    ),
    Vector(
      "Physics" -> "Optics",
      "Optics" -> "Lenses",
      "Lenses" -> "Optics",
      "Physics" -> "Teams"
    ),
    Vector.empty
  )

  "A cut" should "rank by what belongs, not by all that it takes" in {
    val found = cuts(physics, stop("Physics" -> "Optics", "Physics" -> "Teams")*)
    // The fifty wrong ones are no loss.
    found.findings.map(_.entry) shouldBe Vector("link stop Physics > Optics")
    found.findings.head.judged shouldBe Judged(8, 5, 2, 1)
    found.leftOut shouldBe 0
  }

  it should "stand above one that takes more wrong articles and fewer that belong" in {
    val made = physics.copy(categories = physics.categories.init :+ Filled("Teams", 1, 0, 50))
    val found = cuts(made, stop("Physics" -> "Optics", "Physics" -> "Teams")*)
    found.findings.map(cut => (cut.entry, cut.judged.belong, cut.judged.wrong)) shouldBe Vector(
      ("link stop Physics > Optics", 5, 1),
      ("link stop Physics > Teams", 1, 50)
    )
  }

  it should "not be made of what is reached another way" in {
    val made = physics.copy(links = physics.links :+ ("Physics" -> "Lenses"))
    cuts(made, stop("Physics" -> "Optics")*).findings shouldBe empty
  }

  it should "never be a link to discuss, nor count what is behind one" in {
    val asked = Mark.Discuss(CategoryName("Physics"), CategoryName("Optics"), "is it physics?")
    val none = cuts(physics, asked)
    (none.findings, none.leftOut, none.together) shouldBe ((Vector.empty, 0, 0))
    // Lenses are cut off by a stop too, but whether they are physics is the same question.
    val both = physics.copy(links = physics.links :+ ("Physics" -> "Lenses"))
    val stopped = cuts(both, asked +: stop("Physics" -> "Lenses")*)
    (stopped.findings, stopped.together) shouldBe ((Vector.empty, 0))
    // Behind a question there may be further stops: none of them is told.
    val chain = cuts(physics, asked +: stop("Optics" -> "Lenses")*)
    (chain.findings, chain.together) shouldBe ((Vector.empty, 0))
  }

  // A lock on Fields stops two links, one of them into a chain of two stops.
  private val fields = MadeTopic(
    Vector(
      Filled("Physics", 40, 0, 0),
      Filled("Fields", 1, 0, 0),
      Filled("Optics", 6, 0, 3),
      Filled("Sound", 4, 0, 0),
      Filled("Music", 7, 0, 0)
    ),
    Vector(
      "Physics" -> "Fields",
      "Fields" -> "Optics",
      "Fields" -> "Sound",
      "Sound" -> "Music"
    ),
    Vector.empty
  )

  "The links of one entry" should "be one cut, the link that loses the most first" in {
    val cut = cuts(fields, lock("Fields")).findings.head
    cut.entry shouldBe "lock Fields"
    cut.judged shouldBe Judged(20, 17, 0, 3)
    cut.links.map(of => (fields.name(of.link), of.judged)) shouldBe Vector(
      ("Fields > Sound", Judged(11, 11, 0, 0)),
      ("Fields > Optics", Judged(9, 6, 0, 3))
    )
    (cut.further, cut.joint) shouldBe ((0, Joint(0, Vector.empty, 0)))
    cut.links.head.way.map(fields.name) shouldBe Vector("Physics > Fields", "Fields > Sound")
    cut.links.head.follow.map(_.line) shouldBe Right(
      "link\tfollow\tCategory:Fields\tCategory:Sound\tbrings to Physics: 11 belong, " +
        "0 clearly wrong, 0 differ, 0 not judged; was stopped by lock Fields"
    )
    // No line stands for either link: a lock stops them.
    cut.links.map(_.standing) shouldBe Vector(None, None)
  }

  "A line" should "not be offered where more is clearly wrong than belongs" in {
    val made = physics.copy(categories = physics.categories.init :+ Filled("Teams", 1, 0, 50))
    val found = cuts(made, stop("Physics" -> "Optics", "Physics" -> "Teams")*)
    found.findings.flatMap(_.links).map(_.follow.isRight) shouldBe Vector(true, false)
    found.findings.last.links.head.follow shouldBe Left(NoLine.MoreWrong(CategoryNode(0)))
  }

  it should "not be offered for a link that brings nothing without those before it" in {
    val chain = fields.copy(links = Vector("Physics" -> "Sound", "Sound" -> "Music"))
    val both = MadeBook
      .of(Vector("Physics"), Vector.empty)
      .copy(rules = Vector(MadeBook.stopsNamed("u")))
    val links = Cuts.of(chain.decider(both), chain.judges, Many, Many).findings.head.links
    links.map(of => (chain.name(of.link), of.judged.belong, of.alone.belong)) shouldBe
      Vector(("Physics > Sound", 4, 4), ("Sound > Music", 7, 0))
    links.last.follow shouldBe Left(NoLine.NeedsOthers)
  }

  it should "come with the one that stops the link, a topic's own file before marks.tsv" in {
    val marks = stop("Physics" -> "Optics")
    cuts(physics, marks*).findings.head.links.head.standing.map(_.topic) shouldBe Some(None)
    val own = TopicFile(
      CategoryName("Physics"),
      Vector.empty,
      Vector.empty,
      Vector.empty,
      marks,
      None,
      None
    )
    val book = MadeBook.of(Vector("Physics"), marks).copy(topics = Vector(own))
    Cuts
      .of(physics.decider(book), physics.judges, Many, Many)
      .findings
      .head
      .links
      .head
      .standing
      .map(_.topic) shouldBe Some(Some(CategoryNode(0)))
  }

  they should "be as many as asked for, with what the others take" in {
    val decider = fields.decider(Vector(lock("Fields")))
    val cut = Cuts.of(decider, fields.judges, Many, 1).findings.head
    cut.links.map(of => fields.name(of.link)) shouldBe Vector("Fields > Sound")
    (cut.further, cut.joint) shouldBe ((6, Joint(0, Vector.empty, 0)))
  }

  // Nothing of physics is in Birds and Birds of prey themselves, whose links one rule stops.
  private val row = MadeTopic(
    Vector(
      Filled("Physics", 40, 0, 0),
      Filled("Birds", 0, 2, 0),
      Filled("Birds_of_prey", 0, 0, 1),
      Filled("Eagles", 5, 0, 0),
      Filled("Water", 0, 0, 0),
      Filled("Birds_of_lakes", 0, 0, 0),
      Filled("Birds_of_song", 3, 0, 0)
    ),
    Vector(
      "Physics" -> "Birds",
      "Birds" -> "Birds_of_prey",
      "Birds_of_prey" -> "Eagles",
      "Physics" -> "Water",
      "Water" -> "Birds_of_lakes",
      "Birds_of_lakes" -> "Birds_of_prey",
      "Physics" -> "Birds_of_song"
    ),
    Vector.empty
  )

  private def outer(cut: Cut): Vector[(String, Judged)] =
    cut.joint.outer.map(of => row.name(of.link) -> of.behind)

  "What several links of an entry cut together" should "be told by the outer ones" in {
    val cut = Cuts.of(row.decider(Vector.empty, "Birds"), row.judges, Many, Many).findings.head
    cut.judged shouldBe Judged(11, 8, 2, 1)
    cut.links.map(of => row.name(of.link) -> of.judged.belong) shouldBe
      Vector("Physics > Birds of song" -> 3)
    cut.further shouldBe 0
    // The five eagles are behind both, and count once.
    cut.joint.articles shouldBe 5
    outer(cut) shouldBe Vector(
      "Physics > Birds" -> Judged(8, 5, 2, 1),
      "Water > Birds of lakes" -> Judged(6, 5, 0, 1)
    )
    cut.joint.outer.last.way.map(row.name) shouldBe
      Vector("Physics > Water", "Water > Birds of lakes")
  }

  it should "be apart from what the limit leaves out" in {
    val decider = row.decider(Vector.empty, "Birds")
    val none = Cuts.of(decider, row.judges, Many, 0).findings.head
    (none.links, none.further, none.joint) shouldBe ((Vector.empty, 3, Joint(5, Vector.empty, 2)))
    val one = Cuts.of(decider, row.judges, Many, 1).findings.head
    (one.further, one.joint.articles, one.joint.leftOut) shouldBe ((0, 5, 1))
    outer(one).map((name, _) => name) shouldBe Vector("Physics > Birds")
  }

  "What only two entries together cut" should "be counted apart" in {
    val found = cuts(fields, lock("Fields") +: stop("Sound" -> "Music")*)
    found.findings.map(cut => (cut.entry, cut.judged.belong)) shouldBe Vector(("lock Fields", 10))
    found.together shouldBe 7
  }

  "Cuts" should "be as many as asked for, the others counted" in {
    val marks = stop("Physics" -> "Fields") ++ stop("Sound" -> "Music")
    val open = fields.copy(links = fields.links :+ ("Physics" -> "Sound"))
    val found = Cuts.of(open.decider(marks), open.judges, 1, Many)
    // Both take seven, but behind Fields there are wrong articles too.
    found.findings.map(_.entry) shouldBe Vector("link stop Sound > Music")
    found.leftOut shouldBe 1
  }

  they should "not be sought in a topic that nobody judges, which is told" in {
    val decider = physics.decider(stop("Physics" -> "Optics"))
    Cuts.of(decider, Judges.of(None, None), Many, Many) shouldBe
      Cuts(Vector.empty, 0, 0, Vector(CategoryNode(0)))
  }

  they should "not depend on the order of the input" in {
    def told(made: MadeTopic) =
      val marks = lock("Fields") +: stop("Sound" -> "Music")
      cuts(made, marks*).findings.map { cut =>
        (cut.entry, cut.judged, cut.links.map(of => (made.name(of.link), of.judged)))
      }
    told(
      MadeTopic(
        fields.categories.head +: fields.categories.tail.reverse,
        fields.links.reverse,
        Vector.empty
      )
    ) shouldBe told(fields)
  }

  they should "leave out the articles that a line of the topic's file speaks of" in {
    val made = MadeLines.graph(
      Vector("Physics", "Optics"),
      Vector("Physics" -> "Optics"),
      MadeLines.plain(2, "Optics") ++
        Vector(MadeLines.inside("Optics"), MadeLines.outside("Optics"))
    )
    val says = MadeJudgement(Set(0, 1, 2, 3), Set.empty, Set.empty)
    val judges = MadeJudges.of(4, Vector(CategoryNode(0) -> says))
    val book = MadeBook
      .of(Vector("Physics"), stop("Physics" -> "Optics"))
      .copy(topics = Vector(MadeLines.file("Physics")))
    val found = Cuts.of(book.decider(MadeLines.facts(made)), judges, Many, Many)
    found.findings.map(_.judged) shouldBe Vector(Judged(2, 2, 0, 0))
  }

  they should "be what walks tell apart, on graphs made at random" in {
    val random = MadeAtRandom(20261225)
    val told = (0 until 700).flatMap { _ =>
      val made = random.graph()
      val graph = made.graph
      val marks = random.locks(made) ++ random.stops(made)
      val judgement = random.judgement(graph.articles, 4 + random.below(12))
      val topic = CategoryNode(0)
      val judges = MadeJudges.of(graph.articles, Vector(topic -> judgement))
      val decider = MadeBook
        .of(made.categories.take(1), marks)
        .copy(rules = Vector(random.rule()))
        .decider(made)
      val found = Cuts.of(decider, judges, Many, Many)

      val decisions = decider.topic(topic)
      val over = made.all - decisions.stopped
      val walks = Walks(graph)
      def numbers(set: ArticleSet): Set[Int] =
        graph.allArticles.filter(set.contains).map(_.value).toSet
      def reached(links: LinkSet): Set[Int] = numbers(walks.articles(topic, links))
      def judged(of: Set[Int]): Judged = Judged(
        of.size,
        (of & judgement.belong).size,
        (of & judgement.differ).size,
        (of & judgement.wrong).size
      )
      def open(links: LinkSet, more: Iterable[LinkId]): LinkSet =
        links | LinkSet.of(graph.links, more.toVector)
      val start = reached(over)
      val byEntry = (0 until graph.links).toVector
        .map(LinkId(_))
        .filter(decisions.stopped.contains)
        .flatMap(link => decisions.by(link).map(_.entry -> link))
        .groupMap((entry, _) => entry)((_, link) => link)
      val opened =
        byEntry.map((entry, links) => entry -> (reached(open(over, links)) -- start))

      /** The best links one after another, by walks alone. */
      @tailrec def greedy(
          at: LinkSet,
          links: Vector[LinkId],
          named: Vector[(LinkId, Judged)]
      ): (LinkSet, Vector[(LinkId, Judged)]) =
        val gains =
          links.map(link => link -> judged(reached(open(at, Vector(link))) -- reached(at)))
        gains
          .filter((_, of) => of.belong > 0)
          .minByOption((link, of) => (-of.belong, link.value)) match
          case None      => (at, named)
          case Some(one) =>
            val (link, _) = one
            greedy(open(at, Vector(link)), links, named :+ one)

      /** What is reached from `link` over `at` without what the topic reaches. */
      def behind(link: LinkId, at: LinkSet, has: Walked, held: Set[Int]): Set[Int] =
        val inside = (0 until graph.links).map(LinkId(_)).filter { l =>
          at.contains(l) && !has.reaches(graph.parent(l)) && !has.reaches(graph.child(l))
        }
        val from = graph.child(link)
        numbers(walks.articles(from, LinkSet.of(graph.links, inside))) -- held

      withClue(s"${made.links.toString} by ${marks.map(_.name).toString}: ") {
        found.findings.map(cut => cut.entry -> cut.judged).toMap shouldBe
          opened.map((entry, gained) => entry -> judged(gained)).filter((_, of) => of.belong > 0)
        found.together shouldBe (
          (reached(made.all) & judgement.belong) -- start -- opened.values.flatten
        ).size
        found.findings.foreach { cut =>
          val links = byEntry(cut.entry)
          val (last, named) = greedy(over, links, Vector.empty)
          cut.links.map(of => of.link -> of.judged) shouldBe named
          cut.links.foreach { of =>
            of.alone shouldBe judged(reached(open(over, Vector(of.link))) -- start)
          }
          cut.further shouldBe 0
          val held = reached(last)
          val rest = (reached(open(over, links)) -- held) & judgement.belong
          cut.joint.articles shouldBe rest.size
          val has = walks.walk(topic, last)
          val outer = links
            .filter(link => has.reaches(graph.parent(link)) && !has.reaches(graph.child(link)))
            .map(link => link -> behind(link, open(over, links), has, held))
            .filter((_, of) => (of & judgement.belong).nonEmpty)
          cut.joint.outer.map(of => of.link -> of.behind).toSet shouldBe
            outer.map((link, of) => link -> judged(of)).toSet
          outer.flatMap((_, of) => of & judgement.belong).toSet shouldBe rest
        }
        // A limit names the first ones and moves nothing else.
        Cuts.of(decider, judges, Many, 1).findings.zip(found.findings).foreach { (one, all) =>
          one.links shouldBe all.links.take(1)
          one.further shouldBe all.links.drop(1).map(_.judged.belong).sum
          one.joint shouldBe
            Joint(all.joint.articles, all.joint.outer.take(1), all.joint.outer.drop(1).size)
        }
      }
      found.findings.map(_.joint.articles)
    }
    // The case is there at all.
    told.count(_ > 0) should be > 10
  }
