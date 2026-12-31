package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import java.io.IOException
import java.net.ConnectException
import java.time.{Instant, LocalDate, ZoneId}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.{SttpClientException, UriContext, basicRequest}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Listed, Metric, Period, Reading, Register}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{WikiRefused, Wikis}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{Report, RetentionText}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{Failure, FailureKind}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Call, Example, FakeReads}
import ua.org.wikimedia.mediawiki4s.HttpError

/** Who of an activity's editors still edits, over wikis in memory. The activity ends on 20 March
  * 2025, so its windows begin on 20 April, 20 June, 20 September and 20 March 2026.
  */
class RetentionSpec extends AnyFlatSpec with Matchers:

  import Example.{Commons, Quotes, Wikipedia, Zone}

  private val AllOver = Instant.parse("2026-06-01T00:00:00Z")
  private val AfterMonth = Instant.parse("2025-04-25T12:00:00Z")

  private def accounts(numbers: Int*): Set[String] = numbers.map(n => s"ExampleUser$n").toSet

  private val Contest =
    Example.activity(Wikipedia -> Reading.Category("Example articles", Listed.Auto))

  private def count(
      editors: Set[String],
      newEditors: Set[String],
      signedUp: Set[String] = Set.empty,
      typed: Map[Metric, Long] = Map.empty,
      newnessUnknown: Set[String] = Set.empty
  ): ActivityCount = ActivityCount(
    Contest,
    editors,
    newEditors,
    signedUp,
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
    newnessUnknown
  )

  private def follow(
      count: ActivityCount,
      reads: Wikis,
      now: Instant = AllOver,
      smallGroup: Int = 1,
      wikis: Vector[String] = Vector(Commons, Wikipedia, Quotes)
  ): Cohort =
    Retention.follow(count, smallGroup, wikis, reads, Zone, now)

  private def edited(at: ((String, Int), String)*): FakeReads =
    FakeReads(activity = at.toVector.groupMap { case ((wiki, n), _) =>
      (wiki, s"ExampleUser${n.toString}")
    }((_, time) => Instant.parse(time)))

  private def asked(reads: FakeReads): Vector[(String, String)] =
    reads.calls.collect { case Call.EditedIn(wiki, names, _) => names.map(wiki -> _) }.flatten

  "A window" should "start calendar months after the last day and last 30 days" in {
    val window = Retention.window(LocalDate.of(2025, 11, 30), 3, Zone)
    window shouldBe
      Period(Instant.parse("2026-02-27T22:00:00Z"), Instant.parse("2026-03-29T22:00:00Z"))
  }

  it should "begin and end with the days of the zone, also when its clocks change" in {
    val paris = ZoneId.of("Europe/Paris")
    Retention.window(LocalDate.of(2025, 2, 20), 1, paris) shouldBe
      Period(Instant.parse("2025-03-19T23:00:00Z"), Instant.parse("2025-04-18T22:00:00Z"))
  }

  "The editors of an activity" should "be followed in each window, the new and the others apart" in {
    val reads = edited(
      (Wikipedia, 1) -> "2025-04-19T22:00:00Z",
      (Wikipedia, 1) -> "2025-09-25T12:00:00Z",
      // The first instant after the first window, and the last before it.
      (Wikipedia, 2) -> "2025-05-19T22:00:00Z",
      (Wikipedia, 2) -> "2025-04-19T21:59:59Z",
      (Wikipedia, 3) -> "2025-05-01T12:00:00Z",
      (Wikipedia, 3) -> "2026-03-25T12:00:00Z"
    )
    val cohort = follow(count(accounts(1, 2, 3), accounts(1, 2)), reads)
    cohort.newEditors shouldBe
      CohortGroup(2, Vector(1 -> Kept.Of(1), 3 -> Kept.Of(0), 6 -> Kept.Of(1), 12 -> Kept.Of(0)))
    cohort.returning shouldBe
      CohortGroup(1, Vector(1 -> Kept.Of(1), 3 -> Kept.Of(0), 6 -> Kept.Of(0), 12 -> Kept.Of(1)))
  }

  it should "not be asked about for a window that is not over" in {
    val reads = edited((Wikipedia, 1) -> "2025-04-22T12:00:00Z")
    val cohort = follow(count(accounts(1), accounts(1)), reads, now = AfterMonth)
    cohort.newEditors.windows shouldBe Retention.Months.map(_ -> Kept.NotYet)
    reads.calls shouldBe empty

    val end = Retention.window(Contest.end, 1, Zone).until
    def first(now: Instant) =
      follow(count(accounts(1), accounts(1)), reads, now = now).newEditors.windows.head
    first(end.minusSeconds(1)) shouldBe (1 -> Kept.NotYet)
    first(end) shouldBe (1 -> Kept.Of(1))
  }

  it should "be looked for on the activity's wikis, then on the others, until one has an edit" in {
    val month = Instant.parse("2025-05-20T00:00:00Z")
    val reads = edited(
      (Wikipedia, 1) -> "2025-05-01T12:00:00Z",
      (Commons, 1) -> "2025-05-01T12:00:00Z",
      (Commons, 2) -> "2025-05-01T12:00:00Z"
    )
    val cohort = follow(count(accounts(1, 2, 3), accounts(1, 2, 3)), reads, now = month)
    cohort.newEditors.windows.head shouldBe (1 -> Kept.Of(2))
    withClue("all of them in one question, and then those without an edit so far: ")(
      reads.calls.collect { case Call.EditedIn(wiki, names, _) => wiki -> names } shouldBe Vector(
        Wikipedia -> Vector("ExampleUser1", "ExampleUser2", "ExampleUser3"),
        Commons -> Vector("ExampleUser2", "ExampleUser3"),
        Quotes -> Vector("ExampleUser3")
      )
    )
  }

  it should "be asked about together, the new and the others" in {
    val reads = edited((Wikipedia, 1) -> "2025-05-01T12:00:00Z")
    val month = Instant.parse("2025-05-20T00:00:00Z")
    val cohort =
      follow(count(accounts(1, 2), accounts(1)), reads, now = month, wikis = Vector(Wikipedia))
    cohort.newEditors.windows.head shouldBe (1 -> Kept.Of(1))
    cohort.returning.windows.head shouldBe (1 -> Kept.Of(0))
    reads.calls should have size 1
  }

  it should "not have among them who only signed up" in {
    val reads = edited()
    val cohort = follow(count(accounts(1), Set.empty, signedUp = accounts(1, 2)), reads)
    (cohort.newEditors.people, cohort.returning.people) shouldBe (0, 1)
    asked(reads).map((_, name) => name).toSet shouldBe accounts(1)
  }

  it should "be in neither group where it is not known whether they are new" in {
    val of = count(
      accounts(1, 2, 3),
      accounts(1),
      typed = Map(Metric.Editors -> 5L),
      newnessUnknown = accounts(3)
    )
    val reads = edited()
    val cohort = follow(of, reads)
    (cohort.newEditors.people, cohort.returning.people) shouldBe (1, 1)
    (cohort.newnessUnknown, cohort.typed) shouldBe (1, 5L)
    asked(reads).map((_, name) => name).toSet shouldBe accounts(1, 2)
  }

  it should "not be asked about in a group that is not shown" in {
    val reads = edited()
    val cohort =
      follow(count(accounts(1 to 19*), accounts(1 to 9*)), reads, smallGroup = 10)
    cohort.newEditors shouldBe CohortGroup(9, Vector.empty)
    cohort.returning shouldBe CohortGroup(10, Retention.Months.map(_ -> Kept.Of(0)))
    asked(reads).map((_, name) => name).toSet shouldBe accounts(10 to 19*)
  }

  it should "blame a wiki only for what failed in asking it" in {
    def failing(error: Exception): Throwable =
      val reads = FakeReads(broken = Some(Wikipedia), failure = _ => error)
      intercept[Throwable](follow(count(accounts(1), accounts(1)), reads))
    val request = basicRequest.get(uri"https://example.org/")
    val unreached = SttpClientException.ConnectException(request, ConnectException("example.org"))
    val refused = new WikiRefused {}
    for error <- Vector(HttpError(503, None, ""), unreached, refused) do
      failing(error) match
        case of: NotAnswering => (of.wiki, of.error) shouldBe (Wikipedia, error)
        case other            => fail(other)
    withClue("a cache that cannot be written, or a fault of the program: ") {
      for error <- Vector(IOException("full"), IllegalStateException("a fault")) do
        failing(error) shouldBe error
    }
  }

  "retention.tsv" should "hide a small group, show one of the least size, and name nobody" in {
    val now = Instant.parse("2025-08-01T00:00:00Z")
    val reads = edited((Quotes, 12) -> "2025-05-01T12:00:00Z")
    val cohort =
      follow(count(accounts(1 to 19*), accounts(1 to 9*)), reads, now = now, smallGroup = 10)
    val text = Report.retention(Cohorts.Nobody.copy(followed = Vector(cohort), open = Set("other")))
    text.linesIterator.toVector shouldBe Vector(
      "activity\tname\tstart\tend\tfinal\tgroup\tpeople\tafter_1_month\tafter_3_months" +
        "\tafter_6_months\tafter_12_months",
      "contest\tExample contest\t2025-03-10\t2025-03-20\tyes\tnew_editors\tfewer than 10\t\t\t\t",
      "contest\tExample contest\t2025-03-10\t2025-03-20\tyes\treturning_editors\t10\t1\t0" +
        "\tnot yet\tnot yet"
    )
    // Also when somebody else made the group, with its windows.
    val full = CohortGroup(9, Vector(1 -> Kept.Of(4)))
    Report.retention(
      Cohorts.Nobody.copy(followed = Vector(cohort.copy(newEditors = full)))
    ) shouldBe text
  }

  it should "say which activity was not over, and which could not be counted" in {
    val cohort = follow(count(accounts(1), accounts(1)), edited(), now = Example.Inside)
    val lost = Contest.copy(id = "lost")
    val text = Report.retention(
      Cohorts.Nobody.copy(
        followed = Vector(cohort),
        failed = Vector(lost -> Failure("IOException", FailureKind.Other)),
        open = Set("contest")
      )
    )
    text should startWith("# incomplete: not counted: lost\nactivity\t")
    text should include("\tno\tnew_editors\t1\tnot yet\t")
  }

  it should "be its header alone without cohorts" in {
    Report.retention(Cohorts.Nobody).linesIterator.toVector should have size 1
  }

  "The notes" should "say of an activity counted for its cohort alone what concerns its editors" in {
    val of = count(accounts(1), accounts(1)).copy(
      notes = Vector(Note.Redirects(3), Note.Bots(2), Note.ToolLacks(4, 5), Note.LevelUnknown(6))
    )
    val cohort = follow(of, edited())
    val lines =
      RetentionText.notes(Cohorts.Nobody.copy(followed = Vector(cohort), apart = Vector(of)))
    lines should have size 3
    lines(1) shouldBe "- contest: Bots, left out of the people: 2"
    lines(2) should startWith("- contest: Line 4 of the register: edits with the hashtag")
    RetentionText.notes(Cohorts.Nobody.copy(followed = Vector(cohort))) shouldBe empty
    RetentionText.notes(Cohorts.Nobody.copy(apart = Vector(of.copy(decisionsIdle = 2)))) should
      contain("- contest: Decisions that changed nothing: 2")
  }

  "The cohorts of a report" should "be those whose last day is in its year or the year before" in {
    def ending(id: String, end: String, cohort: Boolean = true) =
      Contest.copy(id = id, end = LocalDate.parse(end), cohort = cohort)
    val register = Register(
      Vector(
        ending("older", "2023-12-31"),
        ending("before", "2024-01-01"),
        ending("plain", "2024-05-01", cohort = false),
        ending("same", "2025-12-31"),
        ending("next", "2026-01-01")
      )
    )
    Retention.cohorts(register, 2025).map(_.id) shouldBe Vector("before", "same")
  }
