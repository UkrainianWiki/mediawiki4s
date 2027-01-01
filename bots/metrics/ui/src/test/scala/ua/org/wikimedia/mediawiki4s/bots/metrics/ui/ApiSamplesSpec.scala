package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Instant, LocalDate}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.{
  Nth,
  NumberedPayment,
  PaymentId,
  UnusedReason
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.{
  BudgetCheck,
  CategoryKey,
  Fills,
  LineOf,
  Money,
  PageNotCompared,
  Rates,
  SpentNotCompared
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings.{
  Finding as PublishedFinding,
  FindingKind,
  NamesAre,
  ProgrammeName,
  Remark
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund.PublishedMoney
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{
  FetchProblem,
  Level,
  LinkedFrom,
  NotRead,
  Part,
  PublishedTable,
  ReadProblem,
  ReadingFile,
  Reason
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run.{
  ActivityStepView,
  HistoryView,
  PartView,
  PassView,
  ProgressView,
  RunActivity,
  RunView,
  StepView
}
import upickle.default.Writer

/** The words that stand for something in the answers, by the names of the web project's lists. */
private final case class Words(
    roles: Vector[String],
    problemRoles: Vector[String],
    runStates: Vector[String],
    activityStates: Vector[String],
    runStages: Vector[String],
    progressUnits: Vector[String],
    activitySteps: Vector[String],
    activityStepStates: Vector[String],
    stepKinds: Vector[String],
    runEnds: Vector[String],
    reportStates: Vector[String],
    reportFiles: Vector[String],
    inputs: Vector[String],
    marks: Vector[String],
    completeness: Vector[String],
    failures: Vector[String],
    peopleCountAs: Vector[String],
    decisionRules: Vector[String],
    verdicts: Vector[String],
    foundKinds: Vector[String],
    listSources: Vector[String],
    publishedParts: Vector[String],
    publishedLevels: Vector[String],
    publishedSourceKinds: Vector[String],
    cannotReadPublished: Vector[String],
    findingKinds: Vector[String],
    findingNames: Vector[String],
    remarkKinds: Vector[String],
    notReadReasons: Vector[String],
    readStates: Vector[String],
    readAsks: Vector[String],
    readDocuments: Vector[String],
    readReasons: Vector[String],
    budgetFills: Vector[String],
    budgetSourceKinds: Vector[String],
    budgetChecks: Vector[String],
    pageNotCompared: Vector[String],
    linkedFrom: Vector[String],
    budgetProblemReasons: Vector[String],
    spentNotCompared: Vector[String],
    unusedReasons: Vector[String],
    expenseColumns: Vector[String],
    expenseQuestions: Vector[String],
    expenseProblems: Vector[String],
    expenseNotes: Vector[String],
    expenseFilesProblems: Vector[String],
    separators: Vector[String],
    paymentKinds: Vector[String],
    dateOrders: Vector[String],
    trueDateKinds: Vector[String],
    decimals: Vector[String],
    changedNumberKinds: Vector[String]
) derives Writer

/** The answers of the API as the web project reads them: each sample is rendered from made-up
  * values and compared with the committed file, or written with `METRICS_SAMPLES_WRITE=1`.
  */
class ApiSamplesSpec extends AnyFlatSpec with Matchers:

  import Api.given

  private val Samples = Path.of("bots/metrics/web/src/api/samples")

  private val Write = sys.env.get("METRICS_SAMPLES_WRITE").contains("1")

  private def sample[A: Writer](name: String, view: A): Unit =
    it should s"render $name as committed" in {
      val text = upickle.default.write(view, indent = 2) + "\n"
      val file = Samples.resolve(s"$name.json")
      if Write then
        Files.createDirectories(Samples)
        Files.writeString(file, text, UTF_8): Unit
      Files.readString(file, UTF_8) shouldBe text
    }

  private def files(there: Set[Role]): Vector[FileView] =
    Role.values.toVector.map(role => FileView(role.id, role.file, there(role)))

  private val Languages = Vector("en", "uk")

  behavior of "The API"

  sample(
    "project",
    ProjectView(
      "example-project",
      Settings(
        "Europe/Paris",
        "uk",
        Links(
          Some("https://example.org/grant"),
          Map(2025 -> "https://example.org/report-2025")
        )
      ),
      Languages,
      files(Set(Role.Register, Role.Programmes, Role.Directions, Role.NotPeople)),
      Vector(2024, 2025),
      Vector(2024),
      None,
      None,
      false
    )
  )

  sample(
    "project-empty",
    ProjectView(
      "example-project",
      Settings.Default,
      Languages,
      files(Set.empty),
      Vector.empty,
      Vector.empty,
      Some("set MEDIAWIKI4S_USER_AGENT to a contact, then start the page again"),
      Some("project.json does not hold the page's settings: correct it or delete it"),
      true
    )
  )

  sample(
    "document-register",
    DocumentView(
      "register",
      "activities.tsv",
      Vector("activity", "name", "start", "source", "value"),
      Vector(
        TableRow(3, Vector("photos", "Example photos", "2025-03-10", "typed", "3")),
        TableRow(4, Vector("contest", "Example contest", "2025-04-01", "accounts", "signed-up.txt"))
      )
    )
  )

  sample("names", NamesView("signed-up.txt", "# made up\nExampleUser\nExampleEditor\n"))

  sample(
    "check-problems",
    CheckView(
      Vector(
        ProblemView(
          "register",
          "activities.tsv",
          None,
          Some(7L),
          Some("start"),
          "start is not a date, as in 2025-01-31"
        ),
        ProblemView(
          "programmes",
          "programmes.tsv",
          None,
          None,
          Some("id"),
          "the header has no id column"
        ),
        ProblemView(
          "report",
          "differences-before-20250601-120000.tsv",
          Some("report-2025/local"),
          None,
          None,
          ProblemView.WouldLose
        ),
        ProblemView(
          "names",
          "списки/учасники.txt",
          None,
          None,
          None,
          ProblemView.WouldWriteOver
        )
      ),
      true,
      None,
      Vector(2025, 2026)
    )
  )

  sample("check-none", CheckView(Vector.empty, false, None, Vector.empty))

  sample(
    "check-not-used",
    CheckView(
      Vector.empty,
      false,
      Some(NotUsedView(Vector("programmes.tsv", "targets.tsv"), Vector("directions.tsv"))),
      Vector.empty
    )
  )

  sample("run-idle", RunView.NoCount)

  private val Places = Vector(
    ProgrammePlace("contests", "Contests", "content", "Content", Some("Contests and campaigns")),
    ProgrammePlace("training", "Training", "content", "Content", None)
  )

  private val Started = Some(Instant.parse("2025-06-01T12:00:00Z"))

  private def figure(metric: String, value: Long, marks: Mark*): FigureData =
    FigureData(metric, Some(value), marks.toVector)

  private def notKnown(metric: String, marks: Mark*): FigureData =
    FigureData(metric, None, marks.toVector)

  private val CountedPhotos = RunActivity(
    "photos",
    "Example photos",
    "contests",
    RunActivity.Counted,
    None,
    None,
    Some(ListedSizes(0, 400, 0, 0, Some(61), Vector.empty, Vector.empty, nothing = false)),
    Some(Vector(figure("editors", 100), notKnown("new_editors"), figure("files", 400))),
    Vector(Mark.Incomplete, Mark.SoFar),
    Vector.empty,
    None,
    None
  )

  sample(
    "run-counting",
    RunView(
      RunView.Counting,
      Some(2025),
      Started,
      Some(
        ProgressView(
          RunStage.Counting.id,
          1,
          4,
          0,
          0,
          ProgressView.Activities,
          45,
          Some(900),
          false,
          RunStage.values.toVector.map(_.id),
          Some(PassView(Vector("uk.wikipedia"), 60))
        )
      ),
      Some(StepView(StepView.Count, None, None)),
      Vector(
        CountedPhotos,
        RunActivity(
          "contest",
          "Example contest",
          "contests",
          RunActivity.Listed,
          None,
          None,
          Some(
            ListedSizes(
              1240,
              0,
              35,
              0,
              None,
              Vector("#ExampleWeek"),
              Vector("uk.wikisource"),
              nothing = false
            )
          ),
          None,
          Vector.empty,
          Vector.empty,
          None,
          Some(HistoryView(Vector("uk.wikipedia"), Some(60)))
        ),
        RunActivity(
          "monuments",
          "Example monuments",
          "contests",
          RunActivity.Counting,
          None,
          None,
          None,
          None,
          Vector.empty,
          Vector(
            ActivityStepView.of(StepAt(ActivityStep.Lists, 82000, Some(82000), StepState.Done)),
            ActivityStepView
              .of(StepAt(ActivityStep.Files, 31500, Some(82000), StepState.Doing))
              .copy(secondsLeft = Some(2400)),
            ActivityStepView.of(StepAt(ActivityStep.Accounts, 0, None, StepState.Waiting))
          ),
          None,
          None
        ),
        RunActivity(
          "training",
          "Example training",
          "training",
          RunActivity.Waiting,
          None,
          None,
          None,
          None,
          Vector.empty,
          Vector.empty,
          Some("monuments"),
          None
        )
      ),
      Places,
      None,
      false,
      Vector.empty,
      false,
      None,
      Some(3),
      false,
      Some("the history files are those of the dumps' site")
    )
  )

  /** An activity without anything to tell but its `state`. */
  private def bare(id: String, name: String, programme: String, state: String): RunActivity =
    RunActivity(
      id,
      name,
      programme,
      state,
      None,
      None,
      None,
      None,
      Vector.empty,
      Vector.empty,
      None,
      None
    )

  sample(
    "run-waits",
    RunView(
      RunView.Counting,
      Some(2025),
      Started,
      Some(
        ProgressView(
          RunStage.Counting.id,
          1,
          3,
          1,
          0,
          ProgressView.Activities,
          45,
          None,
          false,
          RunStage.values.toVector.map(_.id),
          None
        )
      ),
      Some(StepView(StepView.Count, None, None)),
      Vector(
        CountedPhotos,
        bare("contest", "Example contest", "contests", RunActivity.Skipped),
        bare("training", "Example training", "training", RunActivity.PutOff)
      ),
      Places,
      None,
      false,
      Vector.empty,
      true,
      None,
      None,
      false,
      None
    )
  )

  sample(
    "run-held",
    RunView(
      RunView.Ended,
      Some(2025),
      Started,
      None,
      None,
      Vector(
        CountedPhotos,
        bare("contest", "Example contest", "contests", RunActivity.Skipped),
        bare("training", "Example training", "training", RunActivity.Skipped)
      ),
      Places,
      Some(RunView.Held),
      false,
      Vector.empty,
      false,
      Some(PartView(1, 3)),
      None,
      false,
      None
    )
  )

  sample(
    "run-ended-incomplete",
    RunView(
      RunView.Ended,
      Some(2025),
      Started,
      None,
      None,
      Vector(
        CountedPhotos,
        RunActivity(
          "contest",
          "Example contest",
          "contests",
          RunActivity.Failed,
          Some("HttpError(503)"),
          Some(FailureKind.Wiki.id),
          None,
          None,
          Vector.empty,
          Vector.empty,
          None,
          None
        )
      ),
      Places,
      Some(RunView.Incomplete),
      false,
      Vector("the report cannot be written: AccessDeniedException"),
      false,
      None,
      None,
      false,
      None
    )
  )

  sample("refusal", Refusal("a count is running, or something is being saved"))

  private val Photos = ActivityData(
    "photos",
    "Example photos",
    "contests",
    LocalDate.of(2025, 3, 1),
    LocalDate.of(2025, 3, 31),
    None,
    Vector("commons.wikimedia"),
    Vector(figure("editors", 100), figure("new_editors", 40), figure("files", 400)),
    Map.empty,
    Vector.empty,
    Vector("Decisions applied: 2.")
  )

  private val Marathon = ActivityData(
    "марафон",
    "Example marathon",
    "training",
    LocalDate.of(2025, 5, 25),
    LocalDate.of(2025, 6, 5),
    Some("photos"),
    Vector("uk.wikipedia"),
    Vector(
      figure("editors", 15),
      notKnown("new_editors"),
      figure("organisers", 3),
      figure("pages_created:wikipedia", 50),
      figure("course_completed", 18)
    ),
    Map("editors" -> 15L, "organisers" -> 3L, "course_completed" -> 18L),
    Vector(Mark.Incomplete, Mark.SoFar),
    Vector.empty
  )

  /** A contest whose page tells how many objects were pictured, and not how many for the first
    * time.
    */
  private val Monuments = ActivityData(
    "monuments",
    "Example monuments",
    "contests",
    LocalDate.of(2025, 4, 1),
    LocalDate.of(2025, 4, 30),
    None,
    Vector.empty,
    Vector(figure("objects", 61), notKnown("objects_first")),
    Map.empty,
    Vector(Mark.Incomplete),
    Vector(
      "Line 4 of the register: which objects were pictured for the first time is not known: the " +
        "page has no table with a column \"2025 newly pictured\", which it has for its newest " +
        "year only",
      "Line 4 of the register: its objects are read from " +
        "https://commons.wikimedia.org/w/index.php?oldid=7001, the page's revision of " +
        "2025-05-02T09:30:15Z"
    )
  )

  private val ActivitiesOnly = ReportData(
    ReportData.Format,
    2025,
    Instant.parse("2025-06-01T12:00:00Z"),
    None,
    false,
    false,
    Completeness.Complete,
    false,
    None,
    Map("register" -> "ab12", "zone" -> "UTC", "language" -> "en"),
    Vector(Photos),
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector(RuleData("", "photo-person", "author", true)),
    None
  )

  /** The people of the marathon, which is a part of the photos. */
  private val UnderContests = Some(UnderOthersData(15, Vector("Contests")))

  /** With every mark, a figure that is not known and an activity that failed. */
  private val WholeYear = YearData(
    Some(152),
    365,
    Vector(
      TargetData(
        Some(2025),
        "participants",
        None,
        200,
        "method",
        figure("participants", 104, Mark.Incomplete, Mark.SoFar),
        Some(figure("participants", 110, Mark.Incomplete, Mark.SoFar)),
        Some(52),
        None
      ),
      TargetData(
        Some(2025),
        "new_editors",
        Some("training"),
        20,
        "exact",
        notKnown("new_editors", Mark.SoFar),
        Some(notKnown("new_editors", Mark.SoFar)),
        None,
        None
      ),
      TargetData(
        Some(2025),
        "files",
        None,
        500,
        "count",
        figure("files", 400),
        None,
        Some(80),
        None
      ),
      TargetData(
        Some(2025),
        "participants",
        Some("training"),
        40,
        "method",
        figure("participants", 30, Mark.SoFar),
        Some(figure("participants", 28, Mark.SoFar)),
        Some(75),
        UnderContests
      ),
      TargetData(
        Some(2025),
        "pages:wikipedia",
        None,
        1000,
        "count",
        figure("pages:wikipedia", 1100, Mark.Incomplete, Mark.SoFar),
        None,
        Some(110),
        None
      )
    ),
    Vector(
      PeopleData(
        "participants",
        figure("participants", 115, Mark.Incomplete, Mark.SoFar),
        figure("participants", 104, Mark.Incomplete, Mark.SoFar),
        figure("participants", 110, Mark.Incomplete, Mark.SoFar, Mark.SeeNotes)
      ),
      PeopleData(
        "new_editors",
        figure("new_editors", 40, Mark.AtLeast),
        notKnown("new_editors"),
        figure("new_editors", 40, Mark.AtLeast)
      ),
      PeopleData(
        "returning_editors",
        figure("returning_editors", 75, Mark.AtMost),
        notKnown("returning_editors"),
        figure("returning_editors", 70, Mark.AtMost)
      )
    ),
    Vector(
      ProgrammeData(
        "contests",
        "Contests",
        Some("content"),
        Some("Contests and campaigns"),
        "0.8",
        Vector(figure("participants", 80, Mark.Incomplete), figure("files", 400)),
        Some(
          Vector(
            InAllData(
              figure("participants", 80, Mark.Incomplete),
              Some(figure("participants", 100, Mark.Incomplete)),
              None
            ),
            InAllData(figure("files", 400), None, None)
          )
        )
      ),
      ProgrammeData(
        "training",
        "Training",
        Some("content"),
        None,
        "1",
        Vector(figure("participants", 15, Mark.SoFar), notKnown("files")),
        Some(
          Vector(
            InAllData(
              figure("participants", 30, Mark.SoFar),
              Some(figure("participants", 28, Mark.SoFar)),
              UnderContests
            ),
            InAllData(notKnown("files"), None, None)
          )
        )
      )
    ),
    Vector(
      DirectionData(
        "content",
        "Content",
        Vector("Contests", "Training"),
        "0.9",
        "0.5",
        "0.5",
        "10",
        Vector(figure("participants", 104, Mark.Incomplete, Mark.SoFar), figure("files", 400))
      )
    ),
    Vector(
      figure("organisers", 3),
      figure("pages_created:wikipedia", 50),
      figure("files", 400),
      figure("objects", 61),
      notKnown("objects_first", Mark.Incomplete)
    ),
    Vector(Mark.Incomplete, Mark.SoFar, Mark.SeeNotes),
    Vector("1 of the people counted for a part are not among those of its whole.")
  )

  private val Ready = ActivitiesOnly.copy(
    oldestAnswer = Some(Instant.parse("2025-05-31T12:00:00Z")),
    keptAnswers = true,
    completeness = Completeness.CountAgain,
    historyAllowed = true,
    historyVersion = Some("2025-05"),
    activities = Vector(Photos, Marathon, Monuments),
    notCounted = Vector(
      NotCountedData(
        "lost",
        "Example lost contest",
        Some("HttpError(503)"),
        Some(FailureKind.Wiki)
      ),
      NotCountedData("autumn", "Example autumn contest", None, None)
    ),
    elsewhere = Vector(ElsewhereData("winter", "Example winter contest", 2026)),
    notFollowed = Vector(
      NotCountedData(
        "photos",
        "Example photos",
        Some("HttpError(503)"),
        Some(FailureKind.Wiki)
      )
    ),
    comparisons = Vector(ComparisonData("photos", "photo-person", "uploader", "author", 101, 99)),
    rules = Vector(
      RuleData("", "photo-person", "uploader", false),
      RuleData("марафон", "new", "wiki:2", false),
      RuleData("", "year", "end", true)
    ),
    whole = Some(WholeYear)
  )

  private val OfActivities = Vector("activity-figures.tsv", "retention.tsv", "notes.txt")

  sample(
    "report-ready",
    ReportView.of(
      Some(Ready),
      Vector("accounts", "register"),
      Vector("report.wiki", "totals.tsv") ++ OfActivities,
      Vector("notes.txt", "people.tsv")
    )
  )

  /** Nothing failed, but the contest's page does not tell a number, which no count may give. */
  private val WithGaps = ActivitiesOnly.copy(
    completeness = Completeness.Gaps,
    historyAllowed = true,
    activities = Vector(Monuments),
    whole = Some(
      YearData(
        Some(152),
        365,
        Vector.empty,
        Vector.empty,
        Vector.empty,
        Vector.empty,
        Vector(figure("objects", 61), notKnown("objects_first", Mark.Incomplete)),
        Vector(Mark.Incomplete),
        Vector.empty
      )
    )
  )

  sample(
    "report-gaps",
    ReportView.of(
      Some(WithGaps),
      Vector.empty,
      Vector("report.wiki", "totals.tsv") ++ OfActivities,
      Vector.empty
    )
  )

  it should "have every mark in the sample of a report" in {
    val text = upickle.default.write((WholeYear, LiveSample.Report))
    for mark <- Mark.values do text should include(s"\"${mark.id}\"")
  }

  sample(
    "report-activities-only",
    ReportView.of(
      Some(ActivitiesOnly),
      Vector.empty,
      OfActivities,
      Vector.empty
    )
  )

  sample(
    "report-old",
    ReportView.of(
      None,
      Vector.empty,
      Vector("activity-figures.tsv", "notes.txt"),
      Vector.empty
    )
  )

  sample(
    "people",
    PeopleView(
      "марафон",
      Vector(
        PersonView("ExampleEditor", Metric.ReturningEditors.id),
        PersonView("ExampleSigner", Metric.NonEditors.id),
        PersonView("ExampleUser", Metric.NewEditors.id)
      )
    )
  )

  /** An account that the first value counts and the other does not. */
  private def compared(rule: RuleName, value: String, compare: String, detail: String) =
    ComparedView.of(
      Difference("photos", rule, "ExampleUser", value, compare, true, false, detail)
    )

  sample("undecided", UndecidedView(Some(1)))

  sample(
    "decisions",
    DecisionsView(
      version = "ab12",
      cards = Vector(
        CardView(
          "марафон",
          Some("Example marathon"),
          "training",
          Vector("uk.wikipedia"),
          RuleName.New.id,
          "ExampleUser",
          Vector(
            compared(
              RuleName.New,
              "wiki:0",
              "global:0",
              "registered 2025-01-26; unified account registered 2014-05-03"
            ),
            compared(
              RuleName.New,
              "wiki:0",
              "no-edits-before:0",
              "registered 2025-01-26; edited before 2025-01-25"
            )
          ),
          None,
          "",
          true,
          Vector.empty
        ),
        CardView(
          "photos",
          Some("Example photos"),
          "contests",
          Vector("commons.wikimedia"),
          RuleName.PhotoPerson.id,
          "ExampleEditor",
          Vector(compared(RuleName.PhotoPerson, "uploader", "author", "File:Example.jpg")),
          Some(Verdict.Count.word),
          "took the photos",
          true,
          Vector.empty
        ),
        CardView(
          "марафон",
          Some("Example marathon"),
          "training",
          Vector("uk.wikipedia"),
          RuleName.Named.id,
          "ExampleSigner",
          Vector(
            compared(RuleName.Named, "editors", "any-edit", "no edit on uk.wikipedia")
          ),
          None,
          "ask the organiser",
          false,
          Vector(
            EditorList("accounts", "people.txt", ""),
            EditorList("people-page", "Project:Example", "uk.wikipedia")
          )
        ),
        CardView(
          "gone",
          None,
          "",
          Vector.empty,
          RuleName.Improved.id,
          "ExampleGone",
          Vector.empty,
          Some(Verdict.LeaveOut.word),
          "a bot",
          true,
          Vector.empty
        )
      ),
      undecided = 1,
      notInFigures = true,
      hasMore = true,
      compares = true,
      keptAside = false,
      problems = Vector.empty
    )
  )

  sample(
    "report-held",
    HeldReportView(
      ReportView.of(
        Some(
          ActivitiesOnly.copy(
            completeness = Completeness.CountAgain,
            notCounted = Vector("contest", "training").map(id =>
              NotCountedData(
                id,
                s"Example $id",
                Some(Failure.Skipped.why),
                Some(FailureKind.Skipped)
              )
            )
          )
        ),
        Vector.empty,
        Vector.empty,
        Vector.empty
      ),
      Some(PartView(3, 3))
    )
  )

  sample("report-live", LiveReportView(3, ReportView.inMemory(LiveSample.Report, Vector.empty)))

  /** As many as the bot names before it tells how many more there are. */
  private lazy val TenArticles = (1 to 10).map(at => s"Example article $at").mkString("; ")

  /** Of an activity that asks for the sources of its edits with a hashtag, without rules. */
  sample(
    "decisions-tagged",
    DecisionsView(
      "ef56",
      Vector(
        CardView(
          "марафон",
          Some("Example marathon"),
          "training",
          Vector("uk.wikipedia"),
          RuleName.Tagged.id,
          "ExampleUser",
          Vector(
            compared(RuleName.Tagged, "tag", "source", s"$TenArticles; and 2 more")
          ),
          None,
          "",
          true,
          Vector.empty
        )
      ),
      undecided = 1,
      notInFigures = false,
      hasMore = false,
      compares = true,
      keptAside = false,
      problems = Vector.empty
    )
  )

  sample(
    "decisions-none",
    DecisionsView("", Vector.empty, 0, false, false, false, true, Vector.empty)
  )

  sample(
    "decisions-problems",
    DecisionsView(
      "cd34",
      Vector.empty,
      0,
      true,
      false,
      true,
      false,
      Vector(
        ProblemView(
          "report",
          "differences.tsv",
          Some("report-2025/local"),
          Some(5L),
          Some("decision"),
          "line 4 decides otherwise for this account, activity and rule"
        )
      )
    )
  )

  private val RoleIds = Role.values.toVector.map(_.id)

  /** The published report of a project of its own, as `act` leaves it. */
  private def ofPublished[A](act: PublishedFixture => A): A =
    val dir = Files.createTempDirectory("metrics").resolve("example-project")
    Files.createDirectory(dir)
    act(PublishedFixture(dir, None, () => Outcome.Done))

  private def done[A](answer: Either[PublishedRefusal, A]): A = answer.fold(
    why => throw IllegalStateException(why.toString),
    identity
  )

  private def viewOf(of: PublishedFixture): PublishedView =
    of.published.view(2025, of.handlers.problem(_, of.project.out(2025)))

  /** A finding on the figure of a programme, as the count gives them. */
  private def counted(
      kind: FindingKind,
      published: Option[Long],
      other: Option[Long],
      names: Vector[(String, Long)],
      remarks: Remark*
  ): PublishedFindingView = PublishedFindingView.of(
    new PublishedFinding(
      kind,
      Part.Result,
      Level.Programme,
      Some("Example photos"),
      Some(PublishedFixture.Fairs),
      Some("files"),
      published,
      other,
      names,
      Some(s"${PublishedFixture.Tab}!B2"),
      Vector.empty,
      remarks.toVector,
      published.map(_ => PublishedFixture.Photos).toVector
    )
  )

  sample(
    "published",
    ofPublished { of =>
      done(of.published.read(2025)): Unit
      val read = viewOf(of)
      val walks = PairRequest(
        read.names.version,
        read.figuresVersion,
        ProgrammeName("Example walks", None),
        Some(Vector())
      )
      done(of.published.pair(2025, walks))
      val left = viewOf(of).findings.head
      val one = FindingRef(left.key, left.published, left.counted)
      val said = ExplainRequest("", Vector(one), "the walks are told apart")
      done(of.published.explain(2025, said))
      val view = viewOf(of)
      view.copy(
        compared = true,
        findings = view.findings ++ Vector(
          counted(
            FindingKind.Counted,
            Some(100),
            Some(140),
            Vector("Example talks" -> 40),
            Remark.UnderOthers(40, Vector("Example talks")),
            Remark.Bounded(Mark.AtLeast),
            Remark.SeeNotes
          ),
          counted(FindingKind.OnlyCounted, None, Some(12), Vector("files" -> 12)),
          counted(
            FindingKind.Coefficient,
            Some(100),
            Some(90),
            Vector.empty,
            Remark.Coefficients(BigDecimal("1"), BigDecimal("0.9")),
            Remark.Rounding(1, 10)
          )
        )
      )
    }
  )

  sample(
    "published-none",
    ofPublished { of =>
      of.write("project.json", """{"zone": "UTC", "language": "en"}""")
      of.write("published-2025.tsv", PublishedTable.write(Vector.empty) + "result\tyear\n")
      viewOf(of)
    }
  )

  private def readAnswers(of: PublishedFixture): ReadAnswer =
    done(of.published.read(2025)).copy(read = Some("00000000-0000-0000-0000-000000000001"))

  sample(
    "published-read",
    ofPublished { of =>
      import PublishedFixture.{Fairs, OfYear, Rows, Walks, row}
      done(of.published.read(2025)): Unit
      val read = viewOf(of)
      done(
        of.published.pairDirection(
          2025,
          DirectionPairRequest(
            read.names.version,
            read.figuresVersion,
            Fairs,
            Some(Some("contests"))
          )
        )
      )
      of.write("published-2025.tsv", of.text("published-2025.tsv").replace("\t200\t", "\t222\t"))
      of.gives(OfYear, PublishedFixture.Photos, Walks, Rows, row("Example fair", 5, "B5"))
      readAnswers(of)
    }
  )

  sample(
    "published-read-failed",
    ofPublished { of =>
      of.report.set((_, _, _) => Left(ReadProblem.Fetch(FetchProblem.NotNow)))
      done(of.published.read(2025))
    }
  )

  /** A project with the workbooks of a budget, of which nothing is kept yet. */
  private def ofBudget[A](act: BudgetFixture => A): A =
    val dir = Files.createTempDirectory("metrics").resolve("example-project")
    Files.createDirectory(dir)
    val of = BudgetFixture(dir, None)
    of.book("plan.xlsx", BudgetFixture.Plan)
    of.book("report.xlsx", BudgetFixture.Report)
    act(of)

  private def made[A](answer: Either[BudgetRefusal, A]): A =
    answer.fold(why => throw IllegalStateException(why.toString), identity)

  private def budgetOf(of: BudgetFixture): BudgetAnswer =
    of.budget.view(2026, of.handlers.problem(_, of.project.out(2026)))

  private def readBudget(
      of: BudgetFixture,
      file: String,
      fund: Option[String],
      fills: Fills
  ): BudgetPreviewAnswer =
    made(of.budget.read(BudgetReadRequest(BudgetFrom.File(file), None, 2026, fund, None, fills)))

  private def keepPlan(of: BudgetFixture): Unit =
    val read = readBudget(of, "plan.xlsx", None, Fills.Granted).read.getOrElse("")
    val fund = FundAsked(
      "Main",
      "USD",
      LocalDate.parse("2026-01-01"),
      LocalDate.parse("2027-12-31"),
      byYear = true
    )
    made(of.budget.keep(BudgetKeepRequest(read, Some(fund)))): Unit

  sample(
    "budget",
    ofBudget { of =>
      keepPlan(of)
      val read = readBudget(of, "report.xlsx", Some("main"), Fills.Reported).read.getOrElse("")
      made(of.budget.keep(BudgetKeepRequest(read, None))): Unit
      val line = BudgetLineRequest(
        budgetOf(of).version,
        2026,
        LineOf.Programmes(Vector("photos")),
        Some("week"),
        Some("Paid in two parts")
      )
      made(of.budget.setLine("main", "example-contests", line))
      // Sums that somebody typed: the parts of a line, and the total, are others now.
      of.write(
        "budget/lines.tsv",
        of.text("budget/lines.tsv").replace("350.25", "340.25").replace("\t300\t", "\t410\t")
      )
      val rooms = NotRead("Budget overview: Example rooms", Reason.NotAmount)
      val money =
        PublishedMoney(2026, Some("USD"), Vector.empty, Some(BigDecimal("812.30")), Vector(rooms))
      of.write(
        "published-2026.json",
        ReadingFile.write(
          ReadingFile(
            2026,
            BudgetFixture.Now,
            "",
            None,
            Vector.empty,
            Some(Vector.empty),
            Some(money)
          )
        )
      )
      val before = budgetOf(of)
      val parts = before.shown.flatMap(_.findings).filter(_.line.isDefined)
      made(
        of.budget.explain(
          BudgetExplainRequest(
            before.explainedVersion,
            2026,
            parts.map(one => BudgetFindingRef(one.key, one.sum, one.other)),
            "A prize was returned"
          )
        )
      )
      budgetOf(of)
    }
  )

  /** A table of expenses of the fund, with its columns and what is said of them. */
  private def tableOf(file: String, columns: ColumnsView): ExpenseTableAsked =
    ExpenseTableAsked(file, None, Some("main"), Some("XXX"), Vector.empty, columns)

  sample(
    "budget-spent",
    ofBudget { of =>
      keepPlan(of)
      def version = budgetOf(of).version
      val rates = Vector(Rates.Typed("USD", "XXX", "2026", "40"))
      made(of.budget.setRates(RatesRequest(version, 2026, rates)))
      of.write(
        "expenses.tsv",
        "Date\tSum\tItem\n" +
          "2026-01-10\t4000\t1.1\n2026-01-20\t9000\tExample postage\n" +
          "2026-01-21\t500\tExample parcels\n2026-01-22\t200\tExample price\n" +
          "2026-01-23\t300\t2.1\n2026-01-20\t9000\tExample postage\n\t100\t2\n"
      )
      of.write("undated.csv", "Date;Sum;Item\n01/02/2026;5;2\n")
      val columns = BudgetFixture.Columns
      made(
        of.budget.setTables(
          ExpenseTablesRequest(
            "",
            2026,
            Vector(tableOf("expenses.tsv", columns), tableOf("undated.csv", columns))
          )
        )
      )
      val pairs = Vector("Example parcels" -> Some("example-postage"))
      made(of.budget.setPairs(LinePairsRequest(version, 2026, "main", pairs)))
      val move = MoveAsked(
        "main",
        LocalDate.parse("2026-01-31"),
        "example-lessons",
        "example-prizes",
        "50.5",
        "More prizes"
      )
      made(of.budget.addMove(MoveRequest(version, 2026, move)))
      budgetOf(of)
    }
  )

  sample(
    "budget-move-tried",
    stated { of =>
      val move = MoveAsked(
        "main",
        LocalDate.parse("2026-01-31"),
        "example-prizes",
        "example-lessons",
        "50.5",
        ""
      )
      made(of.budget.tryMove(MoveRequest(budgetOf(of).version, 2026, move)))
    }
  )

  /** A bank's statement whose payments are put on lines: one divided, one not from a grant. */
  private def stated[A](use: BudgetFixture => A): A = ofBudget { of =>
    keepPlan(of)
    of.write(
      "statement.csv",
      "Day;Sum;To whom;What for;Document;Account;Payee account\n" +
        "2026-01-10;400;Example shop;Prizes;11;XX00EXAMPLE1;XX00EXAMPLE2\n" +
        "2026-01-12;90;Example courier;Parcels;12;XX00EXAMPLE1;XX00EXAMPLE3\n" +
        "2026-01-20;60;Example courier;Parcels;13;XX00EXAMPLE1;XX00EXAMPLE3\n" +
        "2026-01-21;5;Example bank;Fee;14;XX00EXAMPLE1;XX00EXAMPLE4\n"
    )
    of.write(
      "later.csv",
      "Day;Sum;To whom;What for;Document;Account;Payee account\n" +
        "2026-01-20;60;Example courier;Parcels;13;XX00EXAMPLE1;XX00EXAMPLE3\n"
    )
    val columns = BudgetFixture.Columns.copy(
      date = "Day",
      line = None,
      payments = Some("positive"),
      payee = Some("To whom"),
      purpose = Some("What for"),
      document = Some("Document"),
      ownAccount = Some("Account"),
      otherAccount = Some("Payee account")
    )
    val tables = Vector("statement.csv", "later.csv").map(
      ExpenseTableAsked(_, None, Some("main"), Some("USD"), Vector.empty, columns)
    )
    made(of.budget.setTables(ExpenseTablesRequest("", 2026, tables)))
    def paid(day: String, amount: Int, document: String) = NumberedPayment(
      PaymentId.of(LocalDate.parse(day), Money(amount, "USD"), document),
      Nth.Only
    )
    def on(key: String, category: Option[String], part: Option[BigDecimal]) = PaymentPartAsked(
      Some(LineAsked("main", Some(2026), key)),
      isOfNoGrant = false,
      category.flatMap(CategoryKey.read),
      part
    )
    val payments = Vector(
      paid("2026-01-10", 400, "11") ->
        Vector(
          on("example-prizes", Some("prizes"), Some(350)),
          on("example-postage", None, Some(50))
        ),
      paid("2026-01-12", 90, "12") -> Vector(on("example-postage", Some("postage"), None)),
      paid("2026-01-21", 5, "14") -> Vector(PaymentPartAsked(None, isOfNoGrant = true, None, None))
    )
    made(of.budget.setPayments(PaymentsRequest("", 2026, Some("en"), payments)))
    use(of)
  }

  sample("budget-statement", stated(budgetOf))

  sample("budget-payments", stated(_.budget.payments(2026, of => fail(of.message))))

  /** What a few payments that a person ticked come to, one of them received. */
  sample(
    "budget-payment-sums",
    PaidSumsView.of(
      Vector((60, "USD", "13"), (90, "USD", "12"), (25, "EUR", "15"), (-20, "USD", "16")).map {
        (amount, currency, document) =>
          NumberedPayment(
            PaymentId.of(LocalDate.parse("2026-01-20"), Money(amount, currency), document),
            Nth.Only
          )
      }
    )
  )

  /** A second fund with the lines of the plan, of whose spending no table tells anything. */
  sample(
    "budget-missing",
    stated { of =>
      val read = readBudget(of, "plan.xlsx", None, Fills.Granted).read.getOrElse("")
      val camp = FundAsked(
        "Camp",
        "USD",
        LocalDate.parse("2026-01-01"),
        LocalDate.parse("2026-12-31"),
        byYear = true
      )
      made(of.budget.keep(BudgetKeepRequest(read, Some(camp)))): Unit
      budgetOf(of)
    }
  )

  private def headings(file: String, sheet: Option[String]): ExpenseHeadingsAnswer =
    ofBudget { of =>
      of.write(
        "expenses.csv",
        "Date;Sum;Item\n01/02/2026;1.500;1.1\n03/02/2026;2.500;1.2\n"
      )
      made(of.budget.headings(ExpenseHeadingsRequest(file, sheet, None, None)))
    }

  sample("budget-headings", headings("expenses.csv", None))

  sample("budget-headings-problem", headings("plan.xlsx", Some("Expenses")))

  sample(
    "budget-problems",
    ofBudget { of =>
      keepPlan(of)
      of.write("budget/lines.tsv", of.text("budget/lines.tsv").replace("400.5", "much"))
      budgetOf(of)
    }
  )

  sample(
    "budget-read",
    ofBudget { of =>
      keepPlan(of)
      val line = BudgetLineRequest(
        budgetOf(of).version,
        2026,
        LineOf.Programmes(Vector("photos")),
        Some("week"),
        None
      )
      made(of.budget.setLine("main", "example-contests", line))
      readBudget(of, "report.xlsx", Some("main"), Fills.Reported)
        .copy(read = Some("00000000-0000-0000-0000-000000000001"))
    }
  )

  sample(
    "budget-read-new",
    ofBudget(
      readBudget(_, "plan.xlsx", None, Fills.Granted)
        .copy(read = Some("00000000-0000-0000-0000-000000000001"))
    )
  )

  sample(
    "budget-read-refused",
    ofBudget { of =>
      val several = Vector(BudgetFixture.Plan, BudgetFixture.Plan.copy(name = "Budget 2026 (2)"))
      of.book("plan.xlsx", several*)
      readBudget(of, "plan.xlsx", None, Fills.Granted)
    }
  )

  sample(
    "budget-offered",
    BudgetOfferedAnswer(
      Vector(
        OfferedSheetView(
          "https://docs.google.com/spreadsheets/d/Example_Sheet-1/edit",
          Some("Example 2026 budget"),
          Vector("the budget"),
          Vector(LinkedFrom.Grant.id, LinkedFrom.Report.id),
          Vector("Budget 2026", "Report 2026"),
          None
        ),
        OfferedSheetView(
          "https://docs.google.com/spreadsheets/d/Example_Sheet-2/edit",
          None,
          Vector.empty,
          Vector(LinkedFrom.Grant.id),
          Vector.empty,
          Some(BudgetProblemView.of(FetchProblem.NotPublic.reason))
        )
      ),
      Vector(NotReadView.of(NotRead(LinkedFrom.Report.id, Reason.OtherHost)))
    )
  )

  // Both sides take the same addresses.
  sample("addresses", Map("taken" -> LinksSpec.Taken, "refused" -> LinksSpec.Refused))

  sample(
    "words",
    Words(
      roles = RoleIds,
      problemRoles = (RoleIds ++ Vector(
        ProblemView.Report,
        ProblemView.Names,
        ProblemView.Published,
        ProblemView.Budget,
        ProblemView.Other
      )),
      runStates = Vector(
        RunView.Idle,
        RunView.Counting,
        RunView.Stopping,
        RunView.Writing,
        RunView.Ended
      ),
      activityStates = Vector(
        RunActivity.Waiting,
        RunActivity.Reading,
        RunActivity.Counting,
        RunActivity.Listed,
        RunActivity.Counted,
        RunActivity.Failed,
        RunActivity.PutOff,
        RunActivity.Skipped
      ),
      runStages = RunStage.values.toVector.map(_.id),
      progressUnits = Vector(ProgressView.Activities, ProgressView.Percent),
      activitySteps = ActivityStep.values.toVector.map(_.id),
      activityStepStates = StepState.values.toVector.map(ActivityStepView.stateOf),
      stepKinds = Vector(
        StepView.UserPages,
        StepView.Files,
        StepView.Download,
        StepView.Count,
        StepView.LaterEdits
      ),
      runEnds = Vector(
        RunView.Done,
        RunView.Incomplete,
        RunView.Refused,
        RunView.DecisionsDiffer,
        RunView.NoHistory,
        RunView.NoReplicas,
        RunView.Stopped,
        RunView.Failed,
        RunView.Held,
        RunView.NothingCounted
      ),
      reportStates = Vector(ReportView.Ready, ReportView.Old),
      reportFiles = Engine.OpenFiles.filterNot(_ == ReportData.FileName),
      inputs = Fingerprint.Keys,
      marks = Mark.values.toVector.map(_.id),
      completeness = Completeness.values.toVector.map(_.id),
      failures = FailureKind.values.toVector.map(_.id),
      peopleCountAs = Report.PeopleCountAs.map(_.id),
      decisionRules = Decisions.Rules.map(_.id),
      verdicts = Verdict.values.toVector.map(_.word),
      foundKinds = FoundView.Kinds,
      listSources =
        Vector(Register.PeopleCategorySource, Register.PeoplePageSource, Register.AccountsSource),
      publishedParts = Part.values.toVector.map(PublishedTable.word),
      publishedLevels = Level.values.toVector.map(PublishedTable.word),
      publishedSourceKinds = PublishedSourceView.Kinds,
      cannotReadPublished = PublishedView.CannotRead,
      findingKinds = FindingKind.values.toVector.map(_.id),
      findingNames = NamesAre.values.toVector.map(_.id),
      remarkKinds = RemarkView.Kinds,
      notReadReasons = Reason.values.toVector.map(_.id),
      readStates = ReadAnswer.States,
      readAsks = ReadAnswer.AsksFor,
      readDocuments = ReadProblemView.Documents,
      readReasons = ReadProblemView.Reasons,
      budgetFills = FillsView.All,
      budgetSourceKinds = BudgetSourceView.Kinds,
      budgetChecks = BudgetCheck.values.toVector.map(_.id),
      pageNotCompared = PageNotCompared.values.toVector.map(_.id),
      linkedFrom = LinkedFrom.values.toVector.map(_.id),
      budgetProblemReasons = BudgetProblemView.Reasons,
      spentNotCompared = SpentNotCompared.values.toVector.map(_.id),
      unusedReasons = UnusedReason.values.toVector.map(_.id),
      expenseColumns = ExpenseHeadingView.Columns,
      expenseQuestions = ExpenseQuestionView.Questions,
      expenseProblems = ExpenseProblemView.Problems,
      expenseNotes = ExpenseNoteView.Notes,
      expenseFilesProblems = ExpenseTablesView.FilesProblems,
      separators = ColumnsView.Separators,
      paymentKinds = ColumnsView.PaymentKinds,
      dateOrders = ColumnsView.DateOrders,
      trueDateKinds = ColumnsView.TrueDateKinds,
      decimals = ColumnsView.Decimals,
      changedNumberKinds = ChangedNumberView.Kinds
    )
  )
