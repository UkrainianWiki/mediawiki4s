package ua.org.wikimedia.mediawiki4s.bots.metrics.input

import java.time.LocalDate

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.tables.ReadError

class RuleBookSpec extends AnyFlatSpec with Matchers with EitherValues with InputFiles:

  private val Header = "rule\tscope\tvalue\tcompare"

  private def row(rule: String, scope: String, value: String, compare: String = ""): String =
    Vector(rule, scope, value, compare).mkString("\t")

  private def read(rows: String*): Checked[RuleBook] =
    val file = write(folder().resolve("rules.tsv"), Header +: rows)
    RuleBook.read(file, Set("marathon", "contest", "shared"), Set("content", "shared"), Map.empty)

  private def book(rows: String*): RuleBook = read(rows*).value

  private def errors(rows: String*): Vector[ReadError] = read(rows*).left.value

  private def places(problems: Vector[ReadError]): Vector[(Option[Long], Option[String])] =
    problems.map(problem => problem.line -> problem.column)

  private def activity(id: String, programme: String): Activity =
    val day = LocalDate.of(2025, 1, 1)
    Activity(id, "Example", programme, day, day, cohort = false, within = None, Vector.empty)

  "The built-in rules" should "be the design's" in {
    RuleBook.BuiltIn.of(activity("marathon", "content")) shouldBe RuleSet(
      Setting(PhotoPerson.Uploader, Vector.empty, builtIn = true),
      Setting(NewRule.Wiki(0), Vector.empty, builtIn = true),
      Setting(ImprovedRule.Added(RuleSet.CalibratedBytes), Vector.empty, builtIn = true),
      Setting(TaggedRule.Tag, Vector(TaggedRule.Source), builtIn = true),
      10,
      YearRule.End
    )
    RuleBook.BuiltIn.used shouldBe Vector(
      ("", "photo-person", "uploader", true),
      ("", "new", "wiki:0", true),
      ("", "improved", "added:1000", true),
      ("", "tagged", "tag", true),
      ("", "small-group", "10", true),
      ("", "year", "end", true)
    )
  }

  "A rule book" should "take the narrowest row, and leave an unset rule built in" in {
    val rules = book(
      row("new", "marathon", "wiki:2"),
      row("new", "", "global:0"),
      row("new", "content", "no-edits-before:7"),
      row("small-group", "content", "1")
    )

    val marathon = rules.of(activity("marathon", "content"))
    val ofProgramme = rules.of(activity("contest", "content"))
    val elsewhere = rules.of(activity("contest", "community"))

    marathon.newEditor.value shouldBe NewRule.Wiki(2)
    ofProgramme.newEditor.value shouldBe NewRule.NoEditsBefore(7)
    elsewhere.newEditor.value shouldBe NewRule.Global(0)
    marathon.smallGroup shouldBe 1
    elsewhere.smallGroup shouldBe 10
    marathon.improved shouldBe RuleSet.BuiltIn.improved
    marathon.photoPerson shouldBe RuleSet.BuiltIn.photoPerson
  }

  it should "read the values to compare, the winning row's only" in {
    val rules = book(
      row("new", "", "wiki:0", "global:0, no-edits-before:7,"),
      row("new", "marathon", "wiki:2"),
      row("photo-person", "", "uploader", "author"),
      row("improved", "", "net:500", "edits:3,added:100")
    )

    val contest = rules.of(activity("contest", "content"))

    contest.newEditor shouldBe
      Setting(NewRule.Wiki(0), Vector(NewRule.Global(0), NewRule.NoEditsBefore(7)), builtIn = true)
    contest.photoPerson shouldBe
      Setting(PhotoPerson.Uploader, Vector(PhotoPerson.Author), builtIn = true)
    contest.improved shouldBe Setting(
      ImprovedRule.Net(500),
      Vector(ImprovedRule.Edits(3), ImprovedRule.Added(100)),
      builtIn = false
    )
    rules.of(activity("marathon", "content")).newEditor.compare shouldBe empty
  }

  it should "tell every setting it uses, in the file's words" in {
    val rules = book(
      row("small-group", "content", "10"),
      row("photo-person", "", "author"),
      row("improved", "marathon", "edits:2")
    )

    rules.used shouldBe Vector(
      ("", "photo-person", "author", false),
      ("", "new", "wiki:0", true),
      ("", "improved", "added:1000", true),
      ("", "tagged", "tag", true),
      ("", "small-group", "10", true),
      ("", "year", "end", true),
      ("content", "small-group", "10", true),
      ("marathon", "improved", "edits:2", false)
    )
  }

  it should "give back each value's words" in {
    PhotoPerson.values.toVector.map(_.text) shouldBe Vector("uploader", "author")
    Vector(NewRule.Wiki(1), NewRule.Global(2), NewRule.NoEditsBefore(3)).map(_.text) shouldBe
      Vector("wiki:1", "global:2", "no-edits-before:3")
    Vector(ImprovedRule.Added(1), ImprovedRule.Net(2), ImprovedRule.Edits(3)).map(_.text) shouldBe
      Vector("added:1", "net:2", "edits:3")
  }

  it should "take the year that an activity counts in from the narrowest row" in {
    val rules = book(
      row("year", "marathon", "days"),
      row("year", "", "start"),
      row("year", "content", "end")
    )

    rules.of(activity("marathon", "content")).year shouldBe YearRule.Days
    rules.of(activity("contest", "content")).year shouldBe YearRule.End
    rules.of(activity("contest", "community")).year shouldBe YearRule.Start
    rules.used.filter((_, rule, _, _) => rule == "year") shouldBe Vector(
      ("", "year", "start", false),
      ("marathon", "year", "days", false),
      ("content", "year", "end", true)
    )
  }

  it should "refuse another year than those there are, and to compare two" in {
    val problems = errors(row("year", "", "both"), row("year", "marathon", "end", "days"))

    places(problems) shouldBe Vector(Some(2L) -> Some("value"), Some(3L) -> Some("compare"))
    problems.map(_.message) shouldBe Vector(
      "year is end, start or days",
      "year takes no compare: run the bot again with the other value and compare the two reports"
    )
  }

  it should "need no scope or compare column" in {
    val file = write(folder().resolve("rules.tsv"), Vector("rule\tvalue", "new\twiki:1"))

    val rules = RuleBook.read(file, Set.empty, Set.empty, Map.empty).value

    rules.of(activity("marathon", "content")).newEditor.value shouldBe NewRule.Wiki(1)
  }

  it should "tell every problem at once, by line and column" in {
    val problems = errors(
      row("named", "", "wiki:0"),
      row("new", "nothing", "wiki:-1"),
      row("small-group", "", "0", "1"),
      row("improved", "shared", "added:many", "net:1,size:2"),
      row("photo-person", "", "author"),
      row("photo-person", "", "uploader")
    )

    places(problems) shouldBe Vector(
      Some(2L) -> Some("rule"),
      Some(3L) -> Some("scope"),
      Some(3L) -> Some("value"),
      Some(4L) -> Some("value"),
      Some(4L) -> Some("compare"),
      Some(5L) -> Some("scope"),
      Some(5L) -> Some("value"),
      Some(5L) -> Some("compare"),
      Some(7L) -> Some("rule")
    )
    problems.map(_.file).distinct.map(_.endsWith("rules.tsv")) shouldBe Vector(true)
    problems.last.message should include("line 6")
  }

  it should "refuse a value of another rule, or without its number" in {
    val problems = errors(
      row("new", "", "uploader"),
      row("improved", "", "edits:0"),
      row("photo-person", "", "wiki:0"),
      row("small-group", "", "")
    )

    places(problems) shouldBe Vector(2L, 3L, 4L, 5L).map(line => Some(line) -> Some("value"))
  }

  it should "refuse a compare that repeats a value or names the row's own" in {
    val problems = errors(
      row("new", "", "wiki:0", "global:0,global:0"),
      row("improved", "", "added:100", "net:1,added:100"),
      row("photo-person", "", "author", "author")
    )

    places(problems) shouldBe Vector(2L, 3L, 4L).map(line => Some(line) -> Some("compare"))
  }

  it should "tell whether any row compares a value" in {
    RuleBook.BuiltIn.compares shouldBe false
    book(row("new", "", "global:0"), row("year", "", "days")).compares shouldBe false
    for compared <- Vector(
        row("new", "marathon", "wiki:2", "global:0"),
        row("photo-person", "", "uploader", "author"),
        row("improved", "content", "net:1", "edits:3"),
        row("tagged", "content", "source", "tag")
      )
    do book(row("small-group", "", "1"), compared).compares shouldBe true
  }

  it should "say that it cannot be read" in {
    val problems =
      RuleBook.read(folder().resolve("rules.tsv"), Set.empty, Set.empty, Map.empty).left.value

    places(problems) shouldBe Vector(None -> None)
  }

  it should "stop at a header without a column it needs" in {
    val file = write(folder().resolve("rules.tsv"), Vector("rule\tscope", "new\t"))

    RuleBook.read(file, Set.empty, Set.empty, Map.empty).left.value.map(_.column) shouldBe
      Vector(Some("value"))
  }
