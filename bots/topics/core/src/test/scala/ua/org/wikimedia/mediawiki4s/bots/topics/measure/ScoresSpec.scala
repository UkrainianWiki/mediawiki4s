package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.*
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Facts, Property, Scope, Statements, Wanted}
import ua.org.wikimedia.mediawiki4s.bots.topics.list.TopicList
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.bots.topics.{SmallCategory, SmallLink, SmallWiki}
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class ScoresSpec extends AnyFlatSpec with Matchers:

  private val Precision = 0.000001

  // The articles by number: Physics 0 and 1, Optics 2 to 4, Vision 5 and 6, Biology 7 to 10,
  // Kyiv 11, Apart 12 and 13.
  private val categories = Vector(
    SmallCategory(CategoryName("Root"), None, 0),
    SmallCategory(CategoryName("Physics"), None, 2),
    SmallCategory(CategoryName("Optics"), None, 3),
    SmallCategory(CategoryName("Vision"), None, 2),
    SmallCategory(CategoryName("Biology"), None, 4),
    SmallCategory(CategoryName("Kyiv"), None, 1),
    SmallCategory(CategoryName("Apart"), None, 2)
  )
  private val Articles = 14

  private def index(title: String): Int = categories.indexWhere(_.name == CategoryName(title))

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
    Mark.Link(direction, CategoryName(parent), CategoryName(child), "made up")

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
      WikiFile("en.example", "Category", CategoryName("Root"), Vector.empty, None),
      Vector.empty,
      marks,
      topics,
      Vector("Physics", "Biology", "Kyiv").map(CategoryName(_)),
      Vector("Physics", "Biology").map(CategoryName(_)),
      Vector(
        ForeignPair(CategoryName("Physics"), CategoryName("Vision")),
        ForeignPair(CategoryName("Physics"), CategoryName("Biology"))
      ),
      Vector.empty,
      Set(CategoryName("Kyiv")),
      None,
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

  private val voting = Vector("Physics", "Biology", "Kyiv").map(wiki.node)

  // 6 neither belongs to Physics nor is clearly wrong for it.
  private val vote = Vote(
    voting,
    Vector(
      topicVote(2, of(0, 1, 2, 5, 6, 7), of(0, 2, 5), of(1, 7)),
      topicVote(2, of(0, 5, 7, 8, 9, 10), of(0, 7, 8), of(5)),
      topicVote(1, of(), of(), of())
    ),
    Vector.empty
  )

  private val judges = Judges.of(Some(vote), None, 1)
  private val none = Judges.of(None, None)

  private val scores = Scores.of(Decider(facts, book(marks, Vector.empty)), judges)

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
    (physics.judgedByWikis, physics.judgedByWikidata) shouldBe ((3, 0))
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
    val without = Scores.of(Decider(facts, book(marks, Vector.empty)), none)
    without.all shouldBe None
    without.perTopic.map(_.voted) shouldBe Vector(None, None, None)
    without.perTopic.map(_.certain) shouldBe Vector(5, 6, 1)
  }

  it should "take no judges of as many other topics, or of the same in another order" in {
    val decider = Decider(facts, book(marks, Vector.empty))
    def of(subjects: String*): Judges =
      val nodes = subjects.toVector.map(wiki.node)
      Judges.of(Some(Vote(nodes, vote.topics, vote.references)), None, 1)
    Scores.of(decider, of("Physics", "Biology", "Kyiv")) shouldBe scores
    an[IllegalArgumentException] should be thrownBy
      Scores.of(decider, of("Biology", "Physics", "Kyiv"))
    an[IllegalArgumentException] should be thrownBy
      Scores.of(decider, of("Physics", "Biology", "Apart"))
  }

  it should "judge no topic that nothing belongs to, and give 0 for one with nothing judged" in {
    val nothing = Vote(
      voting,
      Vector(
        topicVote(2, of(0), of(), of(0)),
        topicVote(2, of(12), of(12), of()),
        topicVote(2, of(11), of(11), of())
      ),
      Vector.empty
    )
    val found = Scores
      .of(Decider(facts, book(marks, Vector.empty)), Judges.of(Some(nothing), None, 1))
      .perTopic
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
    val found = Scores.of(Decider(facts, book(looped, Vector.empty)), none)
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
      Scores.of(Decider(linked.facts, book(marks, Vector.empty)), none).inside
    inside(follow) shouldBe Vector(Inside("Biology", "Physics"))
    inside(
      follow :+ Mark.Nested(CategoryName("Biology"), CategoryName("Physics"), "made up")
    ) shouldBe empty
  }

  it should "measure each topic by Wikidata too, and by the two judges together" in {
    val wiki = MadeSubjects(
      Vector("Physics" -> Some(1), "Biology" -> Some(2)),
      Vector(100L, 101L, 102L, 103L),
      Vector(100L -> 1L, 101L -> 2L, 102L -> 1L).map((item, field) =>
        MadeStatement(Property.FieldOfWork, item, field)
      ),
      Set.empty
    )
    def set(numbers: Int*) = ArticleSet.where(4)(article => numbers.contains(article.value))
    // The wikis have the second under physics too, of which Wikidata says biology, and the fourth.
    val vote = Vote(
      Vector(wiki.node("Physics"), wiki.node("Biology")),
      Vector(
        topicVote(2, set(0, 1, 3), set(0, 1, 3), set()),
        topicVote(2, set(0, 1, 3), set(1), set(0, 3))
      ),
      Vector.empty
    )
    val both = Judges.of(Some(vote), Some(wiki.typed(Vector.empty, Vector.empty)), 1)
    val certain = set(0, 1)
    def voted(judge: Judge) = both.of(judge, 0).map(Voted.of(certain, certain, _)).get
    voted(Judge.Wikis).right shouldBe 1.0
    voted(Judge.Wikidata).right shouldBe 0.5
    voted(Judge.Joined).right shouldBe 0.5
    voted(Judge.Joined).wrongCertain shouldBe 0.5
    // 0, 2 and 3 are in.
    voted(Judge.Joined).found shouldBe 1.0 / 3
    val lists = Scores.of(
      Decider(
        wiki.facts,
        book(Vector.empty, Vector.empty)
          .copy(
            subjects = Vector("Physics", "Biology").map(CategoryName(_)),
            foreign = Vector.empty
          )
      ),
      both
    )
    lists.perTopic.map(_.contradicted) shouldBe Vector(1, 0)
    lists.perTopic.flatMap(topic => Vector(topic.voted, topic.wikidata, topic.wikis).flatten) should
      have size 6
  }

  "A trial" should "score the rulebook without the entry and with it, there already or not" in {
    val entry = Entry.OfMark(link(Direction.Follow, "Root", "Physics"))
    val without = Decider(facts, book(marks, Vector.empty))
    val withEntry = without.withEntry(entry)
    val expected = Trial(
      Scores.of(without, judges),
      Scores.of(withEntry, judges),
      Verdict.of(entry, Scores.of(without, judges), Scores.of(withEntry, judges)),
      0
    )
    Trial.of(without, entry, judges) shouldBe expected
    Trial.of(withEntry, entry, judges) shouldBe expected
    // The root comes to Physics and Optics too: 6 and 5 of 14.
    expected.before.reachCertain.root shouldBe 6.0 / 14
    expected.after.reachCertain.root shouldBe 11.0 / 14
  }

  it should "leave out of the judges' answers what is behind a link to discuss, on both sides" in {
    val entry =
      Entry.OfMark(Mark.Discuss(CategoryName("Physics"), CategoryName("Optics"), "is it physics?"))
    val decider = Decider(facts, book(marks, Vector.empty))
    val tried = Trial.of(decider, entry, judges)
    val before = tried.before.perTopic(0)
    val after = tried.after.perTopic(0)
    // Optics' 2 to 4 and Vision's 5 and 6; of 0, 1 and 7, still judged, 0 belongs.
    (before.leftOut, after.leftOut) shouldBe ((5, 5))
    (before.certain, after.certain) shouldBe ((5, 2))
    before.voted shouldBe after.voted
    after.voted.map(voted => (voted.right, voted.found, voted.kept)) shouldBe
      Some((0.5, 1.0, 1.0))
    (before.judged, after.judged, before.wrong, after.wrong) shouldBe ((2, 2, 1, 1))
    // Another subject keeps all of its own.
    tried.after.perTopic(1) shouldBe Scores.of(decider, judges).perTopic(1)
    tried.verdict shouldBe Verdict.ToDiscuss
    // The rulebook's own numbers leave out the same.
    Scores.of(decider.withEntry(entry), judges).perTopic(0) shouldBe after
    // An entry of something else is tried without them too.
    val other = Entry.OfMark(link(Direction.Follow, "Root", "Physics"))
    val beside = Trial.of(decider.withEntry(entry), other, judges)
    (beside.before.perTopic(0), beside.after.perTopic(0)) shouldBe ((after, after))
  }

  it should "not count as missed what a link to discuss alone keeps from being certain" in {
    // Everything of Optics is undecided over another link too, so it is in the list still.
    val asked = Mark.Discuss(CategoryName("Physics"), CategoryName("Optics"), "is it physics?")
    val made = MadeGraph(
      Vector("Physics", "Optics", "Light"),
      Vector("Physics" -> "Optics", "Physics" -> "Light", "Light" -> "Optics"),
      MadeGraph.in(3, "Optics") ++ MadeGraph.in(1, "Physics")
    )
    val says = MadeJudges.of(
      4,
      Vector(made.node("Physics") -> MadeJudgement(Set(0, 1, 3), Set.empty, Set.empty))
    )
    val own = book(Vector(asked), Vector.empty).copy(
      subjects = Vector(CategoryName("Physics")),
      main = Vector.empty,
      foreign = Vector.empty,
      local = Set.empty
    )
    val nothing = Statements.builder("en.example", made.graph.date, Vector.empty).result()
    val score = Scores.of(Decider(Facts(made.graph, nothing), own), says)
    // One of the three is not judged at all.
    (score.perTopic(0).leftOut, score.leftOutJudged) shouldBe ((3, 2))
    score.perTopic(0).voted.map(_.found) shouldBe Some(1.0)
  }

  "The scores" should "judge no topic all of whose own is to be discussed" in {
    val asked = Vector(Mark.Discuss(CategoryName("Physics"), CategoryName("Optics"), "a question"))
    val only = Vote(
      voting,
      Vector(
        topicVote(2, of(0, 2), of(2), of(0)),
        topicVote(1, of(), of(), of()),
        topicVote(1, of(), of(), of())
      ),
      Vector.empty
    )
    val scores = Scores.of(
      Decider(facts, book(asked, Vector.empty)),
      Judges.of(Some(only), None, 1)
    )
    (scores.perTopic(0).voted, scores.perTopic(0).leftOut) shouldBe ((None, 5))
  }

  it should "count a topic's lists as its list does, its inside and outside lines among them" in {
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
    val file =
      TopicFile(CategoryName("Topic"), Vector.empty, line(10), line(20), Vector.empty, None, None)
    val held = book(Vector(link(Direction.Follow, "Topic", "Sure")), Vector(file))
      .copy(
        subjects = Vector(CategoryName("Topic")),
        main = Vector(CategoryName("Topic")),
        foreign = Vector.empty
      )
    val facts = Facts(made.graph, builder.result())
    val decider = Decider(facts, held)
    val topic = Scores.of(decider, none).perTopic.head
    val node = made.node("Topic")
    val list = TopicList.of(
      made.graph,
      facts.statements,
      decider.topic(node),
      node,
      decider.book.topics.get(node),
      None
    )
    // Certain: the first and both of item 2; possible: both of item 3 and the last too.
    (topic.certain, topic.possible) shouldBe ((3, 6))
    topic.certain shouldBe list.summary.certain
    topic.possible shouldBe list.summary.certain + list.summary.undecided
  }
