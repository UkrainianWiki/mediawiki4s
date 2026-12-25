package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import upickle.default.Writer

/** The words that stand for something in the answers, by the names of the web project's lists. */
private final case class Words(
    roles: Vector[String],
    problemRoles: Vector[String],
    runStates: Vector[String],
    activityStates: Vector[String],
    stepKinds: Vector[String],
    runEnds: Vector[String]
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
      Settings("Europe/Paris", "uk"),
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
      None
    )
  )

  sample("check-none", CheckView(Vector.empty, false, None))

  sample(
    "check-not-used",
    CheckView(
      Vector.empty,
      false,
      Some(NotUsedView(Vector("programmes.tsv", "targets.tsv"), Vector("directions.tsv")))
    )
  )

  sample("run-idle", RunView.NoCount)

  private val Started = Some(Instant.parse("2025-06-01T12:00:00Z"))

  sample(
    "run-counting",
    RunView(
      RunView.Counting,
      Some(2025),
      Started,
      Some(StepView(StepView.Download, Some("example.tsv.bz2"), Some(240000000L))),
      Vector(
        RunActivity("photos", "Example photos", RunActivity.Counted, None),
        RunActivity("contest", "Example contest", RunActivity.Listed, None),
        RunActivity("training", "Example training", RunActivity.Waiting, None)
      ),
      None,
      false,
      Vector.empty
    )
  )

  sample(
    "run-ended-incomplete",
    RunView(
      RunView.Ended,
      Some(2025),
      Started,
      None,
      Vector(
        RunActivity("photos", "Example photos", RunActivity.Counted, None),
        RunActivity("contest", "Example contest", RunActivity.Failed, Some("HttpError(503)"))
      ),
      Some(RunView.Incomplete),
      false,
      Vector("the report cannot be written: AccessDeniedException")
    )
  )

  sample("refusal", Refusal("a count is running, or something is being saved"))

  private val RoleIds = Role.values.toVector.map(_.id)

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
        RunActivity.Listed,
        RunActivity.Counted,
        RunActivity.Failed
      ),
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
        RunView.Failed
      )
    )
  )
