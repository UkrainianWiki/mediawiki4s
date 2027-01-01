package ua.org.wikimedia.mediawiki4s.bots.metrics.input

import java.nio.file.Path
import java.time.LocalDate

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.TargetsFile
import ua.org.wikimedia.mediawiki4s.tables.ReadError

class AffiliateSpec extends AnyFlatSpec with Matchers with EitherValues with InputFiles:

  private val ProgrammeHeader = "programme\tname\tdirection\toverlap"
  private val DirectionHeader = "direction\tname\tpeople\torganisers\tpartnerships\tpartnerships_to"
  private val TargetHeader = "year\tmetric\tprogramme\ttarget\tbasis"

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
        tsv("2025", "participants", "", "500", "exact"),
        tsv("2025", "pages_created:wikipedia", "campaigns", "0", "method"),
        tsv("2025", "participants", "training", "40", "")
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
        Target(2025, TargetMetric.Counted(Metric.Participants), None, 500, Basis.Exact),
        Target(
          2025,
          TargetMetric.Counted(Metric.PagesCreated("wikipedia")),
          Some("campaigns"),
          0,
          Basis.Method
        ),
        Target(2025, TargetMetric.Counted(Metric.Participants), Some("training"), 40, Basis.Method)
      )
    )
  }

  it should "read a target of a project's pages created and improved together" in {
    val rows = targets(
      tsv("2025", "pages:wikipedia", "", "1000", ""),
      tsv("2025", "pages_created:wikipedia", "", "400", "")
    )
    read(targets = rows).value.targets shouldBe Vector(
      Target(2025, TargetMetric.Pages("wikipedia"), None, 1000, Basis.Method),
      Target(2025, TargetMetric.Counted(Metric.PagesCreated("wikipedia")), None, 400, Basis.Method)
    )
    val problems = read(targets = targets(tsv("2025", "pages", "", "5", ""))).left.value
    places(problems) shouldBe Vector(at("targets", 2, "metric"))
    val again = targets(
      tsv("2025", "pages:wikipedia", "", "5", ""),
      tsv("2025", "pages:wikipedia", "", "6", "")
    )
    places(read(targets = again).left.value) shouldBe Vector(at("targets", 3, "metric"))
  }

  it should "take what an empty cell leaves unsaid" in {
    val affiliate = read(targets = targets(tsv("2025", "editors", "", "10", ""))).value

    affiliate.programmes shouldBe
      Vector(Programme("campaigns", "Campaigns", "content", 1, None))
    affiliate.directions shouldBe Vector(Direction("content", "Content", 1, 1, 1, 10))
    affiliate.targets shouldBe Vector(
      Target(2025, TargetMetric.Counted(Metric.Editors), None, 10, Basis.Method)
    )
    read().value.targets shouldBe empty
  }

  it should "refuse a misspelt programme column of the targets, naming the file and column" in {
    val problems = read(targets =
      Some(
        Vector(
          "year\tmetric\tprogram\ttarget\tbasis",
          tsv("2025", "editors", "campaigns", "10", "")
        )
      )
    ).left.value

    places(problems) shouldBe Vector(("targets.tsv", None, Some("programme")))
    problems.map(_.message) shouldBe Vector("the header has no programme column")
  }

  it should "tell how to mend targets without the column year, with a line as an example" in {
    val problems = read(targets =
      Some(Vector("metric\tprogramme\ttarget\tbasis", tsv("editors", "", "10", "")))
    ).left.value

    places(problems) shouldBe Vector(("targets.tsv", None, Some("year")))
    problems.map(_.message) shouldBe Vector(
      "there is no column year, the year that a target is for: put \"year\" first in the header " +
        "and the year first in every other line, as in \"2026 files contests 500 method\", with a " +
        "tab, not a space, between the parts"
    )
    withClue("a control character is escaped in a terminal: ")(
      problems.flatMap(_.message).filter(_.isControl) shouldBe empty
    )
  }

  it should "refuse a target without a year of four digits" in {
    val years = Vector("", "25", "02025", "+202", "year", "0999")
    val rows = years.zipWithIndex.map((year, n) => tsv(year, "files", "", n.toString, ""))
    // Those without a year are not told as given twice.
    val problems =
      read(targets = Some(TargetHeader +: rows :+ tsv("", "files", "", "1", ""))).left.value

    places(problems) shouldBe (2L to 8L).toVector.map(at("targets", _, "year"))
    val empty = "no year: write the year that the target is for, as in 2026"
    problems.head.message shouldBe empty
    problems.last.message shouldBe empty
    problems.slice(1, 6).map(_.message).distinct shouldBe
      Vector("year is a year of four digits, as in 2026")
  }

  it should "take one metric of one programme once a year" in {
    val both = targets(
      tsv("2025", "files", "campaigns", "1", ""),
      tsv("2026", "files", "campaigns", "2", ""),
      tsv("2025", "files", "campaigns", "3", "")
    )
    val problems = read(targets = both).left.value
    places(problems) shouldBe Vector(at("targets", 4, "metric"))
    problems.map(_.message) shouldBe Vector("the target is given on line 2 too")
    read(targets = both.map(_.init)).value.targets.map(_.year) shouldBe Vector(2025, 2026)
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
      targets(tsv("2025", "editors", "", "10", "")).map(noted)
    ).value

    affiliate shouldBe read(targets = targets(tsv("2025", "editors", "", "10", ""))).value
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
    val problems = read(targets = targets(tsv("2025", "edits", "", "5", ""))).left.value
    places(problems) shouldBe Vector(at("targets", 2, "metric"))
    problems.head.message should include("does not add this metric up")
  }

  it should "refuse a target that is not a whole number, or of a metric never added up" in {
    val problems = read(targets =
      targets(
        tsv("2025", "editors", "", "-1", ""),
        tsv("2025", "new_editors", "", "1.5", ""),
        tsv("2025", "files", "", "", ""),
        tsv("2025", "course_completed", "", "5", ""),
        tsv("2025", "pages_created", "", "5", ""),
        tsv("2025", "", "", "5", ""),
        tsv("2025", "objects", "", "5", "roughly")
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
      targets = targets(tsv("2025", "editors", "training", "10", ""))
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
        tsv("2025", "editors", "", "10", ""),
        tsv("2025", "editors", "campaigns", "10", ""),
        tsv("2025", "editors", "", "20", "exact")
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
      targets(tsv("2025", "editors", "campaigns", "10", ""))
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
        tsv("2025", secret, secret, secret, secret),
        tsv("2025", "example_person", "", "1", "")
      )
    ).left.value

    problems.size shouldBe 11
    problems.map(_.message).filter(_.toLowerCase.contains("person")) shouldBe empty
  }

  "The targets compared" should "be those of the year, unless another one is chosen" in {
    val file = Path.of("targets.tsv")
    val of = read(targets =
      targets(
        tsv("2025", "files", "", "1", ""),
        tsv("2026", "files", "", "2", ""),
        tsv("2026", "editors", "", "3", "")
      )
    ).value
    def counts(year: Int, chosen: Option[Int]) =
      of.comparedWith(year, TargetsFile(file, chosen)).value.targets.map(_.target)
    counts(2025, None) shouldBe Vector(1)
    counts(2026, Some(2026)) shouldBe Vector(2, 3)
    counts(2025, Some(2026)) shouldBe Vector(2, 3)
    withClue("never those of another year by itself: ")(counts(2027, None) shouldBe empty)
  }

  it should "be refused for a chosen year without any, naming the years there are" in {
    val file = Path.of("targets.tsv")
    def refused(rows: String*) = read(targets = Some(TargetHeader +: rows.toVector)).value
      .comparedWith(2025, TargetsFile(file, Some(2024)))
      .left
      .value
    val rows =
      Vector("2026", "2025").map(year => tsv(year, "files", "", "1", ""))
    refused(rows*) shouldBe Vector(
      ReadError(
        "targets.tsv",
        None,
        Some("year"),
        "there are no targets for 2024: the file has those for 2025, 2026"
      )
    )
    refused().map(_.message) shouldBe Vector("there are no targets for 2024: the file has none")
  }

  "The years of the targets" should "be told in order, whatever is wrong with other cells" in {
    val file = write(
      folder().resolve("targets.tsv"),
      Seq(TargetHeader, tsv("2026", "absent", "", "x", ""), "2025", "26", "2026\tfiles")
    )
    Affiliate.targetYears(file) shouldBe Vector(2025, 2026)
    Affiliate.targetYears(file.resolveSibling("missing.tsv")) shouldBe empty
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
