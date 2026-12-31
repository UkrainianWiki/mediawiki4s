package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.{Instant, LocalDate}

import org.scalatest.EitherValues
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.ReadSource
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Counted
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{Failure, FailureKind}
import ua.org.wikimedia.mediawiki4s.id.PageId

/** The made-up year that the specs of the report share, counted on its 182nd day. The golden files
  * are its report.
  */
trait MadeUpYear extends InputFiles with EitherValues:

  import Example.{Commons, Wikipedia}

  protected val Today = LocalDate.of(2025, 7, 1)
  protected val YearsEnd = LocalDate.of(2026, 1, 10)

  protected val Content = Direction("content", "Content", 0.9, 0.5, 0.5, 10)
  protected val Learning = Direction("learning", "Learning", 1, 1, 1, 10)

  protected val Articles = Metric.PagesCreated("wikipedia")
  protected val Everyone =
    Target(2025, TargetMetric.Counted(Metric.Participants), None, 1000, Basis.Method)

  protected val Made = Affiliate(
    Vector(
      Programme("contests", "Contests", "content", BigDecimal("0.80"), None),
      Programme("community", "Community", "content", 1, None),
      Programme("education", "Education", "learning", 1, None),
      Programme("talks", "Talks", "learning", 1, None)
    ),
    Vector(Content, Learning),
    Vector(
      Everyone,
      Target(2025, TargetMetric.Counted(Metric.NewEditors), None, 200, Basis.Exact),
      Target(2025, TargetMetric.Counted(Articles), Some("community"), 100, Basis.Method),
      Target(2025, TargetMetric.Counted(Metric.Editors), Some("contests"), 150, Basis.Method),
      Target(2025, TargetMetric.Counted(Metric.Partnerships), Some("contests"), 5, Basis.Method),
      Target(2025, TargetMetric.Counted(Metric.Organisers), None, 20, Basis.Method)
    )
  )

  protected def activity(id: String, name: String, programme: String, start: String, end: String)(
      readings: (String, Reading)*
  ): Activity =
    Example
      .activity(readings*)
      .copy(
        id = id,
        name = name,
        programme = programme,
        start = LocalDate.parse(start),
        end = LocalDate.parse(end)
      )

  protected val Photos = Commons -> Reading.Category("Example photos", Listed.Auto)
  protected val SignUp = Wikipedia -> Reading.PeoplePage("Example sign-up")

  protected val Contest =
    activity("photos", "Example photo contest", "contests", "2025-03-01", "2025-03-31")(Photos)
  protected val National =
    activity("national", "National part", "community", "2025-03-01", "2025-03-31")(Photos)
      .copy(within = Some("photos"))
  protected val Marathon =
    activity("marathon", "Example marathon", "community", "2025-01-25", "2025-01-31")(
      Wikipedia -> Reading.Template("Example marathon", Listed.Auto),
      SignUp
    )
  protected val Training =
    activity("training", "Example training", "education", "2025-04-12", "2025-04-12")()
  protected val Summer =
    activity("summer", "Example summer week", "community", "2025-06-28", "2025-07-05")(
      Wikipedia -> Reading.Category("Example summer", Listed.Improved)
    )
  protected val Lost =
    activity("lost", "Example lost contest", "contests", "2025-05-01", "2025-05-31")(Photos)
  protected val Autumn =
    activity("autumn", "Example autumn contest", "contests", "2025-09-01", "2025-09-30")(Photos)

  /** The accounts by their numbers. */
  protected def accounts(numbers: Int*): Set[String] = numbers.map(n => s"ExampleUser$n").toSet

  protected def photos(n: Int): Set[FileKey] =
    (1 to n).map(at => FileKey(Commons, s"File:$at.jpg")).toSet

  protected def pages(numbers: Int*): Set[PageKey] =
    numbers.map(n => PageKey(Wikipedia, PageId(n))).toSet

  /** The register's rows that type the numbers. */
  protected def typedRows(typed: Map[Metric, Long]): Vector[Source] =
    typed.toVector.map((metric, n) => Source(2, "", Reading.Typed(metric, n)))

  protected def count(
      activity: Activity,
      editors: Set[String] = Set.empty,
      newEditors: Set[String] = Set.empty,
      typed: Map[Metric, Long] = Map.empty
  ): ActivityCount = ActivityCount(
    activity.copy(sources = activity.sources ++ typedRows(typed)),
    editors,
    newEditors,
    Set.empty,
    Set.empty,
    Set.empty,
    Set.empty,
    false,
    Set.empty,
    Pictured.Nothing,
    0,
    None,
    typed,
    Vector.empty,
    Vector.empty,
    0,
    0,
    Vector.empty,
    Set.empty
  )

  /** One of the decisions leaves an uploader out of the photos, so the rule alone gives 101 and the
    * activity has 100 editors; the other is on who is new.
    */
  protected val OfContest = count(Contest, accounts(1 to 100*), accounts(1 to 40*)).copy(
    files = photos(400),
    comparisons = Vector(Comparison(RuleName.PhotoPerson, "uploader", "author", 101, 99)),
    decisionsApplied = 2,
    decisionsIdle = 1
  )

  /** Its people and files are in the contest's too. */
  protected val OfNational =
    count(National, accounts(1 to 30*), accounts(1 to 10*)).copy(files = photos(120))

  /** Ten of its 70 editors are in the contest too; one who signed up edited. */
  protected val OfMarathon = count(Marathon, accounts(91 to 160*), accounts(141 to 160*)).copy(
    signedUp = accounts(141 +: (201 to 230)*),
    created = pages(1 to 50*),
    improved = pages(51 to 80*),
    decisionsApplied = 1
  )

  protected val OfTraining = count(
    Training,
    typed = Map(
      Metric.Editors -> 15,
      Metric.NonEditors -> 200,
      Metric.Organisers -> 13,
      Metric.Partnerships -> 12,
      Metric.Other("course_completed") -> 18
    )
  )

  /** Page 50 was created in the marathon, so for the year it is created and not improved. */
  protected val OfSummer =
    count(Summer, accounts((1 to 5) ++ (161 to 165)*), accounts(161 to 165*))
      .copy(improved = pages(50 +: (81 to 89)*))

  protected val Counts = Vector(OfContest, OfNational, OfMarathon, OfTraining, OfSummer)

  protected val Rules: RuleBook =
    val file = write(
      folder().resolve("rules.tsv"),
      Seq(
        "rule\tscope\tvalue\tcompare",
        "photo-person\t\tuploader\tauthor",
        "new\tmarathon\twiki:2\t"
      )
    )
    RuleBook.read(file, Set("marathon"), Set.empty, Map.empty).value

  protected def counted(counts: ActivityCount*): Counted = Counted(
    2025,
    Some(Example.Zone),
    counts.toVector,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Map.empty,
    0,
    0,
    Rules.used,
    Instant.parse("2025-07-01T09:00:00Z"),
    Some(Instant.parse("2025-06-30T09:00:00Z")),
    None,
    Set.empty,
    Map.empty,
    Cohorts.Nobody,
    PrefixesLeft.Nothing,
    ReadSource.Api
  )

  /** Why an activity was not counted, by no wiki's fault. */
  protected val NotRead: Failure = Failure("IOException", FailureKind.Other)

  protected val Whole: Counted = counted(Counts*).copy(
    failed = Vector(Lost -> NotRead),
    notBegun = Vector(Autumn),
    notFinal = Map("summer" -> None)
  )

  protected def yearOf(of: Counted, affiliate: Affiliate): YearCount =
    val register = Register(
      of.counts.map(_.activity) ++ of.failed.map((activity, _) => activity) ++ of.notBegun
    )
    Year.count(of.counts, affiliate, of.incomplete, register)
