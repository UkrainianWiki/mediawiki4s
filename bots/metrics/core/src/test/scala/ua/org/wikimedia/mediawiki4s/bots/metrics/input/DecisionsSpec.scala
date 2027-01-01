package ua.org.wikimedia.mediawiki4s.bots.metrics.input

import java.nio.charset.StandardCharsets.{UTF_16LE, UTF_8}
import java.nio.file.{Files, Path}
import java.time.LocalDate

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Report
import ua.org.wikimedia.mediawiki4s.tables.ReadError

class DecisionsSpec extends AnyFlatSpec with Matchers with EitherValues with InputFiles:

  private val Header = "activity\trule\taccount\tdecision\treason"

  private def row(
      account: String,
      decision: String,
      reason: String = "",
      activity: String = "contest",
      rule: String = "new"
  ): String = Vector(activity, rule, account, decision, reason).mkString("\t")

  private def readText(lines: Seq[String]): Checked[Vector[Decision]] =
    Decisions.read(write(folder().resolve("differences.tsv"), lines))

  private def read(rows: String*): Checked[Vector[Decision]] = readText(Header +: rows)

  private def errors(rows: String*): Vector[ReadError] = read(rows*).left.value

  private def decision(account: String, verdict: Verdict, reason: String = ""): Decision =
    Decision("contest", RuleName.New, account, Some(verdict), reason)

  private def note(account: String, reason: String): Decision =
    Decision("contest", RuleName.New, account, None, reason)

  private def difference(account: String, compare: String = "global:0"): Difference =
    Difference(
      "contest",
      RuleName.New,
      account,
      "wiki:0",
      compare,
      byValue = true,
      byCompare = false,
      "registered 2025-01-02"
    )

  "Decisions" should "be the rows with a decision or a reason, their accounts as the wiki writes them" in {
    val decisions = read(
      row("exampleUser", "count", "came from the course"),
      row("Undecided", ""),
      row("Asked", "", "ask the organiser"),
      row("User:Other_User", "leave-out", rule = "photo-person")
    ).value

    decisions shouldBe Vector(
      decision("ExampleUser", Verdict.Count, "came from the course"),
      note("Asked", "ask the organiser"),
      Decision("contest", RuleName.PhotoPerson, "Other User", Some(Verdict.LeaveOut), "")
    )
  }

  it should "find the columns by their header, a reason's among them" in {
    val decisions = readText(
      Vector("note\tdecision\taccount\trule\tactivity", "x\tcount\tExampleUser\timproved\tcontest")
    ).value

    decisions shouldBe
      Vector(Decision("contest", RuleName.Improved, "ExampleUser", Some(Verdict.Count), ""))
  }

  it should "make one of the same verdict twice, keeping each reason" in {
    val decisions = read(
      row("ExampleUser", "count"),
      row("exampleUser", "count", "a course"),
      row("ExampleUser", "count", "a course"),
      row("ExampleUser", "count", "asked")
    ).value

    decisions shouldBe Vector(decision("ExampleUser", Verdict.Count, "a course; asked"))
  }

  it should "make one of a verdict and a reason on another row" in {
    val decisions = read(
      row("ExampleUser", "", "ask the organiser"),
      row("ExampleUser", "count", "a course"),
      row("Other User", "leave-out"),
      row("Other User", "", "a bot")
    ).value

    decisions shouldBe Vector(
      decision("ExampleUser", Verdict.Count, "ask the organiser; a course"),
      decision("Other User", Verdict.LeaveOut, "a bot")
    )
  }

  it should "find verdicts that differ after a row with a reason only" in {
    val problems = errors(
      row("ExampleUser", "", "a note"),
      row("ExampleUser", "count"),
      row("ExampleUser", "leave-out")
    )

    problems.map(_.line) shouldBe Vector(Some(4L))
    problems.head.message should include("line 3")
  }

  it should "check a row with a reason only as any decision" in {
    val problems = errors(row("", "", "a note", rule = "small-group"))

    problems.map(_.column) shouldBe Vector(Some("rule"), Some("account"))
  }

  it should "tell every problem at once, quoting no account or reason" in {
    val problems = errors(
      row("ExampleUser", "Count", "secret reason"),
      row("", "count", activity = ""),
      row("ExampleUser", "count", rule = "small-group"),
      row("ExampleUser", "count", rule = "newest"),
      row("Other User", "count"),
      row("Other User", "leave-out", "secret reason")
    )

    problems.map(problem => problem.line -> problem.column) shouldBe Vector(
      Some(2L) -> Some("decision"),
      Some(3L) -> Some("activity"),
      Some(3L) -> Some("account"),
      Some(4L) -> Some("rule"),
      Some(5L) -> Some("rule"),
      Some(7L) -> Some("decision")
    )
    problems.last.message should include("line 6")
    problems.map(_.text).mkString should not include "secret"
    problems.map(_.message).mkString should not include "User"
  }

  it should "be none on an editor named, who can have a reason" in {
    val problems = errors(
      row("ExampleUser", "leave-out", rule = "named"),
      row("Other User", "count", rule = "named"),
      row("Third User", "", "asked", rule = "named")
    )
    problems.map(_.line) shouldBe Vector(Some(2L), Some(3L))
    problems.map(_.column).distinct shouldBe Vector(Some("decision"))
    problems.map(_.message).distinct shouldBe Vector("take the name off the list instead")
    read(row("ExampleUser", "", "asked", rule = "named")).value shouldBe
      Vector(Decision("contest", RuleName.Named, "ExampleUser", None, "asked"))
  }

  it should "stop at a header without a column it needs" in {
    val problems = readText(Vector("activity\trule\taccount", "contest\tnew\tExampleUser")).left

    problems.value.map(_.column) shouldBe Vector(Some("decision"))
  }

  "The table of differences" should "write each decision on its differences and keep the others" in {
    val table = Decisions.table(
      Vector(
        difference("ExampleUser"),
        difference("ExampleUser", "no-edits-before:0"),
        difference("Other User")
      ),
      Vector(decision("Gone", Verdict.LeaveOut, "a bot"), decision("ExampleUser", Verdict.Count))
    )

    table.linesIterator.toVector.map(_.split("\t", -1).toVector) shouldBe Vector(
      "activity rule account value compare by_value by_compare detail decision reason"
        .split(" ")
        .toVector,
      Vector("contest", "new", "ExampleUser", "wiki:0", "global:0", "yes", "no") ++
        Vector("registered 2025-01-02", "count", ""),
      Vector("contest", "new", "ExampleUser", "wiki:0", "no-edits-before:0", "yes", "no") ++
        Vector("registered 2025-01-02", "count", ""),
      Vector("contest", "new", "Other User", "wiki:0", "global:0", "yes", "no") ++
        Vector("registered 2025-01-02", "", ""),
      Vector("contest", "new", "Gone", "", "", "", "", "", "leave-out", "a bot")
    )
  }

  it should "keep a reason without a decision, also when its difference is gone" in {
    val table = Decisions.table(
      Vector(difference("ExampleUser")),
      Vector(note("ExampleUser", "ask"), note("Gone", "asked"))
    )

    table.linesIterator.toVector.drop(1).map(_.split("\t", -1).toVector.takeRight(2)) shouldBe
      Vector(Vector("", "ask"), Vector("", "asked"))
  }

  it should "change nothing when written again" in {
    val differences = Vector(
      difference("ExampleUser"),
      difference("ExampleUser", "no-edits-before:0"),
      difference("Other User").copy(detail = "one\ttwo\nthree")
    )
    val decisions = Vector(
      decision("ExampleUser", Verdict.Count, "a\tcourse\nin May"),
      note("Other User", "ask the organiser"),
      decision("Gone", Verdict.LeaveOut)
    )

    val table = Decisions.table(differences, decisions)

    val read = readText(table.linesIterator.toVector).value
    Decisions.table(differences, read) shouldBe table
  }

  it should "give its decisions back when read" in {
    val decisions = Vector(
      decision("ExampleUser", Verdict.Count, "a course"),
      decision("Gone", Verdict.LeaveOut)
    )
    val differences = Vector(
      difference("ExampleUser"),
      difference("ExampleUser", "no-edits-before:0"),
      difference("Other User")
    )

    val table = Decisions.table(differences, decisions)

    readText(table.linesIterator.toVector).value shouldBe decisions
  }

  private val Day = LocalDate.parse("2025-03-01")
  private val Failed =
    Activity("other-contest", "Example", "contests", Day, Day, cohort = false, None, Vector.empty)
  private val Mark = Report.mark(Vector(Failed))
  private val WholeHeader =
    "activity\trule\taccount\tvalue\tcompare\tby_value\tby_compare\tdetail\tdecision\treason"

  private val TwoValues = Vector(
    difference("ExampleUser"),
    difference("ExampleUser", "no-edits-before:0"),
    difference("Other User").copy(detail = "")
  )

  private def fileOf(text: String): Path =
    Files.writeString(folder().resolve("differences.tsv"), text, UTF_8)

  private def contents(text: String): DifferencesFile = Decisions.contents(fileOf(text)).value

  private def lines(all: String*): String = all.map(_ + "\n").mkString

  private def whole(account: String, cells: String*): String =
    (Vector("contest", "new", account) ++ cells).mkString("\t")

  private def cellsOf(file: DifferencesFile): Vector[Vector[String]] =
    file.text.linesIterator.toVector.drop(2).map(_.split("\t", -1).toVector)

  "The differences read whole" should "give a table of the bot back byte for byte" in {
    val written = Mark + Decisions.table(
      TwoValues,
      Vector(decision("ExampleUser", Verdict.Count), decision("Gone", Verdict.LeaveOut, "a bot"))
    )

    val file = contents(written)

    file.text shouldBe written
    file.mark shouldBe Mark
    file.differences shouldBe TwoValues
    file.decisions shouldBe Vector(
      decision("ExampleUser", Verdict.Count),
      decision("Gone", Verdict.LeaveOut, "a bot")
    )
    file.hasMore shouldBe false
  }

  it should "have no mark for a table without one" in {
    val written = Decisions.table(TwoValues, Vector.empty)

    val file = contents(written)

    file.mark shouldBe ""
    file.text shouldBe written
  }

  it should "take a file with only the columns it needs" in {
    val file = contents(
      lines("activity\trule\taccount\tdecision", "contest\tnew\texampleUser\tcount")
    )

    file.differences shouldBe empty
    file.decisions shouldBe Vector(decision("ExampleUser", Verdict.Count))
    file.hasMore shouldBe false
  }

  it should "read its accounts as the wiki writes them, in differences as in decisions" in {
    val file = contents(
      lines(
        WholeHeader,
        whole("User:example_user", "wiki:0", "global:0", "yes", "no", "", "count", "")
      )
    )

    file.differences.map(_.account) shouldBe Vector("Example user")
    file.decisions.map(_.account) shouldBe Vector("Example user")
  }

  it should "give no difference for a row that is no whole one, and say there is more" in {
    val rows = Vector(
      whole("ExampleUser", "wiki:0", "global:0", "perhaps", "no", "", "", ""),
      whole("ExampleUser", "wiki:0", "global:0", "yes", "", "", "count", ""),
      whole("ExampleUser", "", "global:0", "yes", "no", "", "", ""),
      whole("ExampleUser", "", "", "", "", "a detail alone", "", ""),
      whole("", "wiki:0", "global:0", "yes", "no", "", "", "")
    )

    for row <- rows do
      val file = contents(lines(WholeHeader, row))
      file.differences shouldBe empty
      file.hasMore shouldBe true
  }

  it should "keep the decision of a row whose difference is broken" in {
    val file = contents(
      lines(WholeHeader, whole("ExampleUser", "wiki:0", "", "", "", "", "count", "a course"))
    )

    file.decisions shouldBe Vector(decision("ExampleUser", Verdict.Count, "a course"))
  }

  it should "say there is more of a comment or a column of a person's own" in {
    val row = whole("ExampleUser", "wiki:0", "global:0", "yes", "no", "", "", "")
    val commented = lines(WholeHeader, "# mine", row)
    val noted = lines("# mine", WholeHeader, row)
    val second = lines(Mark.stripLineEnd, Mark.stripLineEnd, WholeHeader, row)
    val column = lines(s"$WholeHeader\tmine", s"$row\tx")
    val emptyColumn = lines(s"$WholeHeader\tmine")
    val unnamed = lines(WholeHeader, s"$row\tx")

    for text <- Vector(commented, noted, second, column, emptyColumn, unnamed) do
      contents(text).hasMore shouldBe true
    contents(lines(WholeHeader, s"$row\t")).hasMore shouldBe false
  }

  it should "say there is more of a row a person began" in {
    val began = Vector(
      "contest\t\tExampleUser",
      whole("ExampleUser"),
      "\t\tExampleUser",
      "ask the organiser",
      "  # mine",
      "\"# saved by a spreadsheet\"",
      "\tnew"
    )

    for row <- began do
      val file = contents(lines(WholeHeader, row))
      file.differences shouldBe empty
      file.decisions shouldBe empty
      file.hasMore shouldBe true
    contents(lines(WholeHeader, "\t\t\t\t", "   ")).hasMore shouldBe false
  }

  it should "take no notice of blank lines, a byte-order mark or CRLF line ends" in {
    val written = Mark + Decisions.table(TwoValues, Vector(note("Other User", "asked")))
    val windows = "\uFEFF" + written.replace("\n", "\r\n") + "\r\n\r\n"

    val file = contents(windows)

    file.mark shouldBe Mark
    file.text shouldBe written
    file.hasMore shouldBe false
  }

  it should "refuse what a count refuses, telling each problem" in {
    def problems(file: Path) =
      Decisions.contents(file).left.value.map(problem => problem.line -> problem.column)
    def of(all: String*) = problems(fileOf(lines(all*)))

    of(Header, row("ExampleUser", "leave-out", rule = "named")) shouldBe
      Vector(Some(2L) -> Some("decision"))
    of(Header, row("", "maybe", activity = "", rule = "newest")) shouldBe
      Vector("activity", "rule", "account", "decision").map(column => Some(2L) -> Some(column))
    of(Header, row("ExampleUser", "count"), row("ExampleUser", "leave-out")) shouldBe
      Vector(Some(3L) -> Some("decision"))
    of("activity\trule\taccount") shouldBe Vector(None -> Some("decision"))
    of("activity\trule\taccount\tdecision\tdecision") shouldBe
      Vector(None -> Some("decision"))
    problems(folder().resolve("differences.tsv")) shouldBe Vector(None -> None)
  }

  it should "keep a reason alone on a named editor" in {
    val file = contents(lines(Header, row("ExampleUser", "", "asked", rule = "named")))

    file.decisions shouldBe
      Vector(Decision("contest", RuleName.Named, "ExampleUser", None, "asked"))
  }

  "A decision made on the differences" should "be on every row of its account" in {
    val file = contents(Mark + Decisions.table(TwoValues, Vector.empty))

    val decided = file.decided(decision("ExampleUser", Verdict.LeaveOut))

    cellsOf(decided).map(cells => cells(2) -> cells(8)) shouldBe Vector(
      "ExampleUser" -> "leave-out",
      "ExampleUser" -> "leave-out",
      "Other User" -> ""
    )
    decided.text should startWith(Mark)
  }

  it should "replace the one before it in its place" in {
    val file = contents(
      Decisions.table(
        Vector.empty,
        Vector(decision("Gone", Verdict.LeaveOut), decision("Other User", Verdict.Count))
      )
    )

    val decided = file.decided(decision("Gone", Verdict.Count, "asked"))

    decided.decisions shouldBe Vector(
      decision("Gone", Verdict.Count, "asked"),
      decision("Other User", Verdict.Count)
    )
  }

  it should "leave the decisions of other rules and activities of the account" in {
    val others = Vector(
      decision("ExampleUser", Verdict.Count).copy(rule = RuleName.Improved),
      decision("ExampleUser", Verdict.Count).copy(activity = "other-contest")
    )
    val file = contents(Decisions.table(Vector.empty, others))

    val decided = file.decided(decision("ExampleUser", Verdict.LeaveOut))

    decided.decisions shouldBe others :+ decision("ExampleUser", Verdict.LeaveOut)
  }

  it should "add an account that the file does not have" in {
    val file = contents(Decisions.table(TwoValues, Vector.empty))

    val decided = file.decided(decision("Third User", Verdict.Count, "came"))

    decided.decisions shouldBe Vector(decision("Third User", Verdict.Count, "came"))
    contents(decided.text).decisions shouldBe decided.decisions
    contents(decided.text).differences shouldBe TwoValues
  }

  it should "drop the row of a decision cleared that has no difference" in {
    val file = contents(
      Decisions.table(TwoValues, Vector(decision("Gone", Verdict.LeaveOut, "a bot")))
    )

    val cleared = file.decided(Decision("contest", RuleName.New, "Gone", None, ""))

    cleared.decisions shouldBe empty
    cleared.text shouldBe Decisions.table(TwoValues, Vector.empty)
  }

  it should "keep a reason whose verdict is cleared" in {
    val file = contents(Decisions.table(TwoValues, Vector(decision("Gone", Verdict.Count))))

    val decided = file.decided(note("Gone", "ask"))

    decided.decisions shouldBe Vector(note("Gone", "ask"))
  }

  it should "write a reason's tabs and line breaks as spaces" in {
    val file = contents(Decisions.table(TwoValues, Vector.empty))

    val decided = file.decided(note("Other User", "one\ttwo\r\nthree\nfour"))

    val read = contents(decided.text)
    read.decisions shouldBe Vector(note("Other User", "one two  three four"))
    read.differences shouldBe TwoValues
    read.hasMore shouldBe false
  }

  it should "hold a reason as the file will" in {
    val file = contents(Decisions.table(TwoValues, Vector.empty))

    val decided = file.decided(note("Other User", " one\ttwo\n"))

    decided.decisions shouldBe Vector(note("Other User", "one two"))
    contents(decided.text) shouldBe decided
    file.decided(note("Other User", "\n\t")).decisions shouldBe empty
  }

  "The differences read from bytes" should "be those of the file, or its problems" in {
    val written = "\uFEFF" + Mark + Decisions.table(TwoValues, Vector(note("Gone", "asked")))
    val texts =
      Vector(written, written.replace("\n", "\r\n"), "", "activity\trule", Header + "\n\tx")

    for text <- texts do
      val file = fileOf(text)
      Decisions.contents(file, text.getBytes(UTF_8)) shouldBe Decisions.contents(file)
    val file = Files.write(folder().resolve("differences.tsv"), written.getBytes(UTF_16LE))
    val problems = Decisions.contents(file, Files.readAllBytes(file))
    problems shouldBe Decisions.contents(file)
    problems.left.value.map(_.message).mkString should include("is not UTF-8 text")
  }
