package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{
  Affiliate,
  Basis,
  Metric,
  Target,
  TargetMetric
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{Mark, NotCountedData, ReportData}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Example, YearSoFar}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

/** Which targets are reached for certain while activities are still to be counted. */
class ReachedSpec extends AnyFlatSpec with Matchers with YearSoFar:

  import Example.Wikipedia

  private val Improved = Metric.PagesImproved("wikipedia")

  private def valueOf(report: ReportData): Option[Long] =
    report.whole.get.targets.head.reached.value

  /** That the figure is `before` once `first` is counted and `after`, fewer, once all are, and that
    * a target it reached meanwhile is not told as certain.
    */
  private def falls(
      metric: Metric,
      basis: Basis,
      before: Long,
      after: Long,
      overlap: BigDecimal = 1,
      programme: Option[String] = None
  )(first: ActivityCount*)(later: ActivityCount*) =
    val of =
      affiliate(overlap, Target(2025, TargetMetric.Counted(metric), programme, before, basis))
    val all = first ++ later
    val meanwhile = report(of, first.map(_.activity.id).toSet)(all*)
    (valueOf(meanwhile), valueOf(report(of, all.map(_.activity.id).toSet)(all*))) shouldBe
      (Some(before), Some(after))
    after should be < before
    Reached.certain(meanwhile) shouldBe empty

  "A figure that another activity may lower" should "not be certain: the returning by the method" in
    falls(Metric.ReturningEditors, Basis.Method, 20, 10, overlap = 0.5)(
      count(named("one"), accounts(1 to 30*))
    )(count(named("two"), accounts(31 to 36*), accounts(31 to 36*)))

  it should "not be certain: the returning by the exact count" in
    falls(Metric.ReturningEditors, Basis.Exact, 3, 2)(count(named("one"), accounts(1 to 3*)))(
      count(named("two"), accounts(3), accounts(3))
    )

  it should "not be certain: the year's editors where a programme keeps a part of them" in {
    val one = count(named("one"), accounts(1 to 30*))
    val two = count(named("two"), accounts(31 to 34*), accounts(31 to 34*))
    for metric <- Vector(Metric.Editors, Metric.Participants) do
      falls(metric, Basis.Method, 20, 10, overlap = 0.5)(one)(two)
  }

  it should "not be certain: who only signed up, or took part, by the exact count" in {
    val one = count(named("one")).copy(signedUp = accounts(1, 2))
    falls(Metric.NonEditors, Basis.Exact, 2, 1)(one)(count(named("two"), accounts(1)))
    val typing = count(named("whole"), typed = Map(Metric.Editors -> 5L))
    falls(Metric.Participants, Basis.Exact, 7, 6)(one, typing)(
      count(named("part", within = "whole"), accounts(1))
    )
  }

  it should "not be certain: the pages improved, and the objects" in {
    falls(Improved, Basis.Method, 2, 1)(count(named("one")).copy(improved = pages(1, 2)))(
      count(named("two")).copy(created = pages(1))
    )
    def pictured(revision: Long, n: Long) =
      val numbers = Some(
        Set(ContestNumber(ContestKey(Wikipedia, PageId(1), 2025), RevisionId(revision), n))
      )
      Pictured(numbers, numbers, None)
    for metric <- Vector(Metric.Objects, Metric.ObjectsFirst) do
      falls(metric, Basis.Method, 60, 55)(count(named("one")).copy(pictured = pictured(7001, 60)))(
        count(named("two")).copy(pictured = pictured(7002, 55))
      )
  }

  it should "not be certain: the pages created and improved together, where a number is typed" in {
    val of = affiliate(1, Target(2025, TargetMetric.Pages("wikipedia"), None, 6, Basis.Method))
    val whole = count(named("whole"), typed = Map(Articles -> 5L))
    val other = count(named("other")).copy(improved = pages(1))
    // The typed number has the page, so that it is no more among the improved.
    val part = count(named("part", within = "whole")).copy(created = pages(1))
    val meanwhile = report(of, Set("whole", "other"))(whole, other, part)
    valueOf(meanwhile) shouldBe Some(6)
    valueOf(report(of, Set("whole", "other", "part"))(whole, other, part)) shouldBe Some(5)
    Reached.certain(meanwhile) shouldBe empty
    Reached.certain(report(of, Set("whole", "other"))(whole, other)) shouldBe
      Vector(ReachedTarget("pages:wikipedia", None))
  }

  it should "not be certain: any figure of a part whose whole is still to come" in {
    val typed = Map[Metric, Long](Metric.Editors -> 40, Metric.Organisers -> 40)
    val part = count(named("part", within = "middle"), typed = typed)
    val middle = count(named("middle", within = "whole"), typed = typed)
    val whole = count(named("whole"), typed = typed.map((metric, _) => metric -> 10L))
    for
      metric <- Vector(Metric.Editors, Metric.Participants, Metric.Organisers)
      programme <- Vector(None, Some("contests"))
      first <- Vector(Vector(part), Vector(part, middle))
    do
      falls(metric, Basis.Method, 40, 10, programme = programme)(first*)(
        (Vector(part, middle, whole).filterNot(first.contains))*
      )
  }

  "A target" should "be certain once reached where another activity can only add" in {
    val targets = Vector(
      Target(2025, TargetMetric.Counted(Metric.Editors), None, 30, Basis.Method),
      Target(2025, TargetMetric.Counted(Metric.Participants), Some("contests"), 31, Basis.Method),
      Target(2025, TargetMetric.Counted(Metric.Files), None, 5, Basis.Method)
    )
    val one = count(named("one"), accounts(1 to 30*)).copy(files = photos(5))
    val two = count(named("two"), accounts(1 to 30*))
    Reached.certain(report(affiliate(1, targets*), Set("one"))(one, two)) shouldBe Vector(
      ReachedTarget("editors", None),
      ReachedTarget("files", None)
    )
  }

  it should "be certain by any figure once nothing is missing, unless that is only a bound" in {
    val of = affiliate(
      0.5,
      Target(2025, TargetMetric.Counted(Metric.ReturningEditors), None, 20, Basis.Method),
      Target(2025, TargetMetric.Counted(Metric.Editors), None, 20, Basis.Method),
      Target(2025, TargetMetric.Counted(Metric.Files), None, 20, Basis.Method)
    )
    Reached.certain(report(of, Set("one"))(count(named("one"), accounts(1 to 30*)))) shouldBe
      Vector(ReachedTarget("returning_editors", None), ReachedTarget("editors", None))
    val typed = count(named("one"), typed = Map(Metric.Editors -> 30L))
    Reached.certain(report(of, Set("one"))(typed)) shouldBe Vector(ReachedTarget("editors", None))
  }

  it should "be certain in its programme while a whole in another programme is still to come" in {
    val of = affiliate(
      1,
      Target(2025, TargetMetric.Counted(Metric.Editors), Some("contests"), 30, Basis.Method)
    )
    val part = count(named("part", within = "whole"), accounts(1 to 30*))
    val other = count(named("other"), accounts(1 to 3*))
    val whole = count(named("whole", "community"), accounts(1 to 2*))
    val ofContests = ReachedTarget("editors", Some("contests"))
    Reached.certain(report(of, Set("part"))(part, other, whole)) shouldBe Vector(ofContests)
    // The other programme's is itself a part of one that brings its own numbers here.
    val typed = Map[Metric, Long](Metric.Editors -> 10)
    val outer = count(named("outer"), typed = typed)
    val between = count(named("whole", "community", within = "outer"), accounts(1 to 2*))
    val own = part.copy(typed = Map(Metric.Editors -> 40))
    val meanwhile = report(of, Set("part"))(own, between, outer)
    val after = report(of, Set("part", "whole", "outer"))(own, between, outer)
    valueOf(after).get should be < valueOf(meanwhile).get
    Reached.certain(meanwhile) shouldBe empty
  }

  it should "be none of a report whose file somebody has changed into nonsense" in {
    val of = affiliate(1, Target(2025, TargetMetric.Counted(Metric.Files), None, 5, Basis.Method))
    val one = count(named("one")).copy(files = photos(5))
    val two = count(named("two")).copy(files = photos(5))
    val good = report(of, Set("one"))(one, two)
    Reached.certain(good) should have size 1
    def within(whole: String*) =
      val activities = whole.toVector.zipWithIndex.map((of, at) =>
        good.activities.head.copy(id = s"a${at.toString}", within = Some(of))
      )
      Reached.certain(good.copy(activities = activities))
    for circle <- Vector(within("a0"), within("a1", "a0"), within("a1", "a2", "a1")) do
      circle shouldBe empty
    val overlap = good.whole.map(year =>
      year.copy(programmes = year.programmes.map(_.copy(overlap = "most of them")))
    )
    Reached.certain(good.copy(whole = overlap)) shouldBe empty
  }

  it should "end for a circle through an activity of another programme that was not counted" in {
    val of = affiliate(
      1,
      Target(2025, TargetMetric.Counted(Metric.Files), Some("contests"), 5, Basis.Method)
    )
    val one = count(named("one")).copy(files = photos(5))
    val good = report(of, Set("one"))(one, count(named("two")))
    Reached.certain(good) should have size 1
    val part = good.activities.head.copy(within = Some("whole"))
    val whole = NotCountedData("whole", "", None, None, Some("one"), Some("another"))
    Reached.certain(
      good.copy(activities = Vector(part), notCounted = Vector(whole))
    ) shouldBe empty
  }

  it should "end for two activities with one id, of which the first is within itself" in {
    val of = affiliate(1, Target(2025, TargetMetric.Counted(Metric.Files), None, 5, Basis.Method))
    val one = count(named("one")).copy(files = photos(5))
    val good = report(of, Set("one"))(one, count(named("two")))
    val first = good.activities.head.copy(within = Some("one"))
    Reached.certain(good.copy(activities = first +: good.activities)) should have size 1
    // Whichever stands last is the one that counts, so here it is in a circle.
    Reached.certain(good.copy(activities = good.activities :+ first)) shouldBe empty
  }

  it should "be none of a report without the affiliate's files" in {
    val of = affiliate(1, Everyone)
    Reached.certain(report(of, Set("one"))(count(named("one"))).copy(whole = None)) shouldBe empty
  }

  private val Metrics = Vector(
    Metric.Participants,
    Metric.Editors,
    Metric.NewEditors,
    Metric.ReturningEditors,
    Metric.NonEditors,
    Metric.Organisers,
    Metric.Partnerships,
    Metric.Files,
    Articles,
    Improved
  )

  private val Seed = 20251226L
  private val Years = 400
  private val Activities = 6

  /** A made-up year: some activities are parts of others, some type their numbers. */
  private def madeUp(random: Random): Vector[ActivityCount] =
    def some(most: Int, of: Int) =
      Vector.fill(random.nextInt(most + 1))(random.nextInt(of) + 1).distinct
    val ids = (1 to Activities).map(n => s"a${n.toString}")
    ids.toVector.zipWithIndex.map { (id, at) =>
      val within = if at > 0 && random.nextInt(3) == 0 then ids(random.nextInt(at)) else ""
      val programme = if random.nextBoolean() then "contests" else "community"
      val editors = accounts(some(12, 30)*)
      val typedEditors = random.nextInt(40).toLong
      val typed = Vector[(Metric, Long)](
        Metric.Editors -> typedEditors,
        Metric.NewEditors -> (if typedEditors == 0 then 0 else random.nextLong(typedEditors)),
        Metric.NonEditors -> random.nextInt(20).toLong,
        Metric.Organisers -> random.nextInt(20).toLong,
        Metric.Partnerships -> random.nextInt(20).toLong,
        Metric.Files -> random.nextInt(20).toLong
      ).filter(_ => random.nextInt(4) == 0).toMap
      // The register lets nobody type the new without the editors.
      val allowed = if typed.contains(Metric.Editors) then typed else typed - Metric.NewEditors
      count(
        named(id, programme, within),
        editors,
        editors.filter(_ => random.nextInt(3) == 0),
        allowed
      ).copy(
        signedUp = accounts(some(12, 30)*),
        created = pages(some(5, 12)*),
        improved = pages(some(5, 12)*),
        files = photos(random.nextInt(10))
      )
    }

  it should "never be lost again, in whatever order the activities are counted" in {
    val random = Random(Seed)
    val scopes = Vector(None, Some("contests"))
    val seen = for
      _ <- 1 to Years
      all = madeUp(random)
      order = random.shuffle(all.map(_.activity.id))
      overlap = if random.nextBoolean() then BigDecimal(1) else BigDecimal("0.6")
      basis <- Basis.values.toVector
      n <- 1 until Activities
    yield
      def targets(of: (Metric, Option[String]) => Long) =
        for
          metric <- Metrics
          programme <- scopes
        yield Target(2025, TargetMetric.Counted(metric), programme, of(metric, programme), basis)
      def rows(of: Affiliate, n: Int) =
        report(of, order.take(n).toSet)(all*)
      def values(of: ReportData) =
        of.whole.get.targets.map(row => (row.metric, row.programme) -> row.reached.value).toMap
      val now = values(rows(affiliate(overlap, targets((_, _) => 1)*), n))
      // Each target is what there is now, so that a figure that falls by one loses it.
      val exactly = affiliate(
        overlap,
        targets((metric, programme) => now((metric.id, programme)).getOrElse(1L))*
      )
      val certain = Reached.certain(rows(exactly, n))
      for later <- n + 1 to Activities do
        val then_ = values(rows(exactly, later))
        for of <- certain do
          val key = (of.metric, of.programme)
          withClue(s"$key by $basis, ${n.toString} then ${later.toString} of $all: ") {
            then_(key).get should be >= now(key).get
          }
      // By any figure it is certain once the programme lacks nothing.
      val lacking = rows(exactly, n).whole.get.targets
        .filter(_.reached.marks.contains(Mark.Incomplete))
        .map(row => ReachedTarget(row.metric, row.programme))
      certain.filter(lacking.contains).map(of => (of.metric, of.programme.isEmpty, basis))
    // Each of those that can only grow was certain at some time, and no other.
    val growing = Vector("new_editors", "organisers", "partnerships", "files", Articles.id)
    val ofEither = for
      metric <- growing
      ofYear <- Vector(true, false)
      basis <- Basis.values.toVector
    yield (metric, ofYear, basis)
    val others = for
      ofYear <- Vector(true, false)
      of <- Vector(
        ("editors", ofYear, Basis.Exact),
        ("editors", ofYear, Basis.Method),
        ("participants", ofYear, Basis.Method),
        ("non_editors", ofYear, Basis.Method)
      )
    yield of
    seen.flatten.toSet shouldBe (ofEither ++ others).toSet
  }
