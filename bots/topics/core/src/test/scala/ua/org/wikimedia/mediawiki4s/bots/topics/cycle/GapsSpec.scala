package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark, TopicFile}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{Decider, State}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{LinkSet, Property}
import ua.org.wikimedia.mediawiki4s.bots.topics.list.TopicList
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.*
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.bots.topics.{
  SmallCategory,
  SmallLink,
  SmallStatement,
  SmallWiki
}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, ItemId, LinkId}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class GapsSpec extends AnyFlatSpec with Matchers:

  private val Many = 50
  private val silent = Judges.of(None, None)

  private def decider(made: MadeGraph, subjects: Vector[String], marks: Mark*): Decider =
    MadeBook.of(subjects, marks.toVector).decider(made)

  private def gaps(made: MadeGraph, subjects: Vector[String], marks: Mark*): Gaps =
    Gaps.of(decider(made, subjects, marks*), silent, Many, Many)

  private def told(made: MadeGraph, gaps: Gaps): Vector[(Common, Vector[(String, Int)], Int)] =
    gaps.findings.map { gap =>
      (gap.common, gap.links.map(of => MadeTopic.name(made, of.link) -> of.articles), gap.articles)
    }

  private def follow(links: (String, String)*): Vector[Mark] =
    MadeTopic.marks(Direction.Follow, links.toVector)

  private def stop(links: (String, String)*): Vector[Mark] =
    MadeTopic.marks(Direction.Stop, links.toVector)

  "A gap" should "rank by the articles it settles, not by its links" in {
    val small = Vector.tabulate(10)(at => s"Music of ${at.toString}")
    val made = MadeGraph(
      Vector("Music", "Rhythm", "Drums") ++ small,
      Vector("Music" -> "Rhythm", "Rhythm" -> "Drums", "Drums" -> "Rhythm") ++
        small.map("Music" -> _),
      MadeGraph.in(40, "Drums") ++ small.flatMap(MadeGraph.in(1, _))
    )
    told(made, gaps(made, Vector("Music"), follow("Rhythm" -> "Drums")*)) shouldBe Vector(
      (Common.Nothing, Vector("Music > Rhythm" -> 40), 40),
      (Common.Word("music"), small.map(title => s"Music > $title" -> 1), 10)
    )
  }

  private val songs = MadeGraph(
    Vector("Songs", "Old_songs", "New_songs", "Lost_(songs)"),
    Vector("Songs" -> "Old_songs", "Songs" -> "New_songs", "Old_songs" -> "Lost_(songs)"),
    MadeGraph.in(3, "Old_songs", "New_songs") ++ MadeGraph.in(2, "New_songs") ++
      MadeGraph.in(9, "Lost_(songs)")
  )

  it should "count an article of two of its links once" in {
    told(songs, gaps(songs, Vector("Songs"))) shouldBe Vector(
      (Common.Word("songs"), Vector("Songs > New songs" -> 5, "Songs > Old songs" -> 3), 5)
    )
  }

  it should "hold what a link opens to another of its links, in a topic that reaches both" in {
    // For Old songs the lost ones are next; following that link brings them to Songs too.
    val found = gaps(songs, Vector("Songs", "Old_songs")).findings
    found.map(gap => (gap.articles, gap.topics.map(of => of.topic -> of.judged.articles))) shouldBe
      Vector((23, Vector(CategoryNode(0) -> 14, CategoryNode(1) -> 9)))
  }

  it should "not be made of a link that is stopped, nor of what is certain already" in {
    gaps(songs, Vector("Songs"), stop("Songs" -> "Old_songs", "Songs" -> "New_songs")*) shouldBe
      Gaps(Vector.empty, 0)
    val followed = follow("Songs" -> "New_songs", "Old_songs" -> "Lost_(songs)")
    told(songs, gaps(songs, Vector("Songs"), followed*)) shouldBe
      Vector((Common.Word("songs"), Vector("Songs > Old songs" -> 9), 9))
  }

  private val behind = MadeGraph(
    Vector("Topic", "Songs", "Verse"),
    Vector("Topic" -> "Songs", "Topic" -> "Verse", "Verse" -> "Songs"),
    MadeGraph.in(4, "Songs") ++ MadeGraph.in(2, "Verse")
  )

  it should "not have the judges speak of what is behind a link to discuss" in {
    val marks = Mark.Discuss(CategoryName("Topic"), CategoryName("Songs"), "every song?") +: follow(
      "Verse" -> "Songs"
    )
    val says = MadeJudgement(Set(0, 4), Set(1), Set(2, 3, 5))
    val judges = MadeJudges.of(behind.graph.articles, Vector(CategoryNode(0) -> says))
    val found = Gaps.of(decider(behind, Vector("Topic"), marks*), judges, Many, Many).findings
    found.flatMap(_.topics) shouldBe Vector(PerTopic(CategoryNode(0), Judged(6, 1, 0, 1), 4))
  }

  it should "say what the judges say of its articles" in {
    val says = MadeJudgement(Set(0, 1), Set(2), Set(3))
    val judges = MadeJudges.of(songs.graph.articles, Vector(CategoryNode(0) -> says))
    Gaps.of(decider(songs, Vector("Songs")), judges, Many, Many).findings.head.topics shouldBe
      Vector(PerTopic(CategoryNode(0), Judged(5, 2, 1, 1), 0))
  }

  it should "give each link its own numbers, and a line only where they bear it" in {
    // New songs hold articles 0 to 4, of which 0 to 2 are old songs too.
    def links(says: MadeJudgement) =
      val judges = MadeJudges.of(songs.graph.articles, Vector(CategoryNode(0) -> says))
      Gaps.of(decider(songs, Vector("Songs")), judges, Many, Many).findings.head.links
    val some = links(MadeJudgement(Set(3, 4), Set(2), Set(0)))
    some.map(of => (MadeTopic.name(songs, of.link), of.judged)) shouldBe Vector(
      "Songs > New songs" -> Judged(5, 2, 1, 1),
      "Songs > Old songs" -> Judged(3, 0, 1, 1)
    )
    some.map(_.follow.map(_.line)) shouldBe Vector(
      Right(
        "link\tfollow\tCategory:Songs\tCategory:New songs\tsettles 5 articles: 2 belong, " +
          "1 clearly wrong, 1 differ, 1 not judged"
      ),
      Left(NoLine.MoreWrong(CategoryNode(0)))
    )
    // The one that belongs is a lost song.
    links(MadeJudgement(Set(9), Set(0), Set.empty)).map(_.follow) shouldBe
      Vector(Left(NoLine.NoneBelong), Left(NoLine.NoneBelong))
  }

  it should "tell when under a tenth of its articles are judged" in {
    Judged(10, 1, 0, 0).isThin shouldBe false
    Judged(11, 1, 0, 0).isThin shouldBe true
    Judged(11, 0, 1, 1).isThin shouldBe false
    Judged.none.isThin shouldBe false
  }

  it should "offer no line where a topic that would get articles has no judge" in {
    gaps(songs, Vector("Songs")).findings.head.links
      .map(of => (of.judged, of.unjudged, of.follow)) shouldBe Vector(
      (Judged.none, 5, Left(NoLine.NoJudge(Vector(CategoryNode(0))))),
      (Judged.none, 3, Left(NoLine.NoJudge(Vector(CategoryNode(0)))))
    )
  }

  // Art is undecided over Physics, which a lock stops for every topic but Physics itself.
  private val locked = MadeGraph(
    Vector("Physics", "Biology", "Art"),
    Vector("Physics" -> "Art", "Biology" -> "Physics"),
    MadeGraph.in(3, "Art") ++ MadeGraph.in(1, "Physics")
  )

  it should "count what its line opens where a lock stops it now" in {
    val marks = Mark.Lock(CategoryName("Physics"), "made up") +: follow("Biology" -> "Physics")
    val (physics, biology) = (CategoryNode(0), CategoryNode(1))
    def link(judges: (CategoryNode, MadeJudgement)*): GapLink =
      val says = MadeJudges.of(locked.graph.articles, judges.toVector)
      val by = decider(locked, Vector("Physics", "Biology"), marks*)
      val links = Gaps.of(by, says, Many, Many).findings.flatMap(_.links)
      links.map(of => MadeTopic.name(locked, of.link)) shouldBe Vector("Physics > Art")
      links.head
    val good = MadeJudgement(Set(0, 1, 2), Set.empty, Set.empty)
    val bad = MadeJudgement(Set(0), Set.empty, Set(1, 2))

    val silent = link(physics -> good)
    (silent.articles, silent.judged) shouldBe ((3, Judged(3, 3, 0, 0)))
    silent.opens shouldBe Vector(PerTopic(biology, Judged(3, 0, 0, 0), 0))
    silent.follow shouldBe Left(NoLine.NoJudge(Vector(biology)))

    link(physics -> good, biology -> bad).follow shouldBe Left(NoLine.MoreWrong(biology))

    val both = link(physics -> good, biology -> good)
    both.settled shouldBe Judged(6, 6, 0, 0)
    both.follow.map(_.reason) shouldBe
      Right("settles 6 articles: 6 belong, 0 clearly wrong, 0 differ, 0 not judged")
  }

  it should "offer what holds for every subject, on graphs made at random" in {
    val random = MadeAtRandom(20270101)
    val seen = (0 until 300).flatMap { _ =>
      val made = random.graph()
      val graph = made.graph
      val subjects = made.categories.take(3)
      val own = TopicFile(
        CategoryName(subjects.head),
        Vector.empty,
        Vector.empty,
        Vector.empty,
        random.marks(made).filter(_ => random.below(3) == 0),
        None,
        None
      )
      // The wiki's marks leave many links to the rule and to the locks.
      val marks = random.locks(made) ++ random.marks(made).filter(_ => random.below(3) == 0)
      val book =
        MadeBook.of(subjects, marks).copy(rules = Vector(random.rule()), topics = Vector(own))
      val by = book.decider(made)
      val nodes = made.nodes(subjects*)
      // Now and then the last subject has no judge.
      val judgedNodes = if random.below(3) == 0 then nodes.init else nodes
      val judges =
        MadeJudges.of(graph.articles, judgedNodes.map(_ -> random.judgement(graph.articles, 4)))
      val walks = Walks(graph)
      def certain(of: Decider, topic: CategoryNode): ArticleSet =
        walks.articles(topic, of.topic(topic).followed)

      Gaps.of(by, judges, Many, Many).findings.flatMap(_.links).map { link =>
        val mark = MadeTopic
          .marks(
            Direction.Follow,
            Vector(made.links.find((a, b) => s"$a > $b" == ends(made, link.link)).get)
          )
          .head
        val changed = by.withEntry(Entry.OfMark(mark))
        val gains = nodes.zipWithIndex
          .map { (topic, at) =>
            val gained = certain(changed, topic) - certain(by, topic)
            val says = judges.of(Judge.Joined, at)
            val judged = says.fold(Judged(gained.size, 0, 0, 0))(Judged.in(gained, _))
            (topic, judged, says.isDefined)
          }
          .filter((_, judged, _) => judged.articles > 0)
        val stopped = gains.filter((topic, _, _) => by.topic(topic).stopped.contains(link.link))
        withClue(s"${ends(made, link.link)} of ${made.links.toString}: ") {
          link.opens.map(of => of.topic -> of.judged).toMap shouldBe
            stopped.map((topic, judged, _) => topic -> judged).toMap
          link.settled.belong shouldBe gains.map((_, judged, _) => judged.belong).sum
          link.articles shouldBe
            (gains.diff(stopped)).map((_, judged, _) => judged.articles).sum
          link.follow.isRight shouldBe
            (gains.forall((_, judged, isJudged) => isJudged && !judged.moreWrong) &&
              gains.exists((_, judged, _) => judged.belong > 0))
        }
        (stopped.nonEmpty, link.follow.isRight)
      }
    }
    // A line with a stop that it opens, one without, and one withheld for a stop.
    seen.toSet should contain allOf ((true, true), (false, true), (true, false))
  }

  private def ends(made: MadeGraph, link: LinkId): String =
    s"${made.categories(made.graph.parent(link).value)} > " +
      made.categories(made.graph.child(link).value)

  "A link" should "be in the group of the word that most links share" in {
    val made = MadeGraph(
      Vector("Old_music", "Old_music_of_Spain", "Music_of_Peru", "Music_of_Chad"),
      Vector(
        "Old_music" -> "Old_music_of_Spain",
        "Old_music" -> "Music_of_Peru",
        "Old_music" -> "Music_of_Chad"
      ),
      MadeGraph.in(1, "Old_music_of_Spain") ++ MadeGraph.in(1, "Music_of_Peru") ++
        MadeGraph.in(1, "Music_of_Chad")
    )
    gaps(made, Vector("Old_music")).findings.map(gap => gap.common -> gap.links.size) shouldBe
      Vector(Common.Word("music") -> 3)
  }

  it should "not be grouped by a short word, nor by one that very many categories have" in {
    val names = Vector.tabulate(30)(at => s"N${at.toString}_from_of")
    val made = MadeGraph(
      names,
      Vector(names(0) -> names(1), names(0) -> names(2)),
      MadeGraph.in(1, names(1)) ++ MadeGraph.in(1, names(2))
    )
    gaps(made, Vector(names(0))).findings.map(_.common) shouldBe
      Vector(Common.Nothing, Common.Nothing)
  }

  it should "be grouped by a statement of both when no word is shared" in {
    val wiki = SmallWiki(
      Vector(
        SmallCategory(CategoryName("Physics"), Some(11), 0),
        SmallCategory(CategoryName("Optics"), Some(12), 2),
        SmallCategory(CategoryName("Sound"), Some(13), 3),
        SmallCategory(CategoryName("Lamps"), Some(14), 4)
      ),
      Vector(SmallLink(0, 1), SmallLink(0, 2), SmallLink(0, 3)),
      Vector(
        SmallStatement(Property.MainTopic, 11, 1),
        SmallStatement(Property.MainTopic, 12, 2),
        SmallStatement(Property.InstanceOf, 1, 7),
        SmallStatement(Property.InstanceOf, 2, 7),
        SmallStatement(Property.CombinesTopics, 11, 5),
        SmallStatement(Property.CombinesTopics, 13, 5)
      )
    )
    val found = Gaps.of(
      MadeBook.of(Vector("Physics"), Vector.empty).decider(wiki.facts),
      silent,
      Many,
      Many
    )
    found.findings.map(gap => gap.common -> gap.articles) shouldBe Vector(
      Common.Nothing -> 4,
      Common.Fact(Property.CombinesTopics, ItemId(5), false) -> 3,
      Common.Fact(Property.InstanceOf, ItemId(7), true) -> 2
    )
  }

  "What a limit leaves out" should "be counted" in {
    val one = Gaps.of(decider(songs, Vector("Songs")), silent, 1, 1)
    one.findings.map(gap => (gap.links.size, gap.linksLeftOut, gap.articles)) shouldBe
      Vector((1, 1, 5))
    Gaps.of(decider(songs, Vector("Songs")), silent, 0, 1) shouldBe Gaps(Vector.empty, 1)
  }

  "Gaps" should "be what walks tell apart, on graphs made at random" in {
    val random = MadeAtRandom(20261226)
    (0 until 100).foreach { _ =>
      val made = random.graph()
      val graph = made.graph
      val subjects = made.categories.take(2)
      val by = decider(made, subjects, random.marks(made)*)
      val walks = Walks(graph)
      def gained(topic: CategoryNode, links: Vector[LinkId]): Int =
        val decisions = by.topic(topic)
        val undecided = links.filter(decisions.state(_) == State.Undecided)
        (walks.articles(topic, decisions.followed | LinkSet.of(graph.links, undecided)) -
          walks.articles(topic, decisions.followed)).size
      def all(links: Vector[LinkId]): Int = made.nodes(subjects*).map(gained(_, links)).sum

      val found = Gaps.of(by, silent, Many, Many)
      withClue(s"${made.links.toString}: ") {
        found.findings.foreach { gap =>
          gap.articles shouldBe all(gap.links.map(_.link))
          gap.topics.map(_.judged.articles).sum shouldBe gap.articles
          gap.links.foreach(of => of.articles shouldBe all(Vector(of.link)))
        }
        // No link that settles something is lost, and each is in one gap.
        found.findings.flatMap(_.links).map(_.link).sortBy(_.value) shouldBe
          (0 until graph.links).toVector.map(LinkId(_)).filter(link => all(Vector(link)) > 0)
      }
    }
  }

  they should "leave out the articles that a line of a topic's file speaks of" in {
    val lined = MadeLines.graph(
      Vector("Songs", "Old_songs", "New_songs"),
      Vector("Songs" -> "Old_songs", "Songs" -> "New_songs"),
      MadeLines.plain(3, "Old_songs") ++ MadeLines.plain(2, "New_songs") ++
        Vector(MadeLines.inside("Old_songs"), MadeLines.outside("Old_songs", "New_songs"))
    )
    val book = MadeBook.of(Vector("Songs"), Vector.empty)
    def of(topics: Vector[TopicFile]) =
      Gaps
        .of(book.copy(topics = topics).decider(MadeLines.facts(lined)), silent, Many, Many)
        .findings
        .map(gap => (gap.articles, gap.links.map(_.articles), gap.topics.map(_.judged.articles)))
    of(Vector.empty) shouldBe Vector((7, Vector(5, 3), Vector(7)))
    of(Vector(MadeLines.file("Songs"))) shouldBe Vector((5, Vector(3, 2), Vector(5)))
  }

  they should "count a link as the topic's list does" in {
    val by = decider(songs, Vector("Songs"))
    val topic = CategoryNode(0)
    val list = TopicList.of(songs.graph, by.facts.statements, by.topic(topic), topic, None, None)
    gaps(songs, Vector("Songs")).findings
      .flatMap(_.links)
      .map(of => of.link -> of.articles)
      .shouldBe(list.summary.settle.map(of => of.link -> of.articles))
  }

  they should "not depend on the order of the input" in {
    val turned = MadeGraph(songs.categories.reverse, songs.links.reverse, songs.articles)
    told(turned, gaps(turned, Vector("Old_songs", "Songs"))) shouldBe
      told(songs, gaps(songs, Vector("Songs", "Old_songs")))
  }
