package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.{ActivityCount, Pictured}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{
  Activity,
  Affiliate,
  Basis,
  Direction,
  Metric,
  Reading,
  Target,
  TargetMetric
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.Failure
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Example, YearSoFar}

/** What a report that lacks activities says beside its figures. */
class MarksSoFarSpec extends AnyFlatSpec with Matchers with YearSoFar:

  import Example.Commons

  private val Photo = Target(2025, TargetMetric.Counted(Metric.Files), None, 10, Basis.Method)

  /** An affiliate with a direction for each of its two programmes. */
  private def apart(targets: Target*): Affiliate =
    val both = affiliate(1, targets*)
    both.copy(
      programmes = both.programmes.map(of => of.copy(direction = of.id)),
      directions = both.programmes.map(of => Direction(of.id, of.name, 1, 1, 1, 10))
    )

  private def photosOf(id: String, programme: String): Activity =
    named(id, programme).copy(sources = Example.activity(Photos).sources)

  private def soFar(counts: ActivityCount*)(failed: (Activity, Failure)*): Counted =
    counted(counts*).copy(failed = failed.toVector)

  private def marks(of: FigureData): Set[String] = of.marks.map(_.id).toSet

  private def ofMetric(metric: Metric)(figures: Vector[FigureData]): FigureData =
    figures.find(_.metric == metric.id).get

  /** The marks of the metric in the year, and by the programme's method, its direction and all that
    * the programme has.
    */
  private def everywhere(data: ReportData, metric: Metric, programme: String) =
    val year = data.whole.get
    val row = year.programmes.find(_.id == programme).get
    val ofYear = year.people.find(_.metric == metric.id).map(_.method)
    val content = year.content.find(_.metric == metric.id)
    Vector(
      ofYear.orElse(content).get,
      ofMetric(metric)(row.figures),
      ofMetric(metric)(year.directions.find(_.programmes.contains(programme)).get.figures),
      row.inAll.get.map(_.figure).find(_.metric == metric.id).get
    ).map(marks)

  private val Incomplete = Set("incomplete")
  private val Waiting = Set("incomplete", "waiting")

  "A figure" should "wait only where something of its own is still to be counted" in {
    val of = apart(
      Photo,
      Photo.copy(programme = Some("contests")),
      Photo.copy(programme = Some("community"))
    )
    val data = dataOf(
      soFar()(
        photosOf("lost", "contests") -> NotRead,
        photosOf("later", "community") -> Failure.Waiting
      ),
      of
    )
    data.whole.get.targets.map(row => marks(row.reached)) shouldBe
      Vector(Waiting, Incomplete, Waiting)
    everywhere(data, Metric.Editors, "contests") shouldBe
      Vector(Waiting, Incomplete, Incomplete, Incomplete)
    everywhere(data, Metric.Editors, "community") shouldBe Vector.fill(4)(Waiting)
  }

  it should "not wait for what a person skipped, nor in a report that is finished" in {
    for why <- Vector(Failure.Skipped, NotRead) do
      val data = dataOf(soFar()(photosOf("one", "contests") -> why), apart(Photo))
      marks(data.whole.get.targets.head.reached) shouldBe Incomplete
      data.text should not include "waiting"
  }

  it should "not wait for a number that nothing to be counted may give" in {
    def objects(later: Activity) =
      val contest = photosOf("contest", "contests")
        .copy(sources = Example.activity(Commons -> Reading.Wlx("Example objects")).sources)
      val unknown = count(contest).copy(pictured = Pictured(None, None, None))
      val year = dataOf(soFar(unknown)(later -> Failure.Waiting), apart(Photo)).whole.get
      marks(ofMetric(Metric.Objects)(year.content))
    objects(photosOf("photos", "contests")) shouldBe Incomplete
    val other = named("other").copy(sources =
      Example.activity(Commons -> Reading.Wlx("Example objects")).sources
    )
    objects(other) shouldBe Waiting
  }

  it should "wait, not lack for good, where nothing is missing but what is to be counted" in {
    val training = count(named("training", "community"), typed = Map(Metric.Organisers -> 5L))
    val later = photosOf("later", "contests")
    val lost = photosOf("lost", "contests")
    // Nobody's rows ask for organisers but those of the training, which is counted.
    def organisers(failed: (Activity, Failure)*) =
      val year = dataOf(soFar(training)(failed*), apart(Photo)).whole.get
      val row = year.programmes.find(_.id == "contests").get
      val direction = year.directions.find(_.programmes.contains("contests")).get
      Vector(year.content, row.figures, direction.figures)
        .map(ofMetric(Metric.Organisers))
        .map(marks)
    val waits = later -> Failure.Waiting
    organisers(waits) shouldBe Vector.fill(3)(Waiting)
    for why <- Vector(NotRead, Failure.Skipped) do
      organisers(waits, lost -> why) shouldBe Vector.fill(3)(Incomplete)
    val data = dataOf(soFar(training)(waits), apart(Photo))
    data.whole.get.marks.map(_.id).toSet shouldBe Waiting
  }

  it should "not wait where only an activity that was counted lacks something" in {
    val scans = count(photosOf("one", "contests")).copy(pictured = Pictured(None, None, None))
    val data = dataOf(
      soFar(scans)(photosOf("later", "community") -> Failure.Waiting),
      apart(Photo)
    )
    data.activities.head.marks shouldBe Vector(Mark.Incomplete)
  }

  /** Thirty editors of whom nobody knows how many are new. */
  private def typing(activity: Activity): ActivityCount =
    count(activity, typed = Map(Metric.Editors -> 30L))

  private val Returning =
    Target(2025, TargetMetric.Counted(Metric.ReturningEditors), None, 70, Basis.Method)

  "The returning editors" should "not be \"at most\" so many while more may come" in {
    val first = typing(named("one"))
    val second = count(photosOf("two", "community"), accounts(1 to 170*))
    def data(waits: Boolean) =
      if waits then dataOf(soFar(first)(second.activity -> Failure.Waiting), apart(Returning))
      else dataOf(soFar(first, second)(), apart(Returning))
    val (before, after) = (data(waits = true), data(waits = false))
    def reached(of: ReportData) = of.whole.get.targets.head
    (reached(before).reached.value, reached(after).reached.value) shouldBe (Some(30), Some(200))
    marks(reached(before).reached) shouldBe Waiting
    marks(reached(before).exact.get) shouldBe Waiting
    // Rounded down as any other share: up is for what is at most so much.
    (reached(before).percent, reached(after).percent) shouldBe (Some(42), Some(286))
    marks(reached(after).reached) shouldBe Set("at-most")
    // Of the first one's programme and direction nothing is missing.
    everywhere(before, Metric.ReturningEditors, "contests") shouldBe
      Waiting +: Vector.fill(3)(Set("at-most"))
    before.activities.flatMap(_.notes).mkString should include("new or returning: 30")
  }

  it should "stay as they were in a finished report, also when something failed" in {
    val data = dataOf(soFar(typing(named("one")))(named("two") -> NotRead), apart(Returning))
    marks(data.whole.get.targets.head.reached) shouldBe Set("incomplete", "at-most")
  }

  "The new editors" should "be \"at least\" so many while others may only add to them" in {
    val data = dataOf(
      soFar(typing(named("one")), count(named("new"), accounts(1 to 9*), accounts(1 to 9*)))(
        photosOf("two", "contests") -> Failure.Waiting
      ),
      apart(Photo)
    )
    everywhere(data, Metric.NewEditors, "contests") shouldBe Vector.fill(4)(Waiting + "at-least")
  }

  it should "not be so when a part is counted before its whole, or its whole is left out" in {
    for
      why <- Vector(Failure.Waiting, Failure.Skipped)
      programme <- Vector("contests", "community")
    do
      val part = count(named("part", within = "whole"), accounts(1 to 12*), accounts(1 to 12*))
      val whole = named("whole", programme)
      val data = dataOf(soFar(typing(named("one")), part)(whole -> why), apart(Photo))
      // Of the year, the programme's row, its direction and all that it has.
      val places = everywhere(data, Metric.NewEditors, "contests")
      withClue(s"$why, $programme: ") {
        for of <- places.init do of should not contain "at-least"
        // A whole in another programme takes nothing from all that this one has.
        places.last.contains("at-least") shouldBe programme == "community"
      }
  }

  "A partial report" should "say the same in its files as in its data" in {
    val part = typing(named("part", within = "whole"))
    val of = soFar(part)(named("whole") -> Failure.Skipped)
    val year = yearOf(of, apart(Returning))
    val rows = Report.totals(year).linesIterator.filterNot(_.startsWith("#")).toVector
    rows.mkString("\n") should not include "at-"
    val wiki = Report.wiki(year, of, Rules, Labels.English, Today)
    wiki should not include "at most 30"
    wiki should include("30 editors were typed in")
    wiki should not include "at least as many"
  }
