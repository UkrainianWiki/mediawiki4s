package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Instant, LocalDate}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.*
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
    verdicts: Vector[String]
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
      None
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
      Some("project.json does not hold the page's settings: correct it or delete it")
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
    true,
    Vector.empty,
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
          RunStage.Lists.id,
          2,
          4,
          ProgressView.Activities,
          45,
          Some(900),
          false,
          RunStage.values.toVector.map(_.id)
        )
      ),
      Some(StepView(StepView.Download, Some("example.tsv.bz2"), Some(240000000L))),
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
          false,
          Vector.empty,
          None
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
          false,
          Vector(
            ActivityStepView.of(StepAt(ActivityStep.Lists, 82000, Some(82000), StepState.Done)),
            ActivityStepView
              .of(StepAt(ActivityStep.Files, 31500, Some(82000), StepState.Doing))
              .copy(secondsLeft = Some(2400)),
            ActivityStepView.of(StepAt(ActivityStep.Accounts, 0, None, StepState.Waiting))
          ),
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
          false,
          Vector.empty,
          Some("monuments")
        )
      ),
      Places,
      None,
      false,
      Vector.empty,
      false,
      None,
      Some(3),
      false
    )
  )

  /** An activity without anything to tell but its `state`. */
  private def bare(id: String, name: String, programme: String, state: String): RunActivity =
    RunActivity(id, name, programme, state, None, None, None, None, false, Vector.empty, None)

  sample(
    "run-waits",
    RunView(
      RunView.Counting,
      Some(2025),
      Started,
      Some(
        ProgressView(
          RunStage.Lists.id,
          1,
          2,
          ProgressView.Activities,
          45,
          None,
          false,
          RunStage.values.toVector.map(_.id)
        )
      ),
      Some(StepView(StepView.Lists, None, None)),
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
      false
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
      false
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
          false,
          Vector.empty,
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
      false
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
    ReportView(
      ReportView.Ready,
      Some(Ready),
      Vector("accounts", "register"),
      Vector("report.wiki", "totals.tsv") ++ OfActivities,
      Vector("notes.txt", "people.tsv"),
      Vector.empty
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
    ReportView(
      ReportView.Ready,
      Some(WithGaps),
      Vector.empty,
      Vector("report.wiki", "totals.tsv") ++ OfActivities,
      Vector.empty,
      Vector.empty
    )
  )

  it should "have every mark in the sample of a report" in {
    val text = upickle.default.write((WholeYear, SoFar))
    for mark <- Mark.values do text should include(s"\"${mark.id}\"")
  }

  sample(
    "report-activities-only",
    ReportView(
      ReportView.Ready,
      Some(ActivitiesOnly),
      Vector.empty,
      OfActivities,
      Vector.empty,
      Vector.empty
    )
  )

  sample(
    "report-old",
    ReportView(
      ReportView.Old,
      None,
      Vector.empty,
      Vector("activity-figures.tsv", "notes.txt"),
      Vector.empty,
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

  sample(
    "decisions",
    DecisionsView(
      version = "ab12",
      cards = Vector(
        CardView(
          "марафон",
          "Example marathon",
          Vector("uk.wikipedia"),
          RuleName.New.id,
          "ExampleUser",
          Vector(
            ComparedView("wiki:0", "global:0", true, false, "registered 2025-01-26"),
            ComparedView("wiki:0", "no-edits-before:0", true, false, "edited before 2025-01-25")
          ),
          None,
          "",
          true
        ),
        CardView(
          "photos",
          "Example photos",
          Vector("commons.wikimedia"),
          RuleName.PhotoPerson.id,
          "ExampleEditor",
          Vector(ComparedView("uploader", "author", true, false, "Example.jpg")),
          Some(Verdict.Count.word),
          "took the photos",
          true
        ),
        CardView(
          "марафон",
          "Example marathon",
          Vector("uk.wikipedia"),
          RuleName.Named.id,
          "ExampleSigner",
          Vector(
            ComparedView("editors", "any edit", true, false, "no edit on uk.wikipedia")
          ),
          None,
          "ask the organiser",
          false
        ),
        CardView(
          "gone",
          "gone",
          Vector.empty,
          RuleName.Improved.id,
          "ExampleGone",
          Vector.empty,
          Some(Verdict.LeaveOut.word),
          "a bot",
          true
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
      ReportView(
        ReportView.Ready,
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
        Vector.empty,
        Vector.empty
      ),
      Some(PartView(3, 3))
    )
  )

  /** A figure of which something has still to be counted. */
  private def waiting(of: FigureData): FigureData =
    of.copy(marks = Vector(Mark.Incomplete, Mark.Waiting))

  private def waiting(of: YearData): YearData = of.copy(
    people = of.people.map(row =>
      row.copy(sum = waiting(row.sum), method = waiting(row.method), exact = waiting(row.exact))
    ),
    programmes = of.programmes.map(row =>
      row.copy(
        figures = row.figures.map(waiting),
        inAll = row.inAll.map(
          _.map(all => all.copy(figure = waiting(all.figure), exact = all.exact.map(waiting)))
        )
      )
    ),
    directions = of.directions.map(row => row.copy(figures = row.figures.map(waiting))),
    content = of.content.map(waiting),
    marks = Vector(Mark.Incomplete, Mark.Waiting)
  )

  /** The activities of `run-counting`, of which the photos alone are counted. */
  private val SoFar = Ready.copy(
    activities = Vector(Photos),
    notCounted = Vector("contest", "monuments", "training").map(id =>
      NotCountedData(
        id,
        s"Example $id",
        Some(Failure.Waiting.why),
        Some(FailureKind.Waiting),
        programme = Some(if id == "training" then "training" else "contests")
      )
    ),
    elsewhere = Vector.empty,
    notFollowed = Vector.empty,
    whole = Some(
      waiting(WholeYear).copy(
        targets = Vector(
          TargetData(
            Some(2025),
            "participants",
            None,
            200,
            "method",
            figure("participants", 100, Mark.Incomplete, Mark.Waiting),
            Some(figure("participants", 100, Mark.Incomplete, Mark.Waiting)),
            Some(50),
            None
          ),
          TargetData(
            Some(2025),
            "files",
            None,
            300,
            "count",
            figure("files", 400, Mark.Incomplete, Mark.Waiting),
            None,
            Some(133),
            None
          ),
          TargetData(
            Some(2025),
            "new_editors",
            Some("training"),
            20,
            "exact",
            notKnown("new_editors", Mark.Incomplete, Mark.Waiting),
            Some(notKnown("new_editors", Mark.Incomplete, Mark.Waiting)),
            None,
            None
          )
        ),
        notes = Vector.empty
      )
    )
  )

  sample("report-live", LiveReportView(3, ReportView.inMemory(SoFar, Vector.empty)))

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

  // Both sides take the same addresses.
  sample("addresses", Map("taken" -> LinksSpec.Taken, "refused" -> LinksSpec.Refused))

  sample(
    "words",
    Words(
      roles = RoleIds,
      problemRoles = (RoleIds ++ Vector(
        ProblemView.Report,
        ProblemView.Names,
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
        StepView.Lists,
        StepView.Download,
        StepView.Read,
        StepView.Count,
        StepView.LaterEdits
      ),
      runEnds = Vector(
        RunView.Done,
        RunView.Incomplete,
        RunView.Refused,
        RunView.NoHistory,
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
      verdicts = Verdict.values.toVector.map(_.word)
    )
  )
