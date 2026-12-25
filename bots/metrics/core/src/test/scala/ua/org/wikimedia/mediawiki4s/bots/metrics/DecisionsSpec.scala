package ua.org.wikimedia.mediawiki4s.bots.metrics

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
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
