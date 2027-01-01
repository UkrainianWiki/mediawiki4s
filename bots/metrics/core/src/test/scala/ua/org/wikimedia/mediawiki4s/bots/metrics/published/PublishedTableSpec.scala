package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Checked
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles

class PublishedTableSpec extends AnyFlatSpec with Matchers with EitherValues with InputFiles:

  private val Header = "part\tlevel\tname\tdirection\tmetric\tfigure\tplace\tcomment\tsums\ttimes"

  private def file(text: String): Path =
    Files.writeString(folder().resolve("published-2025.tsv"), text, UTF_8)

  private def again(figures: PublishedFigure*): Vector[PublishedFigure] =
    PublishedTable.read(file(PublishedTable.write(figures.toVector))).value

  private def tsv(cells: String*): String = cells.mkString("\t")

  private def read(rows: String*): Checked[Vector[PublishedFigure]] =
    PublishedTable.read(file((Header +: rows).mkString("", "\n", "\n")))

  private def problems(rows: String*): Vector[(Option[Long], Option[String])] =
    read(rows*).left.value.map(problem => (problem.line, problem.column))

  private val OfYear = PublishedFigure(
    Part.Result,
    Level.Year,
    "",
    None,
    "editors",
    1200,
    "Participants, editors, organizers: Number of all editors",
    None,
    None
  )

  private val Photos = PublishedFigure(
    Part.Target,
    Level.Programme,
    "Example photos",
    Some("Example contests"),
    "pages:wikipedia",
    300,
    "2025 Plan!E5",
    None,
    None
  )

  private val Total = PublishedFigure(
    Part.Result,
    Level.Direction,
    "Example contests",
    Some("Example contests"),
    "editors",
    450,
    "2025 Results!C9",
    None,
    Some(
      PublishedSum(
        Vector("Example photos", "Example articles", "Example grants"),
        Vector("Example photos"),
        Some(BigDecimal("0.9")),
        Some(10)
      )
    )
  )

  private def summing(sum: PublishedSum): PublishedFigure = Total.copy(sum = Some(sum))

  "The published figures" should "be written as a table that a person can read" in {
    PublishedTable.write(Vector(OfYear, Photos, Total)) shouldBe Vector(
      Header,
      tsv(
        "result",
        "year",
        "",
        "",
        "editors",
        "1200",
        "Participants, editors, organizers: Number of all editors",
        "",
        "",
        ""
      ),
      tsv(
        "target",
        "programme",
        "Example photos",
        "Example contests",
        "pages:wikipedia",
        "300",
        "2025 Plan!E5",
        "",
        "",
        ""
      ),
      tsv(
        "result",
        "direction",
        "Example contests",
        "Example contests",
        "editors",
        "450",
        "2025 Results!C9",
        "",
        "Example photos; Example articles; Example grants; -Example photos",
        "0.9 to 10"
      )
    ).mkString("", "\n", "\n")
  }

  it should "be read back the same" in {
    val rows = Total.copy(level = Level.Rows, comment = Some("without the workshops"))
    again(OfYear, Photos, Total, rows) shouldBe Vector(OfYear, Photos, Total, rows)
    again() shouldBe empty
  }

  it should "have a comment on one line, a tab or a line break in it a space" in {
    again(Photos.copy(comment = Some("rounded\tup\nsee below\n"))) shouldBe
      Vector(Photos.copy(comment = Some("rounded up see below")))
    again(Photos.copy(comment = Some("\n"))) shouldBe Vector(Photos)
  }

  it should "read back a sum's names that hold its own marks" in {
    val names =
      Vector(
        "-Example photos",
        "Example; articles",
        """Example \; grants\""",
        "- Example",
        """\-A"""
      )
    val sum = PublishedSum(names, names.reverse, None, None)

    again(summing(sum)).flatMap(_.sum) shouldBe Vector(sum)
  }

  it should "read back a coefficient, a rounding, both or neither" in {
    val sums =
      for
        times <- Vector(None, Some(BigDecimal("0.65")))
        to <- Vector(None, Some(1), Some(100))
      yield PublishedSum(Vector("Example photos"), Vector.empty, times, to)

    sums.map(summing).flatMap(again(_)).flatMap(_.sum) shouldBe sums
  }

  it should "read back texts in quotation marks" in {
    val quoted = Photos.copy(
      name = "\"Example\"",
      comment = Some("\"Example\" photos and \"Example\"")
    )
    again(quoted) shouldBe Vector(quoted)
  }

  it should "be read as a spreadsheet program saves them" in {
    val saved = "\uFEFF" + Vector(
      Header,
      tsv(
        "result",
        "year",
        "",
        "",
        "editors",
        "\"1,200\"",
        "\"Participants, editors, organizers: Number of all editors\"",
        "\"see \"\"Example\"\", below\"",
        "",
        ""
      ),
      "\t\t\t\t\t\t\t\t\t"
    ).mkString("", "\r\n", "\r\n")

    PublishedTable.read(file(saved)).value shouldBe
      Vector(OfYear.copy(comment = Some("see \"Example\", below")))
  }

  it should "be read with every cell in quotation marks" in {
    def quoted(line: String) = line.split("\t", -1).map(cell => s"\"$cell\"").mkString("\t")
    val text = PublishedTable.write(Vector(OfYear, Photos, Total)).linesIterator.map(quoted)

    PublishedTable.read(file(text.mkString("\uFEFF", "\r\n", "\r\n"))).value shouldBe
      Vector(OfYear, Photos, Total)
  }

  it should "be read with the columns in another order, a column of a person's own and names after #" in {
    val text = Vector(
      "name\tmy note\tfigure\tpart\tlevel\tdirection\tmetric\tplace\tcomment\tsums\ttimes\t",
      tsv(
        "#1 example",
        "ask",
        "1\u00a0200",
        "target",
        "programme",
        "A",
        "files",
        "",
        "",
        "",
        "",
        ""
      )
    ).mkString("", "\n", "\n")

    PublishedTable.read(file(text)).value shouldBe Vector(
      PublishedFigure(
        Part.Target,
        Level.Programme,
        "#1 example",
        Some("A"),
        "files",
        1200,
        "",
        None,
        None
      )
    )
  }

  it should "tell a comment with a line break in quotation marks, whatever its second line is" in {
    val row = tsv("result", "rows", "Example contests", "", "files", "5", "", "\"see")
    problems(row, tsv("#1 example\"", "A; B", "0.9")).map((line, _) => line).distinct shouldBe
      Vector(Some(3L))
  }

  it should "tell a row with more cells than the header, but not with empty ones" in {
    val row = tsv("result", "year", "", "", "files", "1", "", "a", "", "")
    read(s"$row\t\t ").value should have size 1
    read(tsv("result", "year", "", "", "files", "1", "", "a", "b", "", "0.9"), row).left.value
      .map(problem => (problem.line, problem.message)) shouldBe
      Vector((Some(2L), "the row has more cells than the header has columns"))
  }

  it should "tell a project that the bot does not know" in {
    val told = read(
      tsv("result", "year", "", "", "pages:wikipidia", "1"),
      tsv("result", "year", "", "", "pages_created:wikipidia", "1"),
      tsv("result", "year", "", "", "pages_improved:wikidata", "1")
    ).left.value
    told.map(problem => (problem.line, problem.column)) shouldBe
      Vector((Some(2L), Some("metric")), (Some(3L), Some("metric")))
    told.map(_.message).filter(_.contains("wikipidia")) shouldBe empty
  }

  it should "be read as a person fills them in, spaces and all" in {
    read(
      tsv("result", "rows", "Example contests", "", "files", "1 200", "", "", " A ;- B; ", " 0.9 "),
      tsv("result", "rows", "Example contests", "", "editors", "0")
    ).value.map(figure => (figure.figure, figure.direction, figure.sum)) shouldBe Vector(
      (
        1200L,
        None,
        Some(PublishedSum(Vector("A"), Vector("B"), Some(BigDecimal("0.9")), None))
      ),
      (0L, None, None)
    )
  }

  it should "tell each cell that does not read, with its line" in {
    problems(
      tsv("results", "year", "", "", "files", "1"),
      tsv("result", "total", "", "", "files", "1"),
      tsv("result", "year", "", "", "photos", "1"),
      tsv("result", "year", "", "", "pages", "1"),
      tsv("result", "year", "", "", "", "1"),
      tsv("result", "year", "", "", "files", "1.5"),
      tsv("result", "year", "", "", "files", "-1"),
      tsv("result", "year", "", "", "files", ""),
      tsv("", "", "", "", "files", "many")
    ) shouldBe Vector(
      (Some(2L), Some("part")),
      (Some(3L), Some("level")),
      (Some(4L), Some("metric")),
      (Some(5L), Some("metric")),
      (Some(6L), Some("metric")),
      (Some(7L), Some("figure")),
      (Some(8L), Some("figure")),
      (Some(9L), Some("figure")),
      (Some(10L), Some("part")),
      (Some(10L), Some("level")),
      (Some(10L), Some("figure"))
    )
  }

  it should "tell a programme without a name, and a year with one" in {
    problems(
      tsv("result", "programme", "", "", "files", "1"),
      tsv("result", "year", "Example", "", "files", "1"),
      tsv("result", "year", "", "Example", "editors", "1")
    ) shouldBe Vector(
      (Some(2L), Some("name")),
      (Some(3L), Some("name")),
      (Some(4L), Some("direction"))
    )
  }

  it should "tell sums and coefficients that do not read" in {
    def row(metric: String, sums: String, times: String) =
      tsv("result", "rows", "Example contests", "", metric, "1", "", "", sums, times)
    problems(
      row("files", "A; -", ""),
      row("editors", "A", "0,9"),
      row("organisers", "A", "to 0"),
      row("partnerships", "A", "0.9 to"),
      row("participants", "", "0.9 to 10")
    ) shouldBe Vector(
      (Some(2L), Some("sums")),
      (Some(3L), Some("times")),
      (Some(4L), Some("times")),
      (Some(5L), Some("times")),
      (Some(6L), Some("sums"))
    )
  }

  it should "tell a total that is given again with its own name as its direction" in {
    for level <- Vector("direction", "rows") do
      val total = tsv("result", level, "Example contests", "", "files", "5", "2025 Results!H7")
      val named = tsv(
        "result",
        level,
        "Example contests",
        "Example contests",
        "files",
        "5",
        "2025 Results!H7"
      )
      read(total, named).left.value.map(_.message) shouldBe
        Vector("this figure is given on line 2 too")
  }

  it should "tell a figure of one cell that is given again, however the cell is written" in {
    def of(at: String) =
      tsv("result", "programme", "Example", "", "files", "5", s"2025 Results!$at")
    read(of("H5"), of("$h$5")).left.value.map(_.line) shouldBe Vector(Some(3L))
    read(of("H5"), of("H6")).value should have size 2
  }

  it should "tell a line for a figure that another line gives" in {
    val row = tsv("result", "programme", "Example photos", "A", "files", "5", "2025 Results!H5")
    val altered =
      tsv("result", "programme", "example  photos", "a", "files", "6", "2025 Results!H6")
    val found = read(row, tsv("result", "year", "", "", "files", "5"), altered).left.value

    found.map(problem => (problem.line, problem.message)) shouldBe
      Vector((Some(4L), "this figure is given on line 2 too"))
  }

  it should "tell it of a programme without a direction too, where the places are no cells" in {
    def row(place: String) =
      tsv("result", "programme", "Example photos", "", "files", "5", place)
    problems(row("p. 4"), row("p. 5")) shouldBe Vector((Some(3L), Some("figure")))
  }

  it should "keep a figure of the page beside that of the sheet, and one name in two directions" in {
    val sheet = OfYear.copy(place = "2025 Results!C2", figure = 1210)
    val target = OfYear.copy(part = Part.Target)
    val elsewhere = Photos.copy(direction = Some("Example grants"), place = "2025 Plan!E15")
    // Rows of which it is not known where their direction begins.
    val unsure = Vector(Photos, elsewhere).map(_.copy(direction = None))
    val all = Vector(OfYear, sheet, target, Photos, elsewhere) ++ unsure

    again(all*) shouldBe all
  }

  it should "keep two rows that a sheet tells apart by quotation marks alone" in {
    val quoted = Photos.copy(name = "\"Example photos\"", place = "2025 Plan!E6")
    again(Photos, quoted) shouldBe Vector(Photos, quoted)
  }

  it should "need every column, and be a file that can be read" in {
    PublishedTable
      .read(file(Header.stripSuffix("\ttimes") + "\n"))
      .left
      .value
      .map(_.message) shouldBe Vector("the header has no times column")
    PublishedTable.read(folder().resolve("none.tsv")).left.value.map(_.message) shouldBe
      Vector("the published figures cannot be read")
  }

  it should "quote no cell in a problem" in {
    val told = read(tsv("Mark", "Mark", "", "", "Mark", "Mark", "", "", "", "Mark")).left.value
    told should have size 5
    told.map(_.message).filter(_.contains("Mark")) shouldBe empty
  }

  "A figure" should "be known by the same id once it was written and read" in {
    val named = Photos.copy(name = "Example | photos", direction = Some("Example\\contests"))
    val all = Vector(OfYear, Photos, Total, named, Photos.copy(part = Part.Result))
    again(all*).map(PublishedTable.id) shouldBe all.map(PublishedTable.id)
    all.map(PublishedTable.id).distinct should have size all.size.toLong
    PublishedTable.id(
      Photos.copy(name = "example  PHOTOS", figure = 7, place = "2025 Plan!E9")
    ) shouldBe
      PublishedTable.id(Photos)
    PublishedTable.id(Photos.copy(place = "2025 Plan B!E5")) should not be PublishedTable.id(Photos)
  }

  "Two readings" should "differ by the figures that are new, gone or another" in {
    val more = Photos.copy(figure = 301)
    val files = Photos.copy(metric = "files")
    val moved = Total.copy(place = "2025 Results!C10", comment = Some("rounded"))
    PublishedTable.changes(Vector(OfYear, Photos, Total), Vector(files, more, moved)) shouldBe
      PublishedChanges(
        Vector(
          FigureChange(PublishedTable.id(files), None, Some(files)),
          FigureChange(PublishedTable.id(more), Some(Photos), Some(more)),
          FigureChange(PublishedTable.id(OfYear), Some(OfYear), None)
        ),
        1
      )
    val same = Vector(OfYear, Photos, Total)
    PublishedTable.changes(same, again(same*)) shouldBe PublishedChanges(Vector.empty, 0)
  }
