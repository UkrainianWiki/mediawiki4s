package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.file.Path
import java.time.LocalDate

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.tables.ReadError

class AffiliateSpec extends AnyFlatSpec with Matchers with EitherValues with InputFiles:

  private val ProgrammeHeader = "programme\tname\tdirection\toverlap"
  private val DirectionHeader = "direction\tname\tpeople\torganisers\tpartnerships\tpartnerships_to"
  private val TargetHeader = "metric\tprogramme\ttarget\tbasis"

  private def tsv(cells: String*): String = cells.mkString("\t")

  private val OneProgramme = Vector(ProgrammeHeader, tsv("campaigns", "Campaigns", "content", ""))
  private val OneDirection = Vector(DirectionHeader, tsv("content", "Content", "", "", "", ""))

  private def read(
      programmes: Vector[String] = OneProgramme,
      directions: Vector[String] = OneDirection,
      targets: Option[Vector[String]] = None
  ): Checked[Affiliate] =
    val in = folder()
    Affiliate.read(
      write(in.resolve("programmes.tsv"), programmes),
      write(in.resolve("directions.tsv"), directions),
      targets.map(write(in.resolve("targets.tsv"), _))
    )

  private def programmes(rows: String*): Vector[String] = ProgrammeHeader +: rows.toVector

  private def directions(rows: String*): Vector[String] = DirectionHeader +: rows.toVector

  private def targets(rows: String*): Option[Vector[String]] = Some(TargetHeader +: rows.toVector)

  private def places(problems: Vector[ReadError]): Vector[(String, Option[Long], Option[String])] =
    problems.map(problem =>
      (Path.of(problem.file).getFileName.toString, problem.line, problem.column)
    )

  private def at(file: String, line: Long, column: String) =
    (s"$file.tsv", Some(line), Some(column))

  "An affiliate" should "be read from its three files, in their order" in {
    val affiliate = read(
      programmes(
        tsv("campaigns", "Campaigns", "content", "0.6"),
        tsv("training", "Training", "people", "0")
      ),
      directions(
        tsv("content", "Content", "0.75", "0.5", "0.25", "5"),
        tsv("people", "People", "1", "1.0", "0", "1")
      ),
      targets(
        tsv("participants", "", "500", "exact"),
        tsv("pages_created:wikipedia", "campaigns", "0", "method"),
        tsv("participants", "training", "40", "")
      )
    ).value

    affiliate shouldBe Affiliate(
      Vector(
        Programme("campaigns", "Campaigns", "content", BigDecimal("0.6"), None),
        Programme("training", "Training", "people", BigDecimal(0), None)
      ),
      Vector(
        Direction(
          "content",
          "Content",
          BigDecimal("0.75"),
          BigDecimal("0.5"),
          BigDecimal("0.25"),
          5
        ),
        Direction("people", "People", BigDecimal(1), BigDecimal(1), BigDecimal(0), 1)
      ),
      Vector(
        Target(Metric.Participants, None, 500, Basis.Exact),
        Target(Metric.PagesCreated("wikipedia"), Some("campaigns"), 0, Basis.Method),
        Target(Metric.Participants, Some("training"), 40, Basis.Method)
      )
    )
  }

  it should "take what an empty cell leaves unsaid" in {
    val affiliate = read(targets = targets(tsv("editors", "", "10", ""))).value

    affiliate.programmes shouldBe
      Vector(Programme("campaigns", "Campaigns", "content", 1, None))
    affiliate.directions shouldBe Vector(Direction("content", "Content", 1, 1, 1, 10))
    affiliate.targets shouldBe Vector(Target(Metric.Editors, None, 10, Basis.Method))
    read().value.targets shouldBe empty
  }

  it should "refuse a misspelt programme column of the targets, naming the file and column" in {
    val problems = read(targets =
      Some(Vector("metric\tprogram\ttarget\tbasis", tsv("editors", "campaigns", "10", "")))
    ).left.value

    places(problems) shouldBe Vector(("targets.tsv", None, Some("programme")))
    problems.map(_.message) shouldBe Vector("the header has no programme column")
  }

  it should "refuse a misspelt column of numbers in the directions" in {
    val header = "direction\tname\tpeople\torganisers\tpartnership\tpartnerships_to"
    val problems =
      read(directions = Vector(header, tsv("content", "Content", "", "", "0.5", ""))).left.value

    places(problems) shouldBe Vector(("directions.tsv", None, Some("partnerships")))
  }

  it should "accept a column of the operator's own" in {
    def noted(lines: Vector[String]) =
      s"${lines.head}\tnote" +: lines.tail.map(line => s"$line\tchecked")

    val affiliate = read(
      noted(OneProgramme),
      noted(OneDirection),
      targets(tsv("editors", "", "10", "")).map(noted)
    ).value

    affiliate shouldBe read(targets = targets(tsv("editors", "", "10", ""))).value
  }

  it should "refuse a programme whose id starts with #" in {
    // Such a row is itself a comment when it begins with the id, but not after a space.
    val problems = read(programmes(tsv(" #x", "Campaigns", "content", ""))).left.value

    places(problems) shouldBe Vector(at("programmes", 2, "programme"))
    problems.map(_.message) shouldBe
      Vector("a programme's id cannot start with #: its row in the rules would be a comment")
  }

  it should "read the section of a programme where the file has the column" in {
    val rows = Vector(
      tsv("campaigns", "Campaigns", "Contests and campaigns", "content", ""),
      tsv("training", "Training", " ", "content", "")
    )
    val sectioned = read(programmes = "programme\tname\tsection\tdirection\toverlap" +: rows)

    sectioned.value.programmes.map(_.section) shouldBe Vector(Some("Contests and campaigns"), None)
    read().value.programmes.map(_.section) shouldBe Vector(None)
  }

  it should "give the places of its programmes by the order of the directions" in {
    val affiliate = Affiliate(
      Vector(
        Programme("b", "B", "second", 1, None),
        Programme("a", "A", "first", 1, Some("Meetings"))
      ),
      Vector(Direction("first", "First", 1, 1, 1, 10), Direction("second", "Second", 1, 1, 1, 10)),
      Vector.empty
    )

    affiliate.places shouldBe Vector(
      ProgrammePlace("a", "A", "first", "First", Some("Meetings")),
      ProgrammePlace("b", "B", "second", "Second", None)
    )
  }

  it should "refuse a coefficient that is not a number from 0 to 1" in {
    val problems = read(
      programmes(
        tsv("a", "A", "content", "1.01"),
        tsv("b", "B", "content", "-0.5"),
        tsv("c", "C", "content", "half"),
        tsv("d", "D", "content", "1e-1")
      ),
      directions(tsv("content", "Content", "2", "-1", "x", ""))
    ).left.value

    places(problems) shouldBe Vector(2L, 3L, 4L, 5L).map(at("programmes", _, "overlap")) ++
      Vector("people", "organisers", "partnerships").map(at("directions", 2, _))
    problems.map(_.message).filterNot(_.endsWith("from 0 to 1, as in 0.75")) shouldBe empty
  }

  it should "say to use a point where a coefficient has a comma" in {
    val problems =
      read(programmes(tsv("campaigns", "Campaigns", "content", "0,6"))).left.value

    places(problems) shouldBe Vector(at("programmes", 2, "overlap"))
    problems.map(_.message) shouldBe Vector("overlap has a comma: use a point, as in 0.75")
  }

  it should "refuse a partnerships_to below 1 or not whole" in {
    val problems = read(
      directions = directions(
        tsv("content", "Content", "", "", "", "0"),
        tsv("b", "B", "", "", "", "2.5"),
        tsv("c", "C", "", "", "", "ten")
      )
    ).left.value

    places(problems) shouldBe Vector(2L, 3L, 4L).map(at("directions", _, "partnerships_to"))
  }

  it should "refuse a target of the edits with a hashtag, which no year adds up" in {
    val problems = read(targets = targets(tsv("edits", "", "5", ""))).left.value
    places(problems) shouldBe Vector(at("targets", 2, "metric"))
    problems.head.message should include("does not add this metric up")
  }

  it should "refuse a target that is not a whole number, or of a metric never added up" in {
    val problems = read(targets =
      targets(
        tsv("editors", "", "-1", ""),
        tsv("new_editors", "", "1.5", ""),
        tsv("files", "", "", ""),
        tsv("course_completed", "", "5", ""),
        tsv("pages_created", "", "5", ""),
        tsv("", "", "5", ""),
        tsv("objects", "", "5", "roughly")
      )
    ).left.value

    places(problems) shouldBe Vector(
      at("targets", 2, "target"),
      at("targets", 3, "target"),
      at("targets", 4, "target"),
      at("targets", 5, "metric"),
      at("targets", 6, "metric"),
      at("targets", 7, "metric"),
      at("targets", 8, "basis")
    )
  }

  it should "refuse an unknown direction and an unknown programme of a target" in {
    val problems = read(
      programmes(tsv("campaigns", "Campaigns", "outreach", "")),
      targets = targets(tsv("editors", "training", "10", ""))
    ).left.value

    places(problems) shouldBe
      Vector(at("programmes", 2, "direction"), at("targets", 2, "programme"))
  }

  it should "refuse an id or a target given twice, naming the first line" in {
    val problems = read(
      programmes(
        tsv("campaigns", "Campaigns", "content", ""),
        tsv("campaigns", "Again", "content", "")
      ),
      directions(
        tsv("content", "Content", "", "", "", ""),
        tsv("content", "Again", "", "", "", "")
      ),
      targets(
        tsv("editors", "", "10", ""),
        tsv("editors", "campaigns", "10", ""),
        tsv("editors", "", "20", "exact")
      )
    ).left.value

    places(problems) shouldBe Vector(
      at("programmes", 3, "programme"),
      at("directions", 3, "direction"),
      at("targets", 4, "metric")
    )
    problems.map(_.message).filterNot(_.contains("line 2")) shouldBe empty
  }

  it should "tell an empty id, name or direction" in {
    val problems = read(
      programmes(tsv("", "", "", "1")),
      directions(tsv("", "", "1", "", "", ""))
    ).left.value

    places(problems) shouldBe Vector("programme", "name", "direction").map(
      at("programmes", 2, _)
    ) ++ Vector("direction", "name").map(at("directions", 2, _))
  }

  it should "not call a name unknown when its row has another problem" in {
    val problems = read(
      programmes(tsv("campaigns", "", "content", "")),
      directions(tsv("content", "Content", "2", "", "", "")),
      targets(tsv("editors", "campaigns", "10", ""))
    ).left.value

    places(problems) shouldBe
      Vector(at("programmes", 2, "name"), at("directions", 2, "people"))
  }

  it should "say which file cannot be read, and check no name against it" in {
    val in = folder()
    val problems = Affiliate
      .read(
        write(in.resolve("programmes.tsv"), OneProgramme),
        in.resolve("directions.tsv"),
        Some(in.resolve("targets.tsv"))
      )
      .left
      .value

    places(problems) shouldBe
      Vector(("directions.tsv", None, None), ("targets.tsv", None, None))
  }

  it should "need every column of each file in its header" in {
    def without(header: String, column: String) =
      Vector(header.split('\t').filterNot(_ == column).mkString("\t"))
    def missing(header: String, read: Vector[String] => Checked[Affiliate]) =
      header.split('\t').toVector.map { column =>
        read(without(header, column)).left.value.map(_.column) -> Vector(Some(column))
      }

    val cases = missing(ProgrammeHeader, read(_)) ++
      missing(DirectionHeader, lines => read(directions = lines)) ++
      missing(TargetHeader, lines => read(targets = Some(lines)))

    cases.map((found, _) => found) shouldBe cases.map((_, expected) => expected)
  }

  it should "quote no cell in a message" in {
    val secret = "Example Person"
    val problems = read(
      programmes(tsv("campaigns", "Campaigns", secret, secret)),
      directions(tsv("content", "Content", secret, secret, secret, secret)),
      targets(
        tsv(secret, secret, secret, secret),
        tsv("example_person", "", "1", "")
      )
    ).left.value

    problems.size shouldBe 11
    problems.map(_.message).filter(_.toLowerCase.contains("person")) shouldBe empty
  }

  "An affiliate's check of a register" should "tell each activity of an unknown programme" in {
    def activity(id: String, programme: String, line: Long) =
      val day = LocalDate.of(2025, 1, 1)
      val source = Source(line, "", Reading.Typed(Metric.Editors, 1))
      Activity(id, "Example", programme, day, day, cohort = false, None, Vector(source))
    val known = Set("campaigns", "courses")
    val file = Path.of("activities.tsv")

    val problems = Affiliate.unknownProgrammes(
      known,
      file,
      Vector(
        activity("first", "campaigns", 2),
        activity("second", "training", 3),
        activity("third", "other", 5)
      )
    )

    places(problems) shouldBe Vector(3L, 5L).map(at("activities", _, "programme"))
    problems.map(_.message).distinct shouldBe
      Vector("programme is not a programme of the programmes file")
    Affiliate.unknownProgrammes(
      known,
      file,
      Vector(activity("first", "campaigns", 2))
    ) shouldBe empty
  }
