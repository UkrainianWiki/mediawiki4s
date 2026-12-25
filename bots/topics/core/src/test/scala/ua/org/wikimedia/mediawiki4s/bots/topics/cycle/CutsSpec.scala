package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Mark, Statement, TopicFile}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.*
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.bots.topics.{
  Facts,
  LinkSet,
  Property,
  StatementSource,
  Statements
}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, ItemId, LinkId}

class CutsSpec extends AnyFlatSpec with Matchers:

  private val Many = 20

  private def cuts(made: MadeTopic, marks: Mark*): Cuts =
    Cuts.of(made.decider(marks.toVector), made.judges, Many, Many)

  private def stop(links: (String, String)*): Vector[Mark] =
    MadeTopic.marks(Direction.Stop, links.toVector)

  private def lock(category: String): Mark = Mark.Lock(category, "made up")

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
    cut.rest shouldBe 0
    cut.links.head.way.map(fields.name) shouldBe Vector("Physics > Fields", "Fields > Sound")
    cut.links.head.follow.line shouldBe
      "link\tfollow\tCategory:Fields\tCategory:Sound\tbelongs to Physics; stopped by lock Fields"
  }

  they should "be as many as asked for, with what the others take" in {
    val decider = fields.decider(Vector(lock("Fields")))
    val cut = Cuts.of(decider, fields.judges, Many, 1).findings.head
    cut.links.map(of => fields.name(of.link)) shouldBe Vector("Fields > Sound")
    cut.rest shouldBe 6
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
    val wiki = "en.example"
    // Three articles are in Optics; a line puts the one of the item 1 outside.
    val made = FiledGraph(
      wiki,
      VoteWikis.Day,
      Vector(Filed("Physics", None), Filed("Optics", None)),
      Vector("Physics" -> "Optics"),
      Vector(1, 2, 3).map(item => FiledArticle(Some(item), Vector("Optics")))
    )
    val statements =
      Statements.builder(wiki, VoteWikis.Day, StatementSource.forRules(wiki))
    statements.add(Property.InstanceOf, ItemId(1), ItemId(9))
    val file = TopicFile(
      "Physics",
      Vector.empty,
      Vector.empty,
      Vector(Statement(Property.InstanceOf, ItemId(9), false, "made up")),
      Vector.empty
    )
    val judges = MadeJudges.of(
      3,
      Vector(CategoryNode(0) -> MadeJudgement(Set(0, 1, 2), Set.empty, Set.empty))
    )
    val book =
      MadeBook.of(Vector("Physics"), stop("Physics" -> "Optics")).copy(topics = Vector(file))
    val found =
      Cuts.of(book.decider(Facts(made.graph, statements.result())), judges, Many, Many)
    found.findings.map(_.judged) shouldBe Vector(Judged(2, 2, 0, 0))
  }

  they should "be what walks tell apart, on graphs made at random" in {
    val random = MadeAtRandom(20261225)
    (0 until 100).foreach { _ =>
      val made = random.graph()
      val graph = made.graph
      val marks = random.locks(made) ++ random.stops(made)
      val judgement = random.judgement(graph.articles)
      val topic = CategoryNode(0)
      val judges = MadeJudges.of(graph.articles, Vector(topic -> judgement))
      val decider = MadeBook.of(made.categories.take(1), marks).decider(made)
      val found = Cuts.of(decider, judges, Many, Many)

      val decisions = decider.topic(topic)
      val over = made.all - decisions.stopped
      val walks = Walks(graph)
      def belonging(links: LinkSet): Set[Int] =
        judgement.belong.filter { at =>
          walks.articles(topic, links).contains(graph.allArticles.drop(at).next())
        }
      val start = belonging(over)
      val byEntry = (0 until graph.links).toVector
        .map(LinkId(_))
        .flatMap(link => decisions.by(link).map(_.entry -> link))
        .groupMap((entry, _) => entry)((_, link) => link)
      val opened = byEntry.map { (entry, links) =>
        entry -> (belonging(over | LinkSet.of(graph.links, links)) -- start)
      }
      withClue(s"${made.links.toString} by ${marks.map(_.name).toString}: ") {
        found.findings.map(cut => cut.entry -> cut.judged.belong).toMap shouldBe
          opened.map((entry, gained) => entry -> gained.size).filter((_, size) => size > 0)
        found.together shouldBe
          (belonging(made.all) -- start -- opened.values.flatten).size
        found.findings.foreach { cut =>
          cut.links.map(_.judged.belong).sum + cut.rest shouldBe cut.judged.belong
        }
      }
    }
  }
