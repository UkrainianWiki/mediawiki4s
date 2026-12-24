package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.*
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.bots.topics.{
  Decider,
  Facts,
  Property,
  Scope,
  SmallCategory,
  SmallLink,
  SmallWiki,
  Statements,
  TopicList,
  Wanted
}
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId

class ScoresSpec extends AnyFlatSpec with Matchers:

  private val Precision = 0.000001

  // The articles by number: Physics 0 and 1, Optics 2 to 4, Vision 5 and 6, Biology 7 to 10,
  // Kyiv 11, Apart 12 and 13.
  private val categories = Vector(
    SmallCategory("Root", None, 0),
    SmallCategory("Physics", None, 2),
    SmallCategory("Optics", None, 3),
    SmallCategory("Vision", None, 2),
    SmallCategory("Biology", None, 4),
    SmallCategory("Kyiv", None, 1),
    SmallCategory("Apart", None, 2)
  )
  private val Articles = 14

  private def index(title: String): Int = categories.indexWhere(_.title == title)

  private val wiki = SmallWiki(
    categories,
    Vector(
      "Root" -> "Physics",
      "Root" -> "Biology",
      "Physics" -> "Optics",
      "Optics" -> "Vision",
      "Biology" -> "Vision",
      "Vision" -> "Optics",
      "Biology" -> "Biology"
    ).map((parent, child) => SmallLink(index(parent), index(child))),
    Vector.empty
  )
  private val facts = wiki.facts

  private def link(direction: Direction, parent: String, child: String): Mark =
    Mark.Link(direction, parent, child, "made up")

  // Root > Physics and Optics > Vision are undecided.
  private val marks = Vector(
    link(Direction.Follow, "Root", "Biology"),
    link(Direction.Follow, "Physics", "Optics"),
    link(Direction.Follow, "Biology", "Vision"),
    link(Direction.Follow, "Biology", "Biology"),
    link(Direction.Stop, "Vision", "Optics")
  )

  private def book(marks: Vector[Mark], topics: Vector[TopicFile]): Rulebook =
    Rulebook(
      WikiFile("en.example", "Category", "Root", Vector.empty, None),
      Vector.empty,
      marks,
      topics,
      Vector("Physics", "Biology", "Kyiv"),
      Vector("Physics", "Biology"),
      Vector(ForeignPair("Physics", "Vision"), ForeignPair("Physics", "Biology")),
      Set("Kyiv"),
      "version",
      Map.empty
    )

  private def of(numbers: Int*): ArticleSet =
    ArticleSet.where(Articles)(article => numbers.contains(article.value))

  // No score reads what the vote says of categories.
  private def topicVote(
      voices: Int,
      judged: ArticleSet,
      belonging: ArticleSet,
      wrong: ArticleSet
  ): Vote.OfTopic =
    val categories = Vote.CategoryCounts(IArray.empty[Byte], IArray.empty[Byte])
    Vote.OfTopic(voices, judged, belonging, wrong, categories, Vector.empty)

  // 6 neither belongs to Physics nor is clearly wrong for it.
  private val vote = Vote(
    Vector(
      topicVote(2, of(0, 1, 2, 5, 6, 7), of(0, 2, 5), of(1, 7)),
      topicVote(2, of(0, 5, 7, 8, 9, 10), of(0, 7, 8), of(5)),
      topicVote(1, of(), of(), of())
    )
  )

  private val scores = Scores.of(Decider(facts, book(marks, Vector.empty)), Some(vote))

  "The scores" should "hold the share of the links that are settled" in {
    scores.settled shouldBe 5.0 / 7
    scores.contested shouldBe 0.0
  }

  it should "hold the reach from the root and from the main subjects, certain and possible" in {
    scores.reachCertain shouldBe Reach(6.0 / 14, Some(11.0 / 14))
    scores.reachPossible shouldBe Reach(11.0 / 14, Some(11.0 / 14))
  }

  it should "hold the overlap of the general subjects" in {
    val physics = wiki.node("Physics")
    val biology = wiki.node("Biology")
    scores.overlapCertain.pairs shouldBe Vector(PairOverlap(physics, biology, 0, 0.0, 0.01))
    // Vision's two articles, of the 6 of Biology and of 11 in all.
    scores.overlapPossible.pairs shouldBe Vector(PairOverlap(physics, biology, 2, 2.0 / 6, 0.01))
    scores.overlapPossible.shareInTwo shouldBe 2.0 / 11
    scores.overlapPossible.ofAll shouldBe 2.0 / 14
  }

  it should "count the foreign categories that a subject still reaches" in {
    scores.leaks shouldBe 1
  }

  it should "measure each topic by the vote" in {
    val physics = scores.perTopic(0)
    val biology = scores.perTopic(1)
    val kyiv = scores.perTopic(2)
    (physics.title, physics.local, physics.certain, physics.possible) shouldBe
      (("Physics", false, 5, 7))
    // Of 0, 1 and 2, judged, 0 and 2 belong; 5 belongs too and is only possible.
    val right = physics.voted.get
    right.right shouldBe (2.0 / 3 +- Precision)
    right.found shouldBe (2.0 / 3 +- Precision)
    right.score shouldBe (2.0 / 3 +- Precision)
    right.kept shouldBe 1.0
    // Clearly wrong: 1 of the three, and of 0, 1, 2, 5 and 6, judged and possible.
    right.wrongCertain shouldBe (1.0 / 3 +- Precision)
    right.wrongPossible shouldBe (0.2 +- Precision)
    (physics.judged, physics.wrong) shouldBe ((3, 1))
    // Of 5 and 7 to 10 two belong; 0 belongs and is not reached.
    val filed = biology.voted.get
    filed.right shouldBe (0.4 +- Precision)
    filed.found shouldBe (2.0 / 3 +- Precision)
    filed.score shouldBe (10.0 / 23 +- Precision)
    filed.kept shouldBe (2.0 / 3 +- Precision)
    filed.wrongCertain shouldBe (0.2 +- Precision)
    (biology.judged, biology.wrong) shouldBe ((5, 1))
    (kyiv.title, kyiv.local, kyiv.certain, kyiv.possible, kyiv.voted) shouldBe
      (("Kyiv", true, 1, 1, None))
  }

  it should "give the means over the topics that are judged" in {
    val all = scores.all.get
    all.right shouldBe ((2.0 / 3 + 0.4) / 2 +- Precision)
    all.score shouldBe ((2.0 / 3 + 10.0 / 23) / 2 +- Precision)
    all.kept shouldBe (2.5 / 3 +- Precision)
    scores.general shouldBe scores.all
    scores.local shouldBe None
    scores.worst.map(_.title) shouldBe Some("Biology")
  }

  it should "have no means without a vote" in {
    val without = Scores.of(Decider(facts, book(marks, Vector.empty)), None)
    without.all shouldBe None
    without.perTopic.map(_.voted) shouldBe Vector(None, None, None)
    without.perTopic.map(_.certain) shouldBe Vector(5, 6, 1)
  }

  it should "judge no topic that nothing belongs to, and give 0 for one with nothing judged" in {
    val nothing = Vote(
      Vector(
        topicVote(2, of(0), of(), of(0)),
        topicVote(2, of(12), of(12), of()),
        topicVote(2, of(11), of(11), of())
      )
    )
    val found = Scores.of(Decider(facts, book(marks, Vector.empty)), Some(nothing)).perTopic
    found.map(_.voted) shouldBe
      Vector(
        None,
        Some(Voted(0.0, 0.0, 0.0, 0.0, 0.0, 0.0)),
        Some(Voted(1.0, 1.0, 1.0, 1.0, 0.0, 0.0))
      )
  }

  it should "name the loops of followed links, but no category that is in itself" in {
    scores.loops shouldBe empty
    val looped = marks.dropRight(1) ++ Vector(
      link(Direction.Follow, "Optics", "Vision"),
      link(Direction.Follow, "Vision", "Optics")
    )
    val found = Scores.of(Decider(facts, book(looped, Vector.empty)), None)
    found.loops shouldBe Vector(Vector("Optics", "Vision"))
  }

  it should "name a general subject that lies inside another, unless it is nested there" in {
    val linked = SmallWiki(
      categories,
      Vector(SmallLink(index("Physics"), index("Biology")), SmallLink(index("Physics"), 5)),
      Vector.empty
    )
    val follow = Vector(
      link(Direction.Follow, "Physics", "Biology"),
      link(Direction.Follow, "Physics", "Kyiv")
    )
    def inside(marks: Vector[Mark]) =
      Scores.of(Decider(linked.facts, book(marks, Vector.empty)), None).inside
    inside(follow) shouldBe Vector(Inside("Biology", "Physics"))
    inside(follow :+ Mark.Nested("Biology", "Physics", "made up")) shouldBe empty
  }

  "A trial" should "score the rulebook without the entry and with it, there already or not" in {
    val entry = Entry.OfMark(link(Direction.Follow, "Root", "Physics"))
    val without = Decider(facts, book(marks, Vector.empty))
    val withEntry = without.withEntry(entry)
    val expected = Trial(
      Scores.of(without, Some(vote)),
      Scores.of(withEntry, Some(vote)),
      Verdict.of(entry, Scores.of(without, Some(vote)), Scores.of(withEntry, Some(vote)))
    )
    Trial.of(without, entry, Some(vote)) shouldBe expected
    Trial.of(withEntry, entry, Some(vote)) shouldBe expected
    // The root comes to Physics and Optics too: 6 and 5 of 14.
    expected.before.reachCertain.root shouldBe 6.0 / 14
    expected.after.reachCertain.root shouldBe 11.0 / 14
  }

  "The scores" should "count a topic's lists as its list does, its inside and outside lines among them" in {
    val sport = Property.parse("P641").get
    val made = FiledGraph(
      "en.example",
      VoteWikis.Day,
      Vector("Topic", "Sure", "Open", "Beside").map(Filed(_, None)),
      Vector("Topic" -> "Sure", "Topic" -> "Open"),
      Vector(
        FiledArticle(None, Vector("Sure")),
        FiledArticle(Some(1), Vector("Sure")),
        FiledArticle(Some(2), Vector("Open")),
        FiledArticle(Some(3), Vector("Open")),
        FiledArticle(Some(2), Vector("Beside")),
        FiledArticle(Some(3), Vector("Beside")),
        FiledArticle(None, Vector("Open"))
      )
    )
    // Item 1 is outside, item 2 inside, and item 3 both.
    val builder =
      Statements.builder("en.example", VoteWikis.Day, Vector(Wanted(sport, Scope.Whole)))
    Vector(1 -> 20, 2 -> 10, 3 -> 10, 3 -> 20).foreach { (item, value) =>
      builder.add(sport, ItemId(item), ItemId(value))
    }
    def line(value: Long) = Vector(Statement(sport, ItemId(value), false, "made up"))
    val file = TopicFile("Topic", Vector.empty, line(10), line(20), Vector.empty)
    val held = book(Vector(link(Direction.Follow, "Topic", "Sure")), Vector(file))
      .copy(subjects = Vector("Topic"), main = Vector("Topic"), foreign = Vector.empty)
    val facts = Facts(made.graph, builder.result())
    val decider = Decider(facts, held)
    val topic = Scores.of(decider, None).perTopic.head
    val node = made.node("Topic")
    val list = TopicList.of(
      made.graph,
      facts.statements,
      decider.topic(node),
      node,
      decider.book.topics.get(node)
    )
    // Certain: the first and both of item 2; possible: both of item 3 and the last too.
    (topic.certain, topic.possible) shouldBe ((3, 6))
    topic.certain shouldBe list.summary.certain
    topic.possible shouldBe list.summary.certain + list.summary.undecided
  }
