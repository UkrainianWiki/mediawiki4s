package ua.org.wikimedia.mediawiki4s.bots.metrics.input

import java.nio.file.{Files, Path}
import java.time.{Instant, LocalDate, ZoneId}

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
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

  it should "refuse an activity whose id starts with #, as the report's rows would be comments" in {
    // Such a row is itself a comment when it begins with the id, but not after a space.
    val problems =
      errors(row(" #photos"), row("contest"), later(" #photos", "typed", "12", "files"))

    problems.map(problem => (problem.line, problem.column)) shouldBe
      Vector((Some(2L), Some("activity")))
    problems.head.message shouldBe
      "an activity's id cannot start with #: its rows in the report's tables would be comments"
    activities(row("photos#1")).map(_.id) shouldBe Vector("photos#1")
  }

  it should "refuse a programme whose id starts with #, by the first row of each activity" in {
    val rows = Vector("photos", "contest").map(id => row(id).updated(2, "#x"))
    val problems = errors(rows*)

    problems.map(problem => (problem.line, problem.column)) shouldBe
      Vector((Some(2L), Some("programme")), (Some(3L), Some("programme")))
    problems.map(_.message).distinct shouldBe
      Vector("a programme's id cannot start with #: its row in the rules would be a comment")
    activities(row("photos").updated(2, "x#1")).map(_.programme) shouldBe Vector("x#1")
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
      row("six", "wlx", name, wiki = ""),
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
      row("four", "hashtag", "#ExampleWeek", counts = "created"),
      row("five", "hashtag", "#ExampleWeek", wiki = "commons.wikimedia", counts = "sources")
    )
    problems.map(_.column) shouldBe
      Vector("value", "value", "wiki", "counts", "counts").map(Some(_))
    problems.map(_.message).mkString should not include "ExampleUser"
  }

  it should "read a hashtag whose sources are asked for" in {
    val read = activities(
      row("week", "hashtag", "#ExampleWeek", counts = "sources"),
      row("other", "hashtag", "#ExampleWeek")
    )
    read.flatMap(_.sources).map(_.reading) shouldBe
      Vector(true, false).map(Reading.Hashtag(Hashtag.of("#ExampleWeek").get, _))
    read.map(_.asksForSources) shouldBe Vector(true, false)
  }

  it should "refuse a typed number of edits, saying why" in {
    for id <- Vector("edits_with_sources", "sources_added") do
      val refused = errors(row("one", "typed", "3", counts = id))
      refused.map(_.column) shouldBe Vector(Some("counts"))
      refused.head.message should include("only counted, for a hashtag with counts sources")
    val problems = errors(row("one", "typed", "3", counts = "edits"))
    problems.map(_.column) shouldBe Vector(Some("counts"))
    problems.head.message should include("only counted, for a hashtag")
  }

  it should "say what to do with a typed metric of pages without its project" in {
    def message(counts: String): String =
      val problems = errors(row("one", "typed", "3", counts = counts))
      problems.map(_.column) shouldBe Vector(Some("counts"))
      problems.head.message
    message("pages_validated") shouldBe
      "pages_validated is a metric of the bot's own, counted for proofread: give a measure of " +
      "your own another name"
    for name <- Vector("pages_created", "pages_improved") do
      message(name) shouldBe s"$name needs a project, as in $name:wikipedia"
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

  private val Statistics = "Commons:Wiki Loves Monuments in Exampleland/Statistics"

  private def wlx(activity: String, wiki: String = "commons.wikimedia"): Vector[String] =
    row(activity, "wlx", Statistics, wiki = wiki)

  it should "read the page of a wlx source, whose wiki is none of the people's" in {
    val alone = activities(wlx("photos")).head
    alone.sources.map(of => of.wiki -> of.reading) shouldBe
      Vector("commons.wikimedia" -> Reading.Wlx(Statistics))
    alone.wikis shouldBe empty
    alone.workWikis shouldBe empty
    alone.historyWikis shouldBe empty
    activities(row("photos"), wlx("photos")).map(_.wikis) shouldBe Vector(Vector(Wiki))
  }

  it should "refuse a wlx source without a wiki or a page" in {
    val problems = errors(wlx("one", wiki = ""), row("two", "wlx", "", wiki = "commons.wikimedia"))
    problems.map(of => (of.line, of.column)) shouldBe
      Vector((Some(2), Some("wiki")), (Some(3), Some("value")))
    problems.head.message shouldBe "wlx needs a wiki"
  }

  it should "refuse objects typed beside a wlx row, which counts them" in {
    val problems = errors(
      wlx("photos"),
      later("photos", "typed", "12", "objects"),
      later("photos", "typed", "3", "objects_first"),
      later("photos", "typed", "2", "organisers")
    )
    problems.map(of => (of.line, of.column)) shouldBe
      Vector((Some(3), Some("counts")), (Some(4), Some("counts")))
    problems.map(_.message) shouldBe Vector(
      "objects is counted by the wlx row of the activity: do not type it too",
      "objects_first is counted by the wlx row of the activity: do not type it too"
    )
    readings(wlx("photos"), row("other", "typed", "12", counts = "objects")) should have size 2
  }

  private val Scans = "uk.wikisource"

  private def proofread(value: String = "Project:Example", wiki: String = Scans): Vector[String] =
    row("scans", "proofread", value, wiki = wiki)

  private val People = later("scans", "people-page", "Project:People", "editors")

  it should "read the pages proofread of the works of a page, or of any work" in {
    val read = activities(proofread(), proofread("*"), People)
    read.head.sources.map(_.reading) shouldBe Vector(
      Reading.Proofread(Some("Project:Example")),
      Reading.Proofread(None),
      Reading.PeoplePage("Project:People", PeopleAs.Editors)
    )
    withClue("its wiki does not decide who is new: ")(read.head.wikis shouldBe Vector(Wiki))
    read.head.proofreadWikis shouldBe Vector(Scans)
    read.head.historyWikis shouldBe Vector(Wiki, Scans)
    read.head.editWikis shouldBe empty
  }

  it should "tell on which wikis a person looks at an account for each rule" in {
    val Commons = "commons.wikimedia"
    val all = activities(
      row("contest", wiki = Wiki),
      later("contest", "category", "Example photos", "").updated(5, Commons),
      later("contest", "template", "Example photo", "").updated(5, Commons),
      later("contest", "hashtag", "#ExampleWeek", "").updated(5, "en.wikipedia"),
      later("contest", "people-page", "Example", "editors").updated(5, "fr.wikipedia"),
      later("contest", "proofread", "*", "").updated(5, Scans)
    ).head

    all.wikisOn(RuleName.PhotoPerson) shouldBe Vector(Commons)
    all.wikisOn(RuleName.New) shouldBe all.wikis
    all.wikisOn(RuleName.Improved) shouldBe Vector(Wiki)
    all.wikisOn(RuleName.Tagged) shouldBe all.hashtagWikis
    all.wikisOn(RuleName.Named) shouldBe Vector("fr.wikipedia", Scans)
    withClue("a category of files on another wiki than Commons: ") {
      activities(row("files", wiki = Wiki)).head.wikisOn(RuleName.PhotoPerson) shouldBe Vector(Wiki)
    }
  }

  it should "tell which lists name its editors, a file by its bare name" in {
    val in = folder()
    Files.createDirectories(in.resolve("lists")): Unit
    write(in.resolve("lists/people.txt"), Vector("ExampleUser")): Unit
    val rows = Vector(
      row("contest", wiki = Wiki),
      later("contest", "people-page", "Project:Example", "editors").updated(5, Wiki),
      later("contest", "people-category", "Example people", "editors").updated(5, Wiki),
      later("contest", "accounts", "lists/people.txt", "editors").updated(5, ""),
      later("contest", "people-page", "Project:Signed up", "").updated(5, Wiki)
    )
    Register.read(register(in, rows*)).value.activities.head.editorLists shouldBe Vector(
      EditorList("people-page", "Project:Example", Wiki),
      EditorList("people-category", "Example people", Wiki),
      EditorList("accounts", "people.txt", "")
    )
  }

  it should "refuse pages proofread anywhere but on a Wikisource, or counted as something" in {
    val problems = errors(
      proofread(wiki = Wiki),
      People,
      later("scans", "proofread", "*", "editors").updated(5, Scans),
      proofread("").updated(0, "second"),
      People.updated(0, "second")
    )
    problems.map(of => (of.line, of.column)) shouldBe Vector(
      (Some(2), Some("wiki")),
      (Some(4), Some("counts")),
      (Some(5), Some("value"))
    )
    problems.head.message shouldBe "proofread needs a Wikisource, as in en.wikisource"
  }

  it should "refuse pages proofread without a row that gives editors" in {
    val signUp = later("scans", "people-page", "Project:People", "")
    val problems = errors(proofread(), signUp)
    problems.map(of => (of.line, of.column)) shouldBe Vector((Some(2), Some("source")))
    problems.head.message should include("names or finds its editors")
    for other <- Vector(
        later("scans", "category", "Category:Example", ""),
        later("scans", "hashtag", "#Example", ""),
        People
      )
    do readings(proofread(), other) should have size 2
  }

  it should "refuse the pages proofread typed too, and those validated typed anywhere" in {
    val typed = later("scans", "typed", "12", "pages_created:wikisource")
    val twice = errors(proofread(), People, typed)
    twice.map(of => (of.line, of.column)) shouldBe Vector((Some(4), Some("counts")))
    twice.head.message should include("do not type it too")
    readings(row("alone", "typed", "12", counts = "pages_created:wikisource")) should have size 1
    val validated = errors(row("alone", "typed", "12", counts = "pages_validated:wikisource"))
    validated.map(_.column) shouldBe Vector(Some("counts"))
    validated.head.message should include("only counted, for proofread")
  }

  it should "tell a value that cannot be a file's name at its row, without quoting it" in {
    val in = folder()
    val file = register(
      in,
      row("one", "accounts", "a\u0000b", wiki = ""),
      row("two", "accounts", "signed-up.txt", wiki = "")
    )
    write(in.resolve("signed-up.txt"), Vector("ExampleUser"))
    val problems = Register.read(file).left.value
    problems.map(of => (of.line, of.column, of.message)) shouldBe
      Vector((Some(2L), Some("value"), "value is not a file's name"))
    Register.accountFiles(file) shouldBe Vector(in.resolve("signed-up.txt"))
  }

  it should "say that it cannot be read" in {
    val problems = Register.read(folder().resolve("activities.tsv")).left.value

    lines(problems) shouldBe Vector(None)
  }

  it should "stop at a header without a column it needs" in {
    val file = write(folder().resolve("activities.tsv"), Vector("activity\tname", "one\tExample"))

    Register.read(file).left.value.map(_.column) shouldBe Vector(Some("programme"))
  }

  /** The rules with `value` for the rule `year` of everything. */
  private def byYear(value: String): RuleBook =
    val file = write(folder().resolve("rules.tsv"), Vector("rule\tvalue", s"year\t$value"))
    RuleBook.read(file, Set.empty, Set.empty, Map.empty).value

  private def register: Register =
    read(
      row("spring", start = "2026-03-01", end = "2026-03-31"),
      row("new-year", start = "2025-12-20", end = "2026-01-10"),
      row("long", start = "2024-12-31", end = "2026-01-01")
    ).value

  /** By year: which activities count in it, and which are left to which year. */
  private def chosen(rules: RuleBook): Map[Int, (Vector[String], Vector[(String, Int)])] =
    (2023 to 2027)
      .map { year =>
        val of = register.of(year, rules)
        year -> (of.activities.map(_.id), of.leftOut.map((activity, in) => activity.id -> in))
      }
      .filter { case (_, (counted, left)) => counted.nonEmpty || left.nonEmpty }
      .toMap

  it should "count an activity whole in the year of its last day, and tell the other years" in {
    chosen(RuleBook.BuiltIn) shouldBe Map(
      2024 -> (Vector.empty, Vector("long" -> 2026)),
      2025 -> (Vector.empty, Vector("new-year" -> 2026, "long" -> 2026)),
      2026 -> (Vector("spring", "new-year", "long"), Vector.empty)
    )
    chosen(byYear("end")) shouldBe chosen(RuleBook.BuiltIn)
    register.of(2026, RuleBook.BuiltIn).activities shouldBe register.activities
  }

  it should "count an activity whole in the year of its first day when the rule says so" in {
    chosen(byYear("start")) shouldBe Map(
      2024 -> (Vector("long"), Vector.empty),
      2025 -> (Vector("new-year"), Vector("long" -> 2024)),
      2026 -> (Vector("spring"), Vector("new-year" -> 2025, "long" -> 2024))
    )
  }

  it should "count a part with its outermost whole, whatever its own days and programme" in {
    val parts = read(
      row("whole", start = "2025-12-20", end = "2026-01-10"),
      row("part", start = "2025-12-20", end = "2025-12-31", programme = "talks", within = "whole"),
      row("inner", start = "2025-12-24", end = "2025-12-24", programme = "talks", within = "part"),
      row("last", start = "2026-01-02", end = "2026-01-03", within = "whole")
    ).value
    def years(rows: String*) =
      val file = write(folder().resolve("rules.tsv"), "rule\tscope\tvalue" +: rows)
      val rules = RuleBook.read(file, Set.empty, Set("content", "talks"), Map.empty).value
      Vector(2025, 2026).map { year =>
        val of = parts.of(year, rules)
        of.activities.map(_.id) -> of.leftOut.map((activity, in) => activity.id -> in)
      }
    val all = Vector("whole", "part", "inner", "last")
    val none = Vector.empty
    years("year\ttalks\tstart") shouldBe
      Vector(none -> all.take(3).map(_ -> 2026), all -> none)
    years("year\tcontent\tstart", "year\ttalks\tdays") shouldBe
      Vector(all -> none, none -> Vector("whole" -> 2025, "last" -> 2025))
    years("year\tcontent\tdays", "year\ttalks\tend") shouldBe
      Vector(all.take(3) -> none, Vector("whole", "last") -> none)
  }

  it should "count an activity in each of its years by its days there when the rule says so" in {
    val rules = byYear("days")
    chosen(rules) shouldBe Map(
      2024 -> (Vector("long"), Vector.empty),
      2025 -> (Vector("new-year", "long"), Vector.empty),
      2026 -> (Vector("spring", "new-year", "long"), Vector.empty)
    )
    def days(year: Int) =
      register.of(year, rules).activities.map(of => of.id -> Period.of(of, ZoneId.of("+02:00")))
    def period(from: String, until: String) =
      Period(Instant.parse(s"${from}T22:00:00Z"), Instant.parse(s"${until}T22:00:00Z"))
    days(2024) shouldBe Vector("long" -> period("2024-12-30", "2024-12-31"))
    days(2025) shouldBe Vector(
      "new-year" -> period("2025-12-19", "2025-12-31"),
      "long" -> period("2024-12-31", "2025-12-31")
    )
    days(2026) shouldBe Vector(
      "spring" -> period("2026-02-28", "2026-03-31"),
      "new-year" -> period("2025-12-31", "2026-01-10"),
      "long" -> period("2025-12-31", "2026-01-01")
    )
    withClue("the real first day, by which somebody is new: ") {
      register
        .of(2026, rules)
        .activities
        .map(Period.daysBefore(_, 0, ZoneId.of("+02:00")).toString) shouldBe
        Vector("2026-02-28T22:00:00Z", "2025-12-19T22:00:00Z", "2024-12-30T22:00:00Z")
    }
    withClue("one within a year is as the register has it: ")(
      register.of(2026, rules).activities.head shouldBe register.activities.head
    )
  }

  it should "give the years in which it counts an activity, a part with its whole" in {
    val read = activities(
      row("new-year", start = "2024-12-20", end = "2025-01-10"),
      row("part", start = "2024-12-20", end = "2024-12-31", within = "new-year"),
      row("spring", start = "2026-03-01", end = "2026-03-31")
    )
    val whole = Register(read)
    whole.years(RuleBook.BuiltIn) shouldBe Vector(2025, 2026)
    whole.years(byYear("start")) shouldBe Vector(2024, 2026)
    whole.years(byYear("days")) shouldBe Vector(2024, 2025, 2026)
    Register(Vector.empty).years(RuleBook.BuiltIn) shouldBe empty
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
