package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Property.Occupation
import ua.org.wikimedia.mediawiki4s.dumps.categories.ArticleNode

class JudgesSpec extends AnyFlatSpec with Matchers:

  private val Chemistry = 1L
  private val Physics = 2L

  // Ten articles: 0 to 2 are chemists' (the field is the subject itself), 3 to 5 physicists', and
  // of 6 to 9 Wikidata says nothing.
  private val wiki = MadeSubjects(
    Vector("Chemistry" -> Some(Chemistry), "Physics" -> Some(Physics)),
    (100L to 109L).toVector,
    Vector(100L, 101L, 102L).map(MadeStatement(Occupation, _, Chemistry)) ++
      Vector(103L, 104L, 105L).map(MadeStatement(Occupation, _, Physics)),
    Set.empty
  )
  private val typed = wiki.typed(Vector.empty, Vector.empty)

  private def of(numbers: Int*): ArticleSet =
    ArticleSet.where(wiki.articles.size)(article => numbers.contains(article.value))

  private def ofTopic(judged: ArticleSet, belonging: ArticleSet, wrong: ArticleSet) =
    val categories = Vote.CategoryCounts(IArray.empty[Byte], IArray.empty[Byte])
    Vote.OfTopic(2, judged, belonging, wrong, categories, Vector.empty)

  // For chemistry: 0 belongs, 1 is clearly wrong and of 2 the trees differ; of the physicists' 3
  // belongs and 4 is wrong; 5 has no vote; 6 belongs, 7 is wrong, 8 differs and 9 has no vote.
  private val subjects = Vector(wiki.node("Chemistry"), wiki.node("Physics"))
  private val vote = Vote(
    subjects,
    Vector(
      ofTopic(of(0, 1, 2, 3, 4, 6, 7, 8), of(0, 3, 6), of(1, 4, 7)),
      ofTopic(of(), of(), of())
    ),
    Vector(
      Vote.Reference("de.example", of(1, 2, 7), Set(0)),
      Vote.Reference("fr.example", of(1, 7, 8), Set(0)),
      Vote.Reference("pl.example", of(1, 7), Set(1))
    )
  )

  private val judges = Judges.of(Some(vote), Some(typed), 1)
  private val chemistry = 0
  private val physics = 1

  "The joined judges" should "take Wikidata's word, and the vote where it is silent" in {
    val joined = judges.of(Judge.Joined, chemistry).get
    joined.judged shouldBe of(0, 1, 2, 3, 4, 5, 6, 7, 8)
    joined.belonging shouldBe of(0, 1, 2, 6)
    // Out by Wikidata, or silent there and clearly wrong by the vote.
    joined.wrong shouldBe of(3, 4, 5, 7)
  }

  they should "be kept apart too" in {
    judges.of(Judge.Wikidata, chemistry) shouldBe
      Some(Judgement(of(0, 1, 2, 3, 4, 5), of(0, 1, 2), of(3, 4, 5)))
    judges.of(Judge.Wikis, chemistry) shouldBe
      Some(Judgement(vote.judgedOf(0), vote.belongingOf(0), vote.wrongOf(0)))
    // Where only one of them speaks of a topic, it is the judge.
    judges.of(Judge.Wikis, physics) shouldBe None
    judges.of(Judge.Joined, physics) shouldBe judges.of(Judge.Wikidata, physics)
  }

  they should "say why an article is clearly wrong" in {
    // 3 is a physicist; of 7 Wikidata says nothing, and pl.example has no voice for chemistry.
    judges.whyWrong(chemistry, ArticleNode(3)) match
      case Some(WhyWrong.Elsewhere(other, why)) =>
        (other, why.text(_.text)) shouldBe ((wiki.node("Physics"), "occupation: Q2"))
      case other => fail(other.toString)
    judges.whyWrong(chemistry, ArticleNode(7)) shouldBe
      Some(WhyWrong.Nowhere(Vector("de.example", "fr.example")))
    // Clearly wrong by the wikis, and in by Wikidata, whose word counts.
    judges.whyWrong(chemistry, ArticleNode(1)) shouldBe None
    judges.whyWrong(chemistry, ArticleNode(8)) shouldBe None
  }

  they should "count what the two contradict each other in, with both reasons" in {
    judges.contradictedOf(chemistry) shouldBe Some(of(1, 3))
    judges.contradicted(chemistry) shouldBe 2
    judges.contradicted(physics) shouldBe 0
    def both(at: Int): (String, String) =
      judges.contradiction(chemistry, ArticleNode(at)) match
        case Some(found) =>
          val wikidata = found.wikidata match
            case Said.In(why)     => s"in, ${why.text(_.text)}"
            case Said.Out(_, why) => s"out, ${why.text(_.text)}"
            case Said.Silent      => "silent"
          (wikidata, found.wikis.text)
        case None => ("", "")
    both(1) shouldBe ((
      "in, occupation: Q1",
      "none of the reference wikis that have it has it there"
    ))
    both(3) shouldBe ((
      "out, occupation: Q2",
      "most of the reference wikis that have it have it there"
    ))
    both(2) shouldBe (("", ""))
  }

  they should "judge a topic by 100 of its articles, of which one is in, or more" in {
    Judges.Fewest shouldBe 100
    Judges.of(Some(vote), Some(typed)).of(Judge.Joined, chemistry) shouldBe None
    Judges.of(Some(vote), Some(typed), 9).of(Judge.Joined, chemistry) should not be None
    Judges.of(Some(vote), Some(typed), 10).of(Judge.Joined, chemistry) shouldBe None
    val none =
      Vote(
        subjects,
        Vector(ofTopic(of(0, 1), of(), of(0, 1)), ofTopic(of(), of(), of())),
        Vector.empty
      )
    Judges.of(Some(none), None, 1).of(Judge.Joined, chemistry) shouldBe None
  }

  they should "be one of the two, or none, when the other is not there" in {
    val wikis = Judges.of(Some(vote), None, 1)
    wikis.of(Judge.Joined, chemistry) shouldBe wikis.of(Judge.Wikis, chemistry)
    wikis.of(Judge.Wikidata, chemistry) shouldBe None
    wikis.contradicted(chemistry) shouldBe 0
    wikis.contradictedOf(chemistry) shouldBe None
    Judges.of(None, Some(typed), 1).of(Judge.Joined, chemistry) shouldBe
      judges.of(Judge.Wikidata, chemistry)
    Judges.of(None, None).of(Judge.Joined, chemistry) shouldBe None
  }

  they should "be refused when they are of other topics, or of the same in another order" in {
    val turned = Vote(subjects.reverse, vote.topics.reverse, Vector.empty)
    an[IllegalArgumentException] should be thrownBy Judges.of(Some(turned), Some(typed), 1)
    val fewer = Vote(subjects.take(1), vote.topics.take(1), Vector.empty)
    an[IllegalArgumentException] should be thrownBy Judges.of(Some(fewer), Some(typed), 1)
  }
