package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark, Percent}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{Direction, Rule}
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class VerdictSpec extends AnyFlatSpec with Matchers:

  private def rule(direction: Direction): Entry =
    Entry.OfRule(Rule("made-up", direction, "made up", Vector.empty, ""))

  private val follow = rule(Direction.Follow)
  private val stop = rule(Direction.Stop)

  private val Physics = CategoryNode(1)
  private val Mathematics = CategoryNode(2)

  // Kyiv, the last, is the only local one.
  private val names =
    Vector("Physics", "Mathematics", "Biology", "Music", "Football", "Chess", "Kyiv")
  private val Kyiv = 6

  private val topics = names.zipWithIndex.map { (title, at) =>
    val voted = Voted(0.8, 0.5, 0.6, 0.9, 0.02, 0.4)
    TopicScore(
      CategoryNode(at + 1),
      title,
      at == Kyiv,
      10,
      20,
      8,
      100,
      Some(voted),
      None,
      None,
      8,
      8,
      0,
      0
    )
  }

  private def pair(share: Double) = PairOverlap(Physics, Mathematics, 1, share, 0.01)

  private def overlap(ofAll: Double, share: Double) =
    OverlapResult(0.85, ofAll, share, Vector(pair(share)))

  private val before = Scores(
    settled = 0.7,
    contested = 0.01,
    reachCertain = Reach(0.10, Some(0.50)),
    reachPossible = Reach(0.90, Some(0.95)),
    overlapCertain = overlap(0.04, 0.005),
    overlapPossible = overlap(0.80, 0.60),
    loops = Vector(Vector("Awards", "Orders", "Prizes")),
    inside = Vector(Inside("Birds", "Biology")),
    leaks = 3,
    perTopic = topics
  )

  /** `scores` with the vote's numbers of each general topic changed by `change`, given its place.
    */
  private def voted(scores: Scores)(change: (Voted, Int) => Voted): Scores =
    scores.copy(perTopic = scores.perTopic.zipWithIndex.map { (topic, at) =>
      if topic.local then topic else topic.copy(voted = topic.voted.map(change(_, at)))
    })

  private def risen(by: Double): Scores = before.copy(reachCertain = Reach(0.10, Some(0.50 + by)))

  private val better = risen(0.02)

  private def refusal(after: Scores): String = Verdict.of(follow, before, after) match
    case refused: Verdict.Refuse => refused.why
    case other                   => fail(s"not refused: ${other.toString}")

  private def left(verdict: Verdict): String = verdict match
    case left: Verdict.LeaveOut => left.why
    case other                  => fail(s"not left out: ${other.toString}")

  private def rejection(verdict: Verdict): String = verdict match
    case rejected: Verdict.Reject => rejected.why
    case other                    => fail(s"not rejected: ${other.toString}")

  private def acceptance(verdict: Verdict): Option[String] = verdict match
    case accepted: Verdict.Accept => accepted.note
    case other                    => fail(s"not accepted: ${other.toString}")

  "A follow entry" should "be refused when it adds a loop, which is named" in {
    refusal(better.copy(loops = before.loops :+ Vector("Optics", "Vision"))) should
      include("Optics, Vision")
    // A loop that takes in another category is a new one.
    refusal(better.copy(loops = Vector(Vector("Awards", "Medals", "Orders", "Prizes")))) should
      include("Awards, Medals, Orders, Prizes")
  }

  it should "not be refused for a loop that was there, or for a part of it" in {
    acceptance(Verdict.of(follow, before, better)) shouldBe None
    acceptance(
      Verdict.of(follow, before, better.copy(loops = Vector(Vector("Awards", "Orders"))))
    ) shouldBe None
  }

  it should "be refused when it puts a subject inside another" in {
    refusal(better.copy(inside = before.inside :+ Inside("Music", "Physics"))) should
      include("Music lies inside Physics")
  }

  it should "be refused when a pair goes above its ceiling, or further above it by over a point" in {
    def sharing(share: Double) = better.copy(overlapCertain = overlap(0.04, share))
    refusal(sharing(0.012)) should include("Physics and Mathematics")
    acceptance(Verdict.of(follow, before, sharing(0.009))) shouldBe None
    val above = before.copy(overlapCertain = overlap(0.04, 0.10))
    Verdict.of(follow, above, sharing(0.108)) shouldBe a[Verdict.Accept]
    Verdict.of(follow, above, sharing(0.112)) shouldBe a[Verdict.Refuse]
  }

  it should "be accepted when certain reach rises, from the root or from a main subject" in {
    acceptance(Verdict.of(follow, before, risen(0.0002))) shouldBe None
    // Right may fall a little: what is said is that it does not clearly fall.
    Verdict.of(follow, before, risen(0.0002)) match
      case Verdict.Accept(reason, _, _) =>
        reason shouldBe "certain reach rises and right does not clearly fall"
      case other => fail(other.toString)
    val root = before.copy(reachCertain = Reach(0.1002, Some(0.50)))
    acceptance(Verdict.of(follow, before, root)) shouldBe None
    left(Verdict.of(follow, before, risen(0.00005))) should startWith(
      "certain reach does not rise by over 0.01 points"
    )
  }

  it should "be left out when right falls, over the topics and not in one alone" in {
    left(Verdict.of(follow, before, voted(better)((v, _) => v.copy(right = v.right - 0.01)))) should
      include("right falls")
    val mixed = voted(better) { (v, at) =>
      v.copy(right = v.right + (if at == 0 then -0.03 else 0.01))
    }
    acceptance(Verdict.of(follow, before, mixed)) shouldBe None
  }

  it should "be rejected when certain reach falls, or the score does" in {
    rejection(Verdict.of(follow, before, risen(-0.02))) should include("certain reach falls")
    val worse = voted(better)((v, _) => v.copy(score = v.score - 0.01))
    rejection(Verdict.of(follow, before, worse)) should include("the score falls")
  }

  it should "not be judged by a change of the vote's numbers under 0.002" in {
    def all(by: Double) = voted(better) { (v, _) =>
      v.copy(right = v.right - by, score = v.score - by, wrongCertain = v.wrongCertain + by)
    }
    acceptance(Verdict.of(follow, before, all(0.0015))) shouldBe None
    rejection(Verdict.of(follow, before, all(0.0025))) should startWith("the score falls")
    val wrong = voted(better)((v, _) => v.copy(wrongCertain = v.wrongCertain + 0.0025))
    left(Verdict.of(follow, before, wrong)) should startWith("more of the certain")
  }

  /** The score changed by `even` for every other general topic from the first, by `odd` for the
    * others.
    */
  private def halves(scores: Scores, even: Double, odd: Double): Scores =
    voted(scores)((v, at) => v.copy(score = v.score + (if at % 2 == 0 then even else odd)))

  it should "be left out when it helps one half of the topics and harms the other" in {
    left(Verdict.of(follow, before, halves(better, 0.02, -0.003))) should include("one half")
    left(Verdict.of(follow, before, halves(better, -0.003, 0.02))) should include("one half")
    acceptance(Verdict.of(follow, before, halves(better, 0.02, -0.0015))) shouldBe None
    acceptance(Verdict.of(follow, before, halves(better, 0.02, 0.003))) shouldBe None
  }

  it should "be left out with its numbers when nothing changes" in {
    val why = left(Verdict.of(follow, before, before))
    why should include("certain reach from the root 10.00% (0.00)")
    why should include("score 0.600 (0.0000, 0.0000 to 0.0000)")
    why should include("judged by 6 general topics")
    why should include("no general topic falls")
    why should include("0 of 7 topics changed")
  }

  it should "rest on reach and overlap without a vote, and say so" in {
    val unvoted = before.copy(perTopic = topics.map(_.copy(voted = None)))
    acceptance(
      Verdict.of(follow, unvoted, unvoted.copy(reachCertain = better.reachCertain))
    ) shouldBe Some("no general topic is judged: this rests on reach and overlap alone")
  }

  it should "rest on reach and overlap when only local topics are judged" in {
    def unvoted(scores: Scores) = scores.copy(perTopic =
      scores.perTopic.map(topic => if topic.local then topic else topic.copy(voted = None))
    )
    acceptance(Verdict.of(follow, unvoted(before), unvoted(better))).get should
      startWith("no general topic is judged")
  }

  it should "be judged by the general topics, the local ones only told" in {
    val local = better.copy(perTopic = topics.map { topic =>
      if topic.local then topic.copy(voted = topic.voted.map(_.copy(score = 0.3))) else topic
    })
    val verdict = Verdict.of(follow, before, local)
    acceptance(verdict) shouldBe None
    verdict.why should include(
      "local topics, not judging: right 0.800 (0.0000), score 0.300 (-0.3000)"
    )
    verdict.why should include(
      "the local topic that falls most, Kyiv: right changes by 0.0000, score by -0.3000"
    )
    verdict.why should include("1 of 7 topics changed")
  }

  it should "be accepted with a warning when right or score of one general topic falls by over 0.05" in {
    def one(by: Double, rest: Double) = voted(better) { (v, at) =>
      v.copy(right = v.right + (if at == 2 then -by else rest))
    }
    acceptance(Verdict.of(follow, before, one(0.06, 0.02))) shouldBe
      Some("warning: Biology: right changes by -0.0600, score by 0.0000")
    acceptance(Verdict.of(follow, before, one(0.04, 0.02))) shouldBe None
    Verdict.of(follow, before, one(0.04, 0.02)).why should
      include(
        "the general topic that falls most, Biology: right changes by -0.0400, score by 0.0000"
      )
    val score =
      voted(better)((v, at) => v.copy(score = v.score + (if at == 2 then -0.06 else 0.05)))
    acceptance(Verdict.of(follow, before, score)) shouldBe
      Some("warning: Biology: right changes by 0.0000, score by -0.0600")
  }

  it should "be warned of beside the other verdicts too" in {
    // Biology's right falls by over 0.05 in each, and the mean's does not.
    def harmed(scores: Scores) =
      voted(scores)((v, at) => v.copy(right = v.right + (if at == 2 then -0.06 else 0.02)))
    def falling(scores: Scores) = voted(scores)((v, _) => v.copy(score = v.score - 0.01))
    val warned = Some("warning: Biology: right changes by -0.0600, score by 0.0000")
    val out = Verdict.of(follow, before, harmed(before))
    left(out) should startWith("certain reach does not rise by over 0.01 points")
    out.note shouldBe warned
    val half = Verdict.of(follow, before, harmed(halves(better, 0.02, -0.003)))
    left(half) should include("one half")
    half.note shouldBe Some("warning: Biology: right changes by -0.0600, score by +0.0200")
    val cost = Verdict.of(stop, before, harmed(cut(0.011, 0.0)))
    left(cost) should include("reach loses")
    cost.note shouldBe warned
    val score = Verdict.of(follow, before, harmed(falling(better)))
    rejection(score) should include("the score falls")
    score.note shouldBe Some("warning: Biology: right changes by -0.0600, score by -0.0100")
    val reach = Verdict.of(follow, before, harmed(risen(-0.02)))
    rejection(reach) should include("certain reach falls")
    reach.note shouldBe warned
    val overlaps = before.copy(overlapPossible = overlap(0.81, 0.61))
    val rises = Verdict.of(stop, before, harmed(overlaps))
    rejection(rises) should include("possible overlap rises")
    rises.note shouldBe warned
    // Without a fall there is nothing to warn of.
    Verdict.of(follow, before, before).note shouldBe None
  }

  it should "count the change of right only where certain articles are judged on both sides" in {
    // Physics had none judged, and so right 0, before.
    val none = voted(before)((v, at) => if at == 0 then v.copy(right = 0.0) else v)
    val start = none.copy(perTopic = none.perTopic.updated(0, none.perTopic.head.copy(judged = 0)))
    val after = voted(better)((v, at) => if at == 0 then v else v.copy(right = v.right - 0.01))
    val why = left(Verdict.of(follow, start, after))
    why should startWith("right falls")
    why should include(
      "right 0.790 (-0.0100, -0.0100 to -0.0100; 1 topic without judged articles left out)"
    )
  }

  it should "tell right of the local topics only where certain articles are judged on both sides" in {
    // Chess is a local one here, and had none judged, and so right 0, before or after.
    def locals(scores: Scores, chess: Double, judged: Int) =
      scores.copy(perTopic = scores.perTopic.map { topic =>
        if topic.title != "Chess" then topic
        else
          val voted = topic.voted.map(_.copy(right = chess))
          topic.copy(local = true, judged = judged, voted = voted)
      })
    val told = "local topics, not judging: right 0.800 (0.0000; 1 topic without judged articles " +
      "left out), score 0.600 (0.0000)"
    val (none, some) = (locals(before, 0.0, 0), locals(better, 0.4, 2))
    Verdict.of(follow, none, some).why should include(told)
    Verdict.of(follow, some, none).why should include(told)
  }

  it should "be left out when it brings what is clearly wrong" in {
    val all = voted(better)((v, _) => v.copy(wrongCertain = v.wrongCertain + 0.01))
    left(Verdict.of(follow, before, all)) should startWith("more of the certain is clearly wrong")
    def one(by: Double) = voted(better) { (v, at) =>
      if at == 3 then v.copy(wrongCertain = v.wrongCertain + by) else v
    }
    left(Verdict.of(follow, before, one(0.06))) should startWith(
      "brings clearly wrong articles to Music"
    )
    acceptance(Verdict.of(follow, before, one(0.04))) shouldBe None
  }

  private def settling(scores: Scores, by: Double) = scores.copy(settled = scores.settled + by)

  it should "be accepted when it only settles links, a tenth of a point or more" in {
    acceptance(Verdict.of(follow, before, settling(before, 0.0011))) shouldBe
      Some("settles links only")
    Verdict.of(follow, before, settling(before, 0.0011)).reason shouldBe
      "more links are settled and no harm over the limits is seen"
    left(Verdict.of(follow, before, settling(before, 0.0009))) should startWith(
      "certain reach does not rise by over 0.01 points"
    )
    val harms = voted(settling(before, 0.02))((v, _) => v.copy(right = v.right - 0.01))
    left(Verdict.of(follow, before, harms)) should startWith("right falls")
  }

  it should "have no interval with fewer than five judged topics, and say so" in {
    def four(scores: Scores) = scores.copy(perTopic = scores.perTopic.take(4))
    val verdict = Verdict.of(follow, four(before), four(better))
    acceptance(verdict) shouldBe Some("only 4 general topics are judged: too few for an interval")
    verdict.why should include("score 0.600 (0.0000)")
  }

  it should "tell what each judge says alone, when there are two" in {
    def judged(scores: Scores, by: Double) = scores.copy(perTopic = scores.perTopic.map { topic =>
      val wikis = topic.voted.map(v => v.copy(score = 0.3 + by))
      topic.copy(wikidata = topic.voted.map(_.copy(right = 0.9)), wikis = wikis)
    })
    val why = Verdict.of(follow, judged(before, 0.0), judged(better, 0.01)).why
    why should include(
      "by Wikidata alone, 6 general topics: right 0.900 (0.0000), found 0.500 (0.0000), " +
        "score 0.600 (0.0000), kept 0.900 (0.0000), clearly wrong of the certain 0.020 (0.0000)"
    )
    why should include("by the wikis alone, 6 general topics: right 0.800 (0.0000)")
    why should include("score 0.310 (+0.0100)")
    Verdict.of(follow, before, better).why should not include "alone"
  }

  it should "tell right by each judge alone only where it judges certain articles on both sides" in {
    // Of the certain articles of Physics Wikidata judged none before, and the wikis some.
    def judged(scores: Scores, physics: Double, count: Int) =
      scores.copy(perTopic = scores.perTopic.map { topic =>
        if topic.title != "Physics" then topic.copy(wikidata = topic.voted, wikis = topic.voted)
        else
          val wikidata = topic.voted.map(_.copy(right = physics))
          topic.copy(wikidata = wikidata, wikis = topic.voted, judgedByWikidata = count)
      })
    val why = Verdict.of(follow, judged(before, 0.0, 0), judged(better, 0.2, 3)).why
    why should include(
      "by Wikidata alone, 6 general topics: right 0.800 (0.0000; 1 topic without judged articles " +
        "left out), found 0.500 (0.0000)"
    )
    why should include("by the wikis alone, 6 general topics: right 0.800 (0.0000), found")
  }

  it should "tell what else changes: leaks and possible overlap" in {
    val after = better.copy(leaks = 5, overlapPossible = overlap(0.82, 0.62))
    val why = Verdict.of(follow, before, after).why
    why should include("leaks 5 (+2)")
    why should include("possible overlap, of all articles 82.00% (+2.00)")
    Verdict.of(follow, before, better).why should not include "leaks"
  }

  "The checks" should "come in their order when two apply" in {
    val loop = Vector("Optics", "Vision")
    def falling(scores: Scores, by: Double) = voted(scores)((v, _) => v.copy(score = v.score - by))
    // A new loop before a fall of reach; a fall of reach or of the score before one topic's harm.
    refusal(risen(-0.02).copy(loops = before.loops :+ loop)) should startWith("a new loop")
    rejection(Verdict.of(follow, before, falling(risen(-0.02), 0.06))) should
      startWith("certain reach falls")
    rejection(Verdict.of(follow, before, falling(better, 0.06))) should startWith("the score falls")
    // One topic's harm before one half's, and that before what the entry does not bring.
    val spoiled = voted(halves(better, 0.02, -0.003)) { (v, at) =>
      if at == 1 then v.copy(wrongCertain = v.wrongCertain + 0.06) else v
    }
    left(Verdict.of(follow, before, spoiled)) should startWith(
      "brings clearly wrong articles to Mathematics"
    )
    left(Verdict.of(stop, before, halves(before, 0.02, -0.003))) should startWith(
      "it helps one half"
    )
  }

  it should "be refused between scores that do not judge the same topics" in {
    val other = before.copy(perTopic = topics.updated(1, topics(1).copy(voted = None)))
    an[IllegalArgumentException] should be thrownBy Verdict.of(follow, before, other)
  }

  /** Possible overlap 10 points lower, and reach by `root` and `subjects`. */
  private def cut(root: Double, subjects: Double): Scores = before.copy(
    reachPossible = Reach(0.90 - root, Some(0.95 - subjects)),
    overlapPossible = overlap(0.70, 0.50)
  )

  "A stop entry" should "be accepted when overlap falls and reach loses less than a tenth of it" in {
    acceptance(Verdict.of(stop, before, cut(0.009, 0.009))) shouldBe None
    left(Verdict.of(stop, before, cut(0.011, 0.0))) should include("reach loses")
    left(Verdict.of(stop, before, cut(0.0, 0.011))) should include("reach loses")
  }

  it should "be accepted when only the share of the articles that subjects hold rises" in {
    val after = cut(0.0, 0.0)
    val shrunk = after.copy(overlapPossible = after.overlapPossible.copy(shareInTwo = 0.93))
    acceptance(Verdict.of(stop, before, shrunk)) shouldBe None
  }

  it should "be left out when the articles that belong are lost, by a tenth of it or more" in {
    def losing(by: Double) = voted(cut(0.0, 0.0))((v, _) => v.copy(kept = v.kept - by))
    acceptance(Verdict.of(stop, before, losing(0.009))) shouldBe None
    left(Verdict.of(stop, before, losing(0.011))) should include("kept loses")
  }

  it should "be left out when over 5 points of one general topic's articles are lost" in {
    def cutting(by: Double) = voted(cut(0.0, 0.0).copy(overlapPossible = overlap(0.60, 0.40))) {
      (v, at) => if at == 1 then v.copy(kept = v.kept - by) else v
    }
    // A sixth of it is the mean's loss, a point, and the tenth is 2 points.
    left(Verdict.of(stop, before, cutting(0.06))) should startWith("cuts Mathematics")
    acceptance(Verdict.of(stop, before, cutting(0.04))) shouldBe None
  }

  it should "weigh every loss against the tenth, however small" in {
    val slight = before.copy(
      reachPossible = Reach(0.90 - 0.00005, Some(0.95)),
      overlapPossible = overlap(0.7996, 0.60)
    )
    left(Verdict.of(stop, before, slight)) should include("reach loses")
  }

  it should "be accepted when it only settles links, and loses nothing" in {
    acceptance(Verdict.of(stop, before, settling(before, 0.002))) shouldBe
      Some("settles links only")
    val losing = settling(before, 0.002).copy(reachPossible = Reach(0.90, Some(0.94999)))
    left(Verdict.of(stop, before, losing)) should startWith(
      "possible overlap does not fall by over 0.01 points"
    )
  }

  it should "tell what it takes of the clearly wrong, of leaks and of certain reach" in {
    val base = cut(0.0, 0.0).copy(leaks = 1, reachCertain = Reach(0.09, Some(0.50)))
    val fewer = voted(base)((v, _) => v.copy(wrongPossible = v.wrongPossible - 0.1))
    // Ten of each of the six general topics; Kyiv's are not counted.
    val after = fewer.copy(perTopic = fewer.perTopic.map(_.copy(wrong = 90)))
    val why = Verdict.of(stop, before, after).why
    why should include("clearly wrong of the possible 0.300 (-0.1000, -0.1000 to -0.1000)")
    why should include("540 such articles in the general topics' lists (-60)")
    why should include("leaks 1 (-2)")
    why should include("certain reach from the root 9.00% (-1.00)")
  }

  it should "be left out when overlap does not fall, and rejected when it rises" in {
    left(Verdict.of(stop, before, before)) should startWith(
      "possible overlap does not fall by over 0.01 points"
    )
    val slight = before.copy(overlapPossible = overlap(0.79995, 0.60))
    left(Verdict.of(stop, before, slight)) should startWith(
      "possible overlap does not fall by over 0.01 points"
    )
    val risen = before.copy(overlapPossible = overlap(0.81, 0.61))
    rejection(Verdict.of(stop, before, risen)) should include("possible overlap rises")
  }

  it should "be rejected when the score falls, and left out when it helps one half only" in {
    val worse = voted(cut(0.0, 0.0))((v, _) => v.copy(score = v.score - 0.01))
    rejection(Verdict.of(stop, before, worse)) should include("the score falls")
    left(Verdict.of(stop, before, halves(cut(0.0, 0.0), 0.02, -0.003))) should include("one half")
  }

  /** The general topics' number that `set` changes, all the same. */
  private def all(scores: Scores)(set: Voted => Voted): Scores = voted(scores)((v, _) => set(v))

  "A limit" should "hold for a loss of just a tenth of what the overlap loses" in {
    // 0.15 - 0.14 is a little under 0.01 as a Double, and 0.9 - 0.89 a little over.
    def reaching(scores: Scores, root: Double) =
      scores.copy(reachPossible = Reach(root, Some(0.95)))
    def losing(from: Double, to: Double) = Verdict.of(
      stop,
      reaching(before, from),
      reaching(before, to).copy(overlapPossible = overlap(0.70, 0.50))
    )
    left(losing(0.15, 0.14)) should include("reach loses")
    left(losing(0.90, 0.89)) should include("reach loses")
    acceptance(losing(0.15, 0.1401)) shouldBe None
    def keeping(to: Double) = Verdict.of(
      stop,
      all(before)(_.copy(kept = 0.15)),
      all(cut(0.0, 0.0))(_.copy(kept = to))
    )
    left(keeping(0.14)) should include("kept loses")
    acceptance(keeping(0.1401)) shouldBe None
  }

  it should "hold for a gain of just a hundredth of a point, which is none" in {
    def reaching(root: Double) = before.copy(reachCertain = Reach(root, Some(0.50)))
    left(Verdict.of(follow, reaching(0.06), reaching(0.0601))) should startWith(
      "certain reach does not rise by over 0.01 points"
    )
    acceptance(Verdict.of(follow, reaching(0.06), reaching(0.0602))) shouldBe None
    left(Verdict.of(follow, reaching(0.04), reaching(0.0399))) should startWith(
      "certain reach does not rise by over 0.01 points"
    )
    rejection(Verdict.of(follow, reaching(0.04), reaching(0.0398))) should include("reach falls")
    def holding(ofAll: Double) = before.copy(overlapPossible = overlap(ofAll, 0.60))
    left(Verdict.of(stop, holding(0.04), holding(0.0399))) should startWith(
      "possible overlap does not fall by over 0.01 points"
    )
    left(Verdict.of(stop, holding(0.06), holding(0.0601))) should startWith(
      "possible overlap does not fall by over 0.01 points"
    )
  }

  it should "hold for just a tenth of a point of settled links, which is enough" in {
    def settled(share: Double) = before.copy(settled = share)
    acceptance(Verdict.of(follow, settled(0.008), settled(0.009))) shouldBe
      Some("settles links only")
    left(Verdict.of(follow, settled(0.008), settled(0.0089))) should startWith(
      "certain reach does not rise by over 0.01 points"
    )
  }

  it should "hold for one topic that changes by just 5 points, which is not more" in {
    def one(scores: Scores)(set: Voted => Voted) =
      voted(scores)((v, at) => if at == 2 then set(v) else v)
    // Less overlap by 40 points, so that the mean's loss is under a tenth of it.
    val stopped = before.copy(overlapPossible = overlap(0.40, 0.20))
    acceptance(Verdict.of(stop, before, one(stopped)(_.copy(kept = 0.85)))) shouldBe None
    left(Verdict.of(stop, before, one(stopped)(_.copy(kept = 0.849)))) should startWith("cuts")
    def wrong(share: Double) =
      Verdict.of(
        follow,
        one(before)(_.copy(wrongCertain = 0.09)),
        one(better)(_.copy(wrongCertain = share))
      )
    acceptance(wrong(0.14)) shouldBe None
    left(wrong(0.141)) should startWith("brings clearly wrong articles")
    def right(share: Double) = voted(better) { (v, at) =>
      v.copy(right = if at == 2 then share else 0.82)
    }
    acceptance(Verdict.of(follow, before, right(0.75))) shouldBe None
    acceptance(Verdict.of(follow, before, right(0.749))) should not be None
  }

  it should "hold for a pair that shares just a point more, which is not more" in {
    def sharing(scores: Scores, share: Double) = scores.copy(overlapCertain = overlap(0.04, share))
    val above = sharing(before, 0.06)
    Verdict.of(follow, above, sharing(better, 0.07)) shouldBe a[Verdict.Accept]
    Verdict.of(follow, above, sharing(better, 0.071)) shouldBe a[Verdict.Refuse]
  }

  it should "hold for a half of the topics whose score falls by just 0.002" in {
    def half(odd: Double) = voted(better) { (v, at) =>
      v.copy(score = if at % 2 == 0 then 0.62 else odd)
    }
    acceptance(Verdict.of(follow, before, half(0.598))) shouldBe None
    left(Verdict.of(follow, before, half(0.5979))) should include("one half")
  }

  it should "hold for losses that are none but for a rounding" in {
    // One topic gains what another loses; as Doubles the sum is a little under 0.
    def kept(scores: Scores, first: Double, second: Double) = voted(scores) { (v, at) =>
      v.copy(kept = if at == 0 then first else if at == 1 then second else v.kept)
    }
    val (from, to) = (kept(before, 0.01, 0.1), kept(settling(before, 0.002), 0.05, 0.06))
    acceptance(Verdict.of(stop, from, to)) shouldBe Some("settles links only")
  }

  "A lock and a link" should "be judged by what they do" in {
    val lock = Entry.OfMark(Mark.Lock(CategoryName("Vague"), "made up"))
    acceptance(Verdict.of(lock, before, cut(0.0, 0.0))) shouldBe None
    def link(direction: Direction) =
      Entry.OfMark(Mark.Link(direction, CategoryName("Physics"), CategoryName("Optics"), "made up"))
    acceptance(Verdict.of(link(Direction.Stop), before, cut(0.0, 0.0))) shouldBe None
    left(Verdict.of(link(Direction.Follow), before, cut(0.0, 0.0))) should include("certain reach")
    acceptance(Verdict.of(link(Direction.Follow), before, better)) shouldBe None
  }

  "A link to discuss" should "have no verdict, whatever the numbers say" in {
    val entry =
      Entry.OfMark(Mark.Discuss(CategoryName("Physics"), CategoryName("Optics"), "is it physics?"))
    Vector(better, risen(-0.02), cut(0.0, 0.0), before).map(Verdict.of(entry, before, _)) shouldBe
      Vector.fill(4)(Verdict.ToDiscuss)
    Verdict.ToDiscuss.why should include("a question of scope")
  }

  "A share or a nested line" should "have no verdict, but the pairs it brings under a ceiling" in {
    val share = Mark.Share(
      CategoryName("Physics"),
      CategoryName("Mathematics"),
      Percent.parse("70%").get,
      "made up"
    )
    val declared = before.copy(overlapPossible =
      OverlapResult(0.85, 0.80, 0.60, Vector(pair(0.60).copy(ceiling = 0.7)))
    )
    Verdict.of(Entry.OfMark(share), before, declared) match
      case Verdict.Unjudged(what) =>
        what should include("possible overlap: Physics and Mathematics")
        what should not include "certain overlap"
      case other => fail(other.toString)
    val nested = Mark.Nested(CategoryName("Mathematics"), CategoryName("Physics"), "made up")
    val inside = before.copy(overlapPossible = OverlapResult(0.0, 0.0, 0.0, Vector.empty))
    Verdict.of(Entry.OfMark(nested), before, inside).why should include("Physics and Mathematics")
    val birds = Mark.Nested(CategoryName("Birds"), CategoryName("Biology"), "made up")
    Verdict.of(Entry.OfMark(birds), before, before.copy(inside = Vector.empty)).why shouldBe
      "Birds lies inside Biology, which is no finding any more"
    val avoid = Entry.OfMark(Mark.Avoid("P47", "made up"))
    Verdict.of(avoid, before, before) shouldBe
      Verdict.Unjudged("no finding of the subjects changes")
  }
