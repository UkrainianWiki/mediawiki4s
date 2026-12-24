package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.file.Path
import java.time.{Instant, LocalDate, ZoneId}

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.tables.ReadError

class RegisterSpec extends AnyFlatSpec with Matchers with EitherValues with InputFiles:

  private val Header = Vector(
    "activity",
    "name",
    "programme",
    "start",
    "end",
    "wiki",
    "source",
    "value",
    "counts",
    "cohort",
    "within"
  )

  private val Wiki = "uk.wikipedia"

  private def row(
      activity: String,
      source: String = "category",
      value: String = "Category:Example",
      name: String = "Example",
      programme: String = "content",
      start: String = "2025-01-01",
      end: String = "2025-01-31",
      wiki: String = Wiki,
      counts: String = "",
      cohort: String = "",
      within: String = ""
  ): Vector[String] =
    Vector(activity, name, programme, start, end, wiki, source, value, counts, cohort, within)

  private def later(activity: String, source: String, value: String, counts: String) =
    row(activity, source, value, name = "", programme = "", start = "", end = "", counts = counts)

  private def register(in: Path, rows: Vector[String]*): Path =
    write(in.resolve("activities.tsv"), (Header +: rows).map(_.mkString("\t")))

  private def read(rows: Vector[String]*): Checked[Register] =
    Register.read(register(folder(), rows*))

  private def activities(rows: Vector[String]*): Vector[Activity] =
    read(rows*).value.activities

  private def readings(rows: Vector[String]*): Vector[Reading] =
    activities(rows*).flatMap(_.sources).map(_.reading)

  private def errors(rows: Vector[String]*): Vector[ReadError] = read(rows*).left.value

  private def lines(problems: Vector[ReadError]): Vector[Option[Long]] = problems.map(_.line)

  "A register" should "make one activity of the rows with one id" in {
    val read = activities(
      row("marathon", cohort = "yes"),
      later("marathon", "typed", "12", counts = "organisers")
    )

    read shouldBe Vector(
      Activity(
        "marathon",
        "Example",
        "content",
        LocalDate.of(2025, 1, 1),
        LocalDate.of(2025, 1, 31),
        cohort = true,
        within = None,
        Vector(
          Source(2, Wiki, Reading.Category("Category:Example", Listed.Auto)),
          Source(3, "", Reading.Typed(Metric.Organisers, 12))
        )
      )
    )
  }

  it should "keep the activities in the file's order, with their parts" in {
    val read = activities(row("national", within = "contest"), row("contest"))

    read.map(activity => activity.id -> activity.within) shouldBe
      Vector("national" -> Some("contest"), "contest" -> None)
  }

  it should "skip comments and ignore columns of the affiliate's own" in {
    val in = folder()
    val file = write(
      in.resolve("activities.tsv"),
      Vector(
        "# a comment",
        (Header :+ "note").mkString("\t"),
        "",
        (row("marathon") :+ "a note").mkString("\t")
      )
    )

    Register.read(file).value.activities.map(_.id) shouldBe Vector("marathon")
  }

  it should "read each source that names a wiki" in {
    readings(
      row("one", "category", " Category:Example ", counts = "created"),
      row("two", "template", "Template:Example", counts = "improved"),
      row("three", "people-category", "Category:Participants"),
      row("four", "people-page", "Project:Example")
    ) shouldBe Vector(
      Reading.Category("Category:Example", Listed.Created),
      Reading.Template("Template:Example", Listed.Improved),
      Reading.PeopleCategory("Category:Participants"),
      Reading.PeoplePage("Project:Example")
    )
  }

  it should "count a category or a template by the first revision unless told" in {
    readings(
      row("one", "category", "Category:Example"),
      row("two", "template", "Template:Example", counts = "auto")
    ) shouldBe Vector(
      Reading.Category("Category:Example", Listed.Auto),
      Reading.Template("Template:Example", Listed.Auto)
    )
  }

  it should "refuse rows that disagree, naming both lines" in {
    val problems =
      errors(row("marathon"), row("marathon", end = "2025-02-01"))

    lines(problems) shouldBe Vector(Some(3L))
    problems.map(_.column) shouldBe Vector(Some("end"))
    problems.head.message should include("line 2")
  }

  it should "refuse a later row that adds what the first did not say" in {
    val problems = errors(
      row("contest"),
      row("marathon"),
      row("marathon", cohort = "yes", within = "contest")
    )

    problems.map(_.column) shouldBe Vector(Some("cohort"), Some("within"))
  }

  it should "accept a later row that says the same" in {
    activities(row("marathon"), row("marathon", cohort = "no")).map(_.cohort) shouldBe
      Vector(false)
  }

  it should "tell every problem at once, in line order" in {
    val problems = errors(
      row("one", start = "25.01.2026"),
      row("two", source = "petscan"),
      row("three", start = "2025-02-01", end = "2025-01-01"),
      row("four", within = "nowhere"),
      row("five", "typed", "7", counts = "participants")
    )

    lines(problems) shouldBe Vector(2L, 3L, 4L, 5L, 6L).map(Some(_))
    problems.map(_.column) shouldBe
      Vector("start", "source", "end", "within", "counts").map(Some(_))
    problems(0).message shouldBe "start is not a date, as in 2025-01-31"
    problems(1).message should include("category, template, people-category")
    problems(3).message shouldBe "within is not the id of an activity"
  }

  it should "quote no cell, which may hold a name pasted into the wrong column" in {
    val name = "ExampleUser"
    val problems = errors(
      row("one", start = name, end = name),
      row("two", source = name),
      row("three", within = s"$name/2"),
      row(name, within = name),
      row("five", name = name, cohort = name, counts = name),
      row("five", "typed", name, name = "Example", counts = name),
      row("six", "wlx", name),
      row("seven", "accounts", name),
      row(name, name = "Other", within = name)
    )
    lines(problems).distinct shouldBe (2L to 10L).toVector.map(Some(_))
    problems.map(_.message).mkString("\n") should not include name
  }

  it should "need an id, and a name, a programme and dates on an activity's first row" in {
    val problems = errors(
      row(""),
      row("marathon", name = "", programme = "", start = "", end = ""),
      row("marathon")
    )

    problems.map(problem => problem.line -> problem.column) shouldBe Vector(
      Some(2L) -> Some("activity"),
      Some(3L) -> Some("name"),
      Some(3L) -> Some("programme"),
      Some(3L) -> Some("start"),
      Some(3L) -> Some("end")
    )
  }

  it should "write one wiki one way, however its id is typed" in {
    activities(row("one", wiki = "Uk.Wikipedia")).flatMap(_.sources).map(_.wiki) shouldBe
      Vector(Wiki)
  }

  it should "need a source and a value, and a wiki for a source that reads one" in {
    val problems = errors(
      row("one", source = ""),
      row("two", value = ""),
      row("three", "people-page", "Project:Example", wiki = ""),
      row("four", counts = "files", wiki = "")
    )

    problems.map(problem => problem.line -> problem.column) shouldBe Vector(
      Some(2L) -> Some("source"),
      Some(3L) -> Some("value"),
      Some(4L) -> Some("wiki"),
      Some(5L) -> Some("wiki"),
      Some(5L) -> Some("counts")
    )
  }

  it should "refuse a cohort other than yes, no or empty" in {
    errors(row("marathon", cohort = "maybe")).map(_.column) shouldBe Vector(Some("cohort"))
  }

  it should "read a hashtag on a wiki, which is then one of the activity's wikis" in {
    val read = activities(
      row("week", "hashtag", "#ExampleWeek"),
      later("week", "hashtag", "#ExampleWeek", counts = "auto"),
      later("week", "people-page", "Project:Example", counts = "")
        .updated(Header.indexOf("wiki"), "en.wikipedia")
    )
    val tag = Hashtag.of("#ExampleWeek").get
    read.flatMap(_.sources).map(_.reading).take(2) shouldBe
      Vector.fill(2)(Reading.Hashtag(tag))
    read.map(_.wikis) shouldBe Vector(Vector(Wiki))
  }

  it should "refuse a value that is no hashtag, one without a wiki, and counts for it" in {
    val problems = errors(
      row("one", "hashtag", "ExampleUser"),
      row("two", "hashtag", "#2026"),
      row("three", "hashtag", "#ExampleWeek", wiki = ""),
      row("four", "hashtag", "#ExampleWeek", counts = "created")
    )
    problems.map(_.column) shouldBe Vector("value", "value", "wiki", "counts").map(Some(_))
    problems.map(_.message).mkString should not include "ExampleUser"
  }

  it should "refuse a typed number of edits, saying why" in {
    val problems = errors(row("one", "typed", "3", counts = "edits"))
    problems.map(_.column) shouldBe Vector(Some("counts"))
    problems.head.message should include("only counted, for a hashtag")
  }

  it should "take a typed count of a metric that may be typed" in {
    readings(
      row("one", "typed", "0", counts = "pages_created:wikipedia"),
      row("two", "typed", "3", counts = "course_completed")
    ) shouldBe Vector(
      Reading.Typed(Metric.PagesCreated("wikipedia"), 0),
      Reading.Typed(Metric.Other("course_completed"), 3)
    )
  }

  it should "refuse a typed count without a metric or a whole number" in {
    val problems = errors(
      row("one", "typed", "3"),
      row("two", "typed", "3", counts = "ExampleUser"),
      row("three", "typed", "1.5", counts = "files"),
      row("four", "typed", "-1", counts = "files"),
      row("five", "typed", "1", counts = "returning_editors")
    )

    problems.map(_.column) shouldBe
      Vector("counts", "counts", "value", "value", "counts").map(Some(_))
    problems.map(_.message).mkString should not include "ExampleUser"
  }

  it should "refuse a measure of one's own named as a column of a report file" in {
    for name <- Vector("activity", "end", "final", "typed", "account", "reason") do
      val problems = read(row("one", "typed", "3", counts = name)).left.toOption.get
      problems.map(problem => problem.line -> problem.column) shouldBe
        Vector(Some(2L) -> Some("counts"))
  }

  it should "take typed new editors only with the editors typed for the same activity" in {
    val alone = errors(
      row("one", "typed", "3", counts = "new_editors"),
      row("two", "typed", "5", counts = "editors")
    )
    alone.map(problem => problem.line -> problem.column) shouldBe
      Vector(Some(2L) -> Some("counts"))

    readings(
      row("one", "typed", "5", counts = "new_editors"),
      later("one", "typed", "2", counts = "editors"),
      later("one", "typed", "3", counts = "editors")
    ) should have size 3
  }

  it should "refuse more new editors than editors typed, their rows added up" in {
    val problems = errors(
      row("one", "typed", "4", counts = "new_editors"),
      later("one", "typed", "5", counts = "editors"),
      later("one", "typed", "2", counts = "new_editors")
    )
    problems.map(problem => problem.line -> problem.column) shouldBe
      Vector(Some(4L) -> Some("value"))
  }

  it should "tell a wrong count of editors once" in {
    for wrong <- Vector("many", "-1") do
      val problems = errors(
        row("one", "typed", wrong, counts = "editors"),
        later("one", "typed", "2", counts = "new_editors")
      )
      problems.map(problem => problem.line -> problem.column) shouldBe
        Vector(Some(2L) -> Some("value"))
  }

  it should "refuse two activities that are parts of each other" in {
    val problems =
      errors(row("one", within = "two"), row("two", within = "one"), row("three", within = "one"))

    lines(problems) shouldBe Vector(Some(2L), Some(3L))
  }

  it should "tell every problem of one row" in {
    val problems = errors(
      row("one", "typed", "1.5", counts = "participants"),
      row("two", "category", "", counts = "maybe"),
      row("three", "template", "", counts = "maybe")
    )

    problems.map(problem => problem.line -> problem.column) shouldBe Vector(
      Some(2L) -> Some("counts"),
      Some(2L) -> Some("value"),
      Some(3L) -> Some("value"),
      Some(3L) -> Some("counts"),
      Some(4L) -> Some("value"),
      Some(4L) -> Some("counts")
    )
  }

  it should "read the accounts from the file beside it" in {
    val in = folder()
    write(
      in.resolve("guests.txt"),
      Vector("\uFEFFexampleUser", "", "# offline", "User:Other_User")
    )

    val read = Register.read(register(in, row("meetup", "accounts", "guests.txt"))).value

    read.activities.flatMap(_.sources) shouldBe
      Vector(
        Source(
          2,
          "",
          Reading.Accounts(in.resolve("guests.txt"), Vector("ExampleUser", "Other User"))
        )
      )
  }

  it should "take the people of each source as signed up, or as editors when told" in {
    val in = folder()
    val guests = write(in.resolve("guests.txt"), Vector("ExampleUser"))
    def read(counts: String) = Register
      .read(
        register(
          in,
          row("one", "people-category", "Category:Participants", counts = counts),
          row("two", "people-page", "Project:Example", counts = counts),
          row("three", "accounts", "guests.txt", counts = counts)
        )
      )
      .value
      .activities
      .flatMap(_.sources)
    for (counts, as) <- Vector("" -> PeopleAs.SignedUp, "editors" -> PeopleAs.Editors) do
      read(counts).map(_.reading) shouldBe Vector(
        Reading.PeopleCategory("Category:Participants", as),
        Reading.PeoplePage("Project:Example", as),
        Reading.Accounts(guests, Vector("ExampleUser"), as)
      )
    // Those of a file who signed up are looked up on no wiki of their own row.
    read("").map(_.wiki) shouldBe Vector(Wiki, Wiki, "")
    read("editors").map(_.wiki) shouldBe Vector(Wiki, Wiki, Wiki)
  }

  it should "refuse other counts for people, and a page of editors without a wiki" in {
    val in = folder()
    write(in.resolve("guests.txt"), Vector("ExampleUser"))
    val file = register(
      in,
      row("one", "people-category", "Category:Participants", counts = "auto"),
      row("two", "people-page", "Project:Example", counts = "new_editors"),
      row("three", "accounts", "guests.txt", counts = "ExampleUser"),
      row("four", "people-page", "Project:Example", wiki = "", counts = "editors"),
      row("five", "accounts", "guests.txt", wiki = "", counts = "editors")
    )
    val problems = Register.read(file).left.value
    problems.map(problem => problem.line -> problem.column) shouldBe Vector(
      Some(2L) -> Some("counts"),
      Some(3L) -> Some("counts"),
      Some(4L) -> Some("counts"),
      Some(5L) -> Some("wiki")
    )
    problems.head.message should include("counts is editors or empty for people")
    problems.map(_.message).mkString should not include "ExampleUser"
  }

  it should "have the wiki of editors named among the activity's, not that of who signed up" in {
    val in = folder()
    write(in.resolve("guests.txt"), Vector("ExampleUser"))
    val signUp = row("contest", "people-page", "Project:Example", wiki = "en.wikipedia")
    def wikis(rows: Vector[String]*) =
      Register.read(register(in, rows*)).value.activities.map(_.wikis)
    def named(wiki: String) =
      row("contest", "accounts", "guests.txt", wiki = wiki, counts = "editors")
    wikis(row("contest"), signUp, named("uk.wikisource")) shouldBe
      Vector(Vector(Wiki, "uk.wikisource"))
    wikis(signUp, named("")) shouldBe Vector(Vector("en.wikipedia"))
    wikis(named("")) shouldBe Vector(Vector.empty)
  }

  it should "name its own line for an accounts file it cannot read" in {
    val problems = errors(row("meetup", "accounts", "missing.txt"))

    lines(problems) shouldBe Vector(Some(2L))
    problems.map(_.file).head should endWith("activities.tsv")
  }

  it should "split a wlx source at the last colon, its folder beside the register" in {
    val in = folder()

    val read = Register.read(register(in, row("wlm", "wlx", "data/cache:wlm-XX"))).value

    read.activities.flatMap(_.sources).map(_.reading) shouldBe
      Vector(Reading.Wlx(in.resolve("data/cache"), "wlm-XX"))
    readings(row("wlm", "wlx", "/a:b:wlm-XX")) shouldBe
      Vector(Reading.Wlx(Path.of("/a:b"), "wlm-XX"))
  }

  it should "refuse a wlx source without a folder or a campaign" in {
    val problems = errors(
      row("one", "wlx", "cache"),
      row("two", "wlx", ":wlm-XX"),
      row("three", "wlx", "cache:")
    )

    problems.map(_.column) shouldBe Vector.fill(3)(Some("value"))
  }

  it should "say that it cannot be read" in {
    val problems = Register.read(folder().resolve("activities.tsv")).left.value

    lines(problems) shouldBe Vector(None)
  }

  it should "stop at a header without a column it needs" in {
    val file = write(folder().resolve("activities.tsv"), Vector("activity\tname", "one\tExample"))

    Register.read(file).left.value.map(_.column) shouldBe Vector(Some("programme"))
  }

  it should "give a year the activities that start in it" in {
    val register = read(row("new-year", start = "2025-12-20", end = "2026-01-10")).value

    register.of(2025).map(_.id) shouldBe Vector("new-year")
    register.of(2026) shouldBe empty
  }

  "A period" should "hold the activity's days in the zone, the last one included" in {
    val activity = activities(row("october", start = "2025-10-01", end = "2025-10-31")).head

    val period = Period.of(activity, ZoneId.of("Europe/Kyiv"))

    val from = Instant.parse("2025-09-30T21:00:00Z")
    val until = Instant.parse("2025-10-31T22:00:00Z")
    period shouldBe Period(from, until)
    period.contains(from) shouldBe true
    period.contains(from.minusSeconds(1)) shouldBe false
    period.contains(until.minusSeconds(1)) shouldBe true
    period.contains(until) shouldBe false
  }
