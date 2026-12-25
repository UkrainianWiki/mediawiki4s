package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.attribute.FileTime
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.concurrent.{CountDownLatch, TimeUnit}

import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{
  Engine,
  FakeReads,
  HistorySource,
  InputFiles,
  Options,
  Outcome,
  RunEvent
}
import ua.org.wikimedia.mediawiki4s.bots.ui.{Guard, Method, Request, Response}
import ua.org.wikimedia.mediawiki4s.dumps.history.{HistoryFiles, HistorySite, HistoryStore}
import ua.org.wikimedia.mediawiki4s.tables.ReadError

class HandlersSpec extends AnyFlatSpec with Matchers with Eventually with InputFiles:

  private val LimitSeconds = 30L

  override implicit val patienceConfig: PatienceConfig =
    PatienceConfig(timeout = Span(LimitSeconds, Seconds))

  private val Now = Instant.parse("2025-06-01T12:00:00Z")
  private val JsonType = "application/json"

  private val Header =
    "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcounts\tcohort\twithin"

  private def typed(id: String, start: String, end: String): String =
    s"$id\t$id\tcontests\t$start\t$end\t\ttyped\t3\tfiles\t\t"

  private def accounts(id: String, file: String): String =
    s"$id\t$id\tcontests\t2025-03-10\t2025-03-20\t\taccounts\t$file\t\t\t"

  private val Page: Assets = path => Option.when(path.isEmpty)(Response.html(200, "<p>page</p>"))

  private final class Fixture(
      cannotCount: Option[String],
      body: (Options, RunEvent => Unit) => Outcome
  ):
    val dir: Path = Files.createDirectory(folder().resolve("example-project"))
    val project: ProjectFolder = ProjectFolder(dir, dir.resolveSibling("cache"))
    val workspace: Workspace = Workspace(body, () => Now)
    val handlers: Handlers = Handlers(project, workspace, cannotCount, () => Now, Page)

    def this() = this(None, (_, _) => Outcome.Done)

    def file(name: String, lines: String*): Path =
      val path = dir.resolve(name)
      Files.createDirectories(path.getParent)
      write(path, lines)

    def register(rows: String*): Path = file("activities.tsv", Header +: rows*)

    def request(
        method: Method,
        path: String,
        contentType: Option[String],
        body: String
    ): Response =
      handlers(
        Request(
          method,
          path.split("/").toVector.filter(_.nonEmpty),
          None,
          contentType,
          body.getBytes(UTF_8).toVector
        )
      )

    def get(path: String): Response = request(Method.Get, path, None, "")

    def post(path: String, body: String): Response =
      request(Method.Post, path, Some(JsonType), body)

    def put(path: String, body: String): Response =
      request(Method.Put, path, Some(JsonType), body)

    /** Counts 2025 with the real engine, on wikis that have nothing. */
    def count(keep: Boolean, history: Boolean): Unit =
      val store = HistoryStore(folder())
      val site = HistoryFiles(HistorySite(Map.empty).http, store)
      val options = project.options(2025, keep, history).fold(fail(_), identity)
      Engine(FakeReads(), HistorySource(site, store, _ => ()), _ => (), () => Now)
        .run(options) shouldBe Outcome.Done: Unit

    /** What the report of 2025 is told to differ in from the files of now. */
    def changed: Vector[String] = strings(status(get("api/reports/2025"), 200)("changed"))

    /** The files that make a report of the whole year. */
    def affiliate(): Unit =
      file("programmes.tsv", "programme\tname\tdirection\toverlap", "contests\tContests\td\t")
      file(
        "directions.tsv",
        "direction\tname\tpeople\torganisers\tpartnerships\tpartnerships_to",
        "d\tDirection\t\t\t\t"
      ): Unit

    /** Gives a file of the report of 2025 a time of change `seconds` after the count's. */
    def touch(name: String, seconds: Long): Unit =
      val report = dir.resolve("report-2025")
      val counted = Files.getLastModifiedTime(report.resolve("report.json")).toInstant
      Files.setLastModifiedTime(
        report.resolve(name),
        FileTime.from(counted.plusSeconds(seconds))
      ): Unit

  private def text(response: Response): String = String(response.body, UTF_8)

  private def json(response: Response): ujson.Value =
    response.contentType shouldBe "application/json; charset=utf-8"
    ujson.read(text(response))

  private def strings(of: ujson.Value): Vector[String] = of.arr.map(_.str).toVector

  private def why(response: Response): String = json(response)("why").str

  /** The answer to a GET of `path` as the server gives it to the guard, still encoded. */
  private def guarded(handlers: Handlers, path: String): Response =
    Guard("token", 1234, handlers)(
      "GET",
      s"/token/$path",
      Some("127.0.0.1:1234"),
      None,
      Right(Vector.empty)
    )

  private def status(response: Response, expected: Int): ujson.Value =
    withClue(text(response))(response.status shouldBe expected)
    json(response)

  "GET api/project" should "say what the folder has" in {
    val fixture = Fixture()
    import fixture.*
    register(typed("photos", "2023-03-10", "2023-03-20"))
    file("report-2023/notes.txt", "notes")
    val view = status(get("api/project"), 200)
    view("name").str shouldBe "example-project"
    view("settings") shouldBe ujson.Obj("zone" -> "UTC", "language" -> "en")
    view("settingsProblem") shouldBe ujson.Null
    view("languages").arr.map(_.str) shouldBe Vector("en", "uk")
    view("files").arr.map(f => (f("role").str, f("file").str, f("there").bool)) shouldBe
      Role.values.toVector.map(role => (role.id, role.file, role == Role.Register))
    view("years") shouldBe ujson.Arr(2023)
    view("reports") shouldBe ujson.Arr(2023)
    view("cannotCount") shouldBe ujson.Null
  }

  it should "offer no year without a register" in {
    val fixture = Fixture()
    fixture.file("report-2023/notes.txt", "notes")
    status(fixture.get("api/project"), 200)("years") shouldBe ujson.Arr()
  }

  it should "offer the reports' years and the current one for a register it cannot read" in {
    val fixture = Fixture()
    import fixture.*
    file("activities.tsv", "nothing")
    file("report-2023/notes.txt", "notes")
    status(get("api/project"), 200)("years") shouldBe ujson.Arr(2023, 2025)
    // So that its mistakes can be seen.
    status(post("api/check", """{"year": 2025}"""), 200)("problems").arr should not be empty
  }

  it should "tell why project.json holds no settings, and why it cannot count" in {
    val fixture = Fixture(Some("set the contact first"), (_, _) => Outcome.Done)
    fixture.file("project.json", "nothing")
    val view = status(fixture.get("api/project"), 200)
    view("settingsProblem").str should startWith("project.json does not hold")
    view("cannotCount").str shouldBe "set the contact first"
  }

  "PUT api/project/settings" should "save them and give the project" in {
    val fixture = Fixture()
    import fixture.*
    val view = status(put("api/project/settings", """{"zone": "UTC", "language": "uk"}"""), 200)
    view("settings")("language").str shouldBe "uk"
    project.settings shouldBe Settings("UTC", "uk")
  }

  it should "refuse wrong settings with 422" in {
    val fixture = Fixture()
    val refused = fixture.put("api/project/settings", """{"zone": "Nowhere", "language": "en"}""")
    status(refused, 422)
    why(refused) should startWith("the time zone")
  }

  it should "not save while a count runs" in {
    val (held, open) = (CountDownLatch(1), CountDownLatch(1))
    val fixture = Fixture(
      None,
      (_, _) =>
        held.countDown()
        // Through the interrupt, so that the answer to the stop finds it still running.
        try open.await()
        catch case _: InterruptedException => open.await()
        Outcome.Done
    )
    import fixture.*
    register(typed("photos", "2025-03-10", "2025-03-20"))
    val run = """{"year": 2025, "keep": false, "history": false}"""
    status(post("api/runs", run), 202)("state").str shouldBe "counting"
    held.await(LimitSeconds, TimeUnit.SECONDS) shouldBe true
    status(post("api/runs", run), 409)
    status(put("api/project/settings", """{"zone": "UTC", "language": "uk"}"""), 409)
    status(get("api/runs/current"), 200)("year").num shouldBe 2025
    status(post("api/runs/current/stop", ""), 200)("state").str shouldBe "stopping"
    open.countDown()
    eventually(status(get("api/runs/current"), 200)("state").str shouldBe "ended")
    status(post("api/runs/current/stop", ""), 409)
  }

  "GET api/documents" should "give a table" in {
    val fixture = Fixture()
    import fixture.*
    file("rules.tsv", "rule\tvalue", "# why", "year\tstart")
    status(get("api/documents/rules"), 200) shouldBe ujson.Obj(
      "role" -> "rules",
      "file" -> "rules.tsv",
      "columns" -> ujson.Arr("rule", "value"),
      "rows" -> ujson.Arr(ujson.Obj("line" -> 3, "cells" -> ujson.Arr("year", "start")))
    )
  }

  it should "answer 404 for an unknown role, a missing file and the names" in {
    val fixture = Fixture()
    import fixture.*
    file("not-people.txt", "Example Museum")
    for path <- Vector("nothing", "register", "not-people") do
      status(get(s"api/documents/$path"), 404)
  }

  "GET api/names" should "give the names of an accounts file and of not-people.txt" in {
    val fixture = Fixture()
    import fixture.*
    register(accounts("contest", "signed-up.txt"), accounts("meetup", "../x.txt"))
    file("signed-up.txt", "ExampleUser")
    file("not-people.txt", "Example Museum")
    status(get("api/names/signed-up.txt"), 200) shouldBe
      ujson.Obj("file" -> "signed-up.txt", "text" -> "ExampleUser\n")
    status(get("api/names/not-people.txt"), 200)("text").str shouldBe "Example Museum\n"
    status(get("api/names/other.txt"), 404)
    status(
      handlers(Request(Method.Get, Vector("api", "names", "../x.txt"), None, None, Vector())),
      403
    )
  }

  it should "find a file named in another script through the guard" in {
    val fixture = Fixture()
    import fixture.*
    val name = "Учасники марафону.txt"
    register(accounts("contest", name))
    file(name, "ExampleUser")
    val encoded = "%D0%A3%D1%87%D0%B0%D1%81%D0%BD%D0%B8%D0%BA%D0%B8%20" +
      "%D0%BC%D0%B0%D1%80%D0%B0%D1%84%D0%BE%D0%BD%D1%83.txt"
    status(guarded(handlers, s"api/names/$encoded"), 200)("file").str shouldBe name
  }

  it should "find a file in a folder of its own, its name one segment, through the guard" in {
    val fixture = Fixture()
    import fixture.*
    register(accounts("contest", "lists/signed-up.txt"))
    file("lists/signed-up.txt", "ExampleUser")
    status(guarded(handlers, "api/names/lists%2Fsigned-up.txt"), 200)("file").str shouldBe
      "lists/signed-up.txt"
  }

  it should "take the spaces round a name off, as the register's cell is read" in {
    val fixture = Fixture()
    import fixture.*
    register(accounts("contest", "signed-up.txt "))
    file("signed-up.txt", "ExampleUser")
    status(guarded(handlers, "api/names/signed-up.txt%20"), 200)("text").str shouldBe
      "ExampleUser\n"
    status(get("api/names/signed-up.txt"), 200)
  }

  it should "say why it does not give a file" in {
    val fixture = Fixture()
    import fixture.*
    val whole = file("whole.txt", "ExampleUser")
    Files.createDirectory(dir.resolve("unread.txt"))
    register(accounts("contest", "unread.txt"), accounts("meetup", whole.toString))
    why(get("api/names/unread.txt")) should include("or it cannot be read")
    val refused = handlers(
      Request(Method.Get, Vector("api", "names", whole.toString), None, None, Vector.empty)
    )
    refused.status shouldBe 403
    why(refused) should include("relative")
    why(refused) should not include dir.toString
  }

  "POST api/check" should "give the problems with their roles and bare names" in {
    val fixture = Fixture()
    import fixture.*
    register(typed("photos", "2025-01-35", "2025-02-01"))
    file("rules.tsv", "nothing")
    val view = status(post("api/check", """{"year": 2025}"""), 200)
    view("keptAside").bool shouldBe false
    val problems = view("problems").arr.toVector
    problems.map(p => (p("role").str, p("file").str)).distinct shouldBe
      Vector("register" -> "activities.tsv", "rules" -> "rules.tsv")
    problems.head("line").num shouldBe 2
    problems.head("column").str shouldBe "start"
  }

  it should "find no problem in a good project" in {
    val fixture = Fixture()
    import fixture.*
    register(typed("photos", "2025-03-10", "2025-03-20"))
    status(post("api/check", """{"year": 2025}"""), 200) shouldBe
      ujson.Obj("problems" -> ujson.Arr(), "keptAside" -> false, "notUsed" -> ujson.Null)
  }

  it should "name the files of the year's report that lack another, and those they lack" in {
    val (programmes, directions, targets) = ("programmes.tsv", "directions.tsv", "targets.tsv")
    for (there, missing) <- Vector(
        Vector(programmes) -> Vector(directions),
        Vector(directions) -> Vector(programmes),
        Vector(programmes, targets) -> Vector(directions),
        Vector(directions, targets) -> Vector(programmes),
        Vector(targets) -> Vector(programmes, directions)
      )
    do
      val fixture = Fixture()
      import fixture.*
      register(typed("photos", "2025-03-10", "2025-03-20"))
      // With mistakes, which are not looked for.
      there.foreach(file(_, "nothing"))
      val view = status(post("api/check", """{"year": 2025}"""), 200)
      view("problems") shouldBe ujson.Arr()
      view("notUsed") shouldBe ujson.Obj("files" -> there, "missing" -> missing)
      status(post("api/runs", """{"year": 2025, "keep": false, "history": false}"""), 202)
  }

  it should "name none when both files are there, whatever is wrong with them" in {
    val fixture = Fixture()
    import fixture.*
    register(typed("photos", "2025-03-10", "2025-03-20"))
    file("programmes.tsv", "nothing")
    file("directions.tsv", "nothing")
    val view = status(post("api/check", """{"year": 2025}"""), 200)
    view("problems").arr should not be empty
    view("notUsed") shouldBe ujson.Null
  }

  it should "tell in which folder a file of the report is" in {
    val fixture = Fixture()
    import fixture.*
    register(typed("photos", "2025-03-10", "2025-03-20"))
    def folders = status(post("api/check", """{"year": 2025}"""), 200)("problems").arr
      .map(p => (p("role").str, p("file").str, p("folder")))
      .toVector
    file("report-2025/local/differences.tsv", "nothing")
    folders shouldBe
      Vector(("report", "differences.tsv", ujson.Str("report-2025/local")))
    handlers.problem(
      ReadError(dir.resolve("report-2025/notes.txt").toString, None, None, "wrong"),
      dir.resolve("report-2025")
    ) shouldBe ProblemView("report", "notes.txt", Some("report-2025"), None, None, "wrong")
    // The report's folder is itself in the project's, which needs no telling.
    Files.delete(dir.resolve("report-2025/local/differences.tsv"))
    Files.delete(dir.resolve("report-2025/local"))
    Files.delete(dir.resolve("report-2025"))
    file("report-2025", "a file")
    folders shouldBe Vector(("report", "report-2025", ujson.Null))
  }

  it should "say when the decisions are only in a file kept aside" in {
    val fixture = Fixture()
    import fixture.*
    register(typed("photos", "2025-03-10", "2025-03-20"))
    val aside = "report-2025/local/differences-before-20250601-120000.tsv"
    file(
      aside,
      "account\tactivity\trule\tdecision\treason",
      "ExampleUser\tphotos\tnew\tcount\tcame for it"
    )
    val view = status(post("api/check", """{"year": 2025}"""), 200)
    view("keptAside").bool shouldBe true
    view("problems").arr.map(p => (p("role").str, p("file").str)) should contain(
      "report" -> "differences-before-20250601-120000.tsv"
    )
    file("report-2025/local/differences.tsv", "account\tactivity\trule\tdecision\treason")
    status(post("api/check", """{"year": 2025}"""), 200)("keptAside").bool shouldBe false
  }

  it should "give a problem of an accounts file the role names, and of another file other" in {
    val fixture = Fixture()
    import fixture.*
    register(accounts("contest", "report-2025/notes.txt"))
    file("report-2025/notes.txt", "ExampleUser")
    val problems = status(post("api/check", """{"year": 2025}"""), 200)("problems").arr
    val named = problems.filter(_("role").str == "names").map(_("file").str).toVector
    named shouldBe Vector("report-2025/notes.txt")
    // What the problem names is what the page asks for.
    status(guarded(handlers, "api/names/report-2025%2Fnotes.txt"), 200)("file").str shouldBe
      named.head

    val other = ReadError(dir.resolve("more/input.tsv").toString, None, None, "wrong")
    handlers.problem(other, dir.resolve("report-2025")) shouldBe
      ProblemView("other", "input.tsv", None, None, None, "wrong")
  }

  it should "name an accounts file of a whole path by its name alone" in {
    val fixture = Fixture()
    import fixture.*
    val notes = file("report-2025/notes.txt", "ExampleUser")
    register(accounts("contest", notes.toString))
    val problems = status(post("api/check", """{"year": 2025}"""), 200)("problems").arr
    problems.map(p => (p("role").str, p("file").str)) should contain("names" -> "notes.txt")
  }

  it should "tell a person at the page what to do, not the command line's options" in {
    val fixture = Fixture()
    import fixture.*
    register(accounts("contest", "report-2025/notes.txt"))
    file("report-2025/notes.txt", "ExampleUser")
    file(
      "report-2025/local/differences-before-20250601-120000.tsv",
      "account\tactivity\trule\tdecision\treason",
      "ExampleUser\tcontest\tnew\tcount\tcame for it"
    )
    val messages = status(post("api/check", """{"year": 2025}"""), 200)("problems").arr
      .map(p => p("role").str -> p("message").str)
      .toMap
    messages.values.foreach(_ should not include "--")
    messages("report") should include("differences.tsv")
    messages("names") should include("report's folder")
  }

  it should "refuse with 422 what a count could not be given" in {
    val fixture = Fixture()
    import fixture.*
    register(typed("photos", "2025-03-10", "2025-03-20"))
    file("project.json", "nothing")
    why(post("api/check", """{"year": 2025}""")) should startWith("project.json")
    Files.delete(dir.resolve("project.json"))
    val elsewhere = Files.createDirectory(dir.resolveSibling("elsewhere"))
    Files.createSymbolicLink(dir.resolve("report-2025"), elsewhere)
    for response <- Vector(
        post("api/check", """{"year": 2025}"""),
        post("api/runs", """{"year": 2025, "keep": false, "history": false}""")
      )
    do
      response.status shouldBe 422
      why(response) should startWith("report-2025 is a link")
  }

  "POST api/runs" should "count and tell how it ended" in {
    val fixture = Fixture()
    import fixture.*
    register(typed("photos", "2025-03-10", "2025-03-20"))
    val view = status(post("api/runs", """{"year": 2025, "keep": true, "history": true}"""), 202)
    view("year").num shouldBe 2025
    view("startedAt").str shouldBe Now.toString
    eventually(status(get("api/runs/current"), 200)("ended").str shouldBe "done")
  }

  it should "refuse with 422 a year not offered and a page that cannot count" in {
    val fixture = Fixture()
    fixture.register(typed("photos", "2025-03-10", "2025-03-20"))
    val run = """{"year": 2024, "keep": false, "history": false}"""
    why(fixture.post("api/runs", run)) should include("2024")
    fixture.post("api/runs", run).status shouldBe 422
    val without = Fixture(Some("set the contact first"), (_, _) => Outcome.Done)
    without.register(typed("photos", "2025-03-10", "2025-03-20"))
    val refused = without.post("api/runs", run.replace("2024", "2025"))
    refused.status shouldBe 422
    why(refused) shouldBe "set the contact first"
    status(without.get("api/runs/current"), 200)("state").str shouldBe "idle"
  }

  private val Photos = typed("photos", "2025-03-10", "2025-03-20")

  "GET api/reports/{year}" should "give the report of a count, which has not changed" in {
    for (keep, history) <- Vector(false -> true, true -> false) do
      val fixture = Fixture()
      import fixture.*
      register(Photos, accounts("contest", "signed-up.txt"))
      file("signed-up.txt", "ExampleUser")
      count(keep, history)
      val view = status(get("api/reports/2025"), 200)
      view("state").str shouldBe "ready"
      view("report")("activities").arr.map(_("id").str) shouldBe Vector("photos", "contest")
      view("report")("whole") shouldBe ujson.Null
      strings(view("changed")) shouldBe empty
      strings(view("files")) shouldBe Vector("activity-figures.tsv", "retention.tsv", "notes.txt")
      strings(view("newer")) shouldBe empty
  }

  it should "have all five files with a report of the whole year, and only then" in {
    val fixture = Fixture()
    import fixture.*
    register(Photos)
    affiliate()
    count(keep = false, history = false)
    val files =
      Vector("report.wiki", "totals.tsv", "activity-figures.tsv", "retention.tsv", "notes.txt")
    val whole = status(get("api/reports/2025"), 200)
    whole("report")("whole") should not be ujson.Null
    strings(whole("files")) shouldBe files
    strings(whole("newer")) shouldBe empty
    Files.delete(dir.resolve("directions.tsv"))
    changed shouldBe Vector("directions", "programmes")
    count(keep = false, history = false)
    touch("totals.tsv", 5)
    val without = status(get("api/reports/2025"), 200)
    Files.exists(dir.resolve("report-2025/totals.tsv")) shouldBe true
    strings(without("files")) shouldBe files.drop(2)
    strings(without("newer")) shouldBe empty
    status(get("api/reports/2025/files/totals.tsv"), 404)
    status(get("api/reports/2025/files/report.wiki"), 404)
  }

  it should "tell what has changed since the count" in {
    val fixture = Fixture()
    import fixture.*
    val rows = Vector(Photos, accounts("contest", "signed-up.txt"))
    register(rows*)
    file("signed-up.txt", "ExampleUser")
    count(keep = false, history = false)
    file("signed-up.txt", "ExampleUser", "ExampleEditor")
    changed shouldBe Vector("accounts")
    Files.delete(dir.resolve("signed-up.txt"))
    changed shouldBe Vector("accounts")
    file("signed-up.txt", "ExampleUser")
    changed shouldBe empty
    register(rows :+ typed("talks", "2025-04-10", "2025-04-20")*)
    changed shouldBe Vector("register")
    register(rows :+ typed("talks", "2025-04-35", "2025-04-20")*)
    changed shouldBe Vector("register")
    file("rules.tsv", "rule\tvalue", "new\twiki:1")
    changed shouldBe Vector("register", "rules")
    withClue("the accounts are not known then: ") {
      file("activities.tsv", "nothing")
      changed shouldBe Vector("register")
      for lines <- Vector(Vector.empty, Vector("# a comment")) do
        file("activities.tsv", lines*)
        changed shouldBe Vector("register")
      Files.delete(dir.resolve("activities.tsv"))
      changed shouldBe Vector("register")
    }
  }

  it should "tell of the settings, both when they cannot be used" in {
    val fixture = Fixture()
    import fixture.*
    register(Photos)
    count(keep = false, history = false)
    put("api/project/settings", """{"zone": "UTC", "language": "uk"}""").status shouldBe 200
    changed shouldBe Vector("language")
    file("project.json", "nothing")
    changed shouldBe Vector("language", "zone")
  }

  it should "tell which files were changed after the count, but not the differences" in {
    val fixture = Fixture()
    import fixture.*
    register(Photos)
    count(keep = false, history = false)
    for name <- Vector("notes.txt", "local/people.tsv", "local/differences.tsv") do touch(name, 5)
    touch("retention.tsv", 0)
    touch("activity-figures.tsv", -5)
    strings(status(get("api/reports/2025"), 200)("newer")) shouldBe
      Vector("notes.txt", "people.tsv")
  }

  it should "give an old report without report.json, or with one that cannot be read" in {
    val fixture = Fixture()
    import fixture.*
    file("report-2025/totals.tsv", "metric")
    file("report-2025/notes.txt", "notes")
    val old = ujson.Obj(
      "state" -> "old",
      "report" -> ujson.Null,
      "changed" -> ujson.Arr(),
      "files" -> ujson.Arr("totals.tsv", "notes.txt"),
      "newer" -> ujson.Arr()
    )
    status(get("api/reports/2025"), 200) shouldBe old
    file("report-2025/report.json", """{"format": 0}""")
    touch("notes.txt", 5)
    status(get("api/reports/2025"), 200) shouldBe old
    text(get("api/reports/2025/files/totals.tsv")) shouldBe "metric\n"
  }

  it should "give an old report for a report.json of another year than its folder's" in {
    val fixture = Fixture()
    import fixture.*
    register(Photos)
    count(keep = false, history = false)
    val counted = Files.readString(dir.resolve("report-2025/report.json"), UTF_8)
    file("report-2024/notes.txt", "notes")
    file("report-2024/report.json", counted)
    val view = status(get("api/reports/2024"), 200)
    view("state").str shouldBe "old"
    view("report") shouldBe ujson.Null
    status(get("api/reports/2025"), 200)("state").str shouldBe "ready"
  }

  it should "answer 404 for what is no year with a report" in {
    val fixture = Fixture()
    import fixture.*
    file("report-2025/notes.txt", "notes")
    file("report-2024/local/people.tsv", "activity\taccount\tcounts_as")
    val elsewhere = Files.createDirectory(dir.resolveSibling("elsewhere"))
    write(elsewhere.resolve("notes.txt"), Vector("ExampleUser"))
    Files.createSymbolicLink(dir.resolve("report-2023"), elsewhere)
    for
      year <- Vector("2022", "2023", "2024", "02025", "+2025", "2025%20", "..", "year", "")
      path <- Vector("", "/files/notes.txt", "/people/photos")
    do withClue(year + path)(status(guarded(handlers, s"api/reports/$year$path"), 404))
    status(guarded(handlers, "api/reports/2025"), 200)
  }

  "GET api/reports/{year}/files" should "give a file as plain text" in {
    val fixture = Fixture()
    import fixture.*
    file("report-2025/notes.txt", "Нотатки")
    val answer = get("api/reports/2025/files/notes.txt")
    answer.status shouldBe 200
    answer.contentType shouldBe "text/plain; charset=utf-8"
    text(answer) shouldBe "Нотатки\n"
  }

  it should "give nothing else, however it is named" in {
    val fixture = Fixture()
    import fixture.*
    register(Photos)
    count(keep = false, history = false)
    file("people.tsv", "ExampleUser")
    val report = dir.resolve("report-2025")
    Files.delete(report.resolve("notes.txt"))
    Files.createSymbolicLink(report.resolve("notes.txt"), report.resolve("local/people.tsv"))
    for name <- Vector(
        "people.tsv",
        "local%2Fpeople.tsv",
        "local/people.tsv",
        "report.json",
        "notes.txt",
        "..%2Factivities.tsv",
        ".%2Factivity-figures.tsv",
        "%2E%2E%2Fpeople.tsv",
        "activity-figures.tsv%00",
        ".",
        ""
      )
    do withClue(name)(status(guarded(handlers, s"api/reports/2025/files/$name"), 404))
    guarded(handlers, "api/reports/2025/files/activity-figures.tsv").status shouldBe 200
  }

  "GET api/reports/{year}/people" should "give those of one activity, whatever its id" in {
    val fixture = Fixture()
    import fixture.*
    file("report-2025/notes.txt", "notes")
    file(
      "report-2025/local/people.tsv",
      "# incomplete: not counted: lost",
      "activity\taccount\tcounts_as",
      "марафон\tExampleUser\tnew_editors",
      "photos/2025 100%\tExampleEditor\treturning_editors",
      "марафон\tExampleSigner\tnon_editors"
    )
    // As the client's encodeURIComponent writes them.
    val marathon = "%D0%BC%D0%B0%D1%80%D0%B0%D1%84%D0%BE%D0%BD"
    status(guarded(handlers, s"api/reports/2025/people/$marathon"), 200) shouldBe ujson.Obj(
      "activity" -> "марафон",
      "people" -> ujson.Arr(
        ujson.Obj("account" -> "ExampleUser", "countsAs" -> "new_editors"),
        ujson.Obj("account" -> "ExampleSigner", "countsAs" -> "non_editors")
      )
    )
    val photos = status(guarded(handlers, "api/reports/2025/people/photos%2F2025%20100%25"), 200)
    photos("activity").str shouldBe "photos/2025 100%"
    photos("people").arr.map(_("account").str) shouldBe Vector("ExampleEditor")
    status(get("api/reports/2025/people/photos"), 200)("people") shouldBe ujson.Arr()
  }

  it should "answer 404 without a table of people that can be read" in {
    val fixture = Fixture()
    import fixture.*
    file("report-2025/notes.txt", "notes")
    status(get("api/reports/2025/people/photos"), 404)
    val people = file("report-2025/local/people.tsv", "ExampleUser")
    status(get("api/reports/2025/people/photos"), 404)
    Files.delete(people)
    val outside = write(
      dir.resolveSibling("people.tsv"),
      Vector("activity\taccount\tcounts_as", "photos\tExampleUser\tnew_editors")
    )
    Files.createSymbolicLink(people, outside)
    status(get("api/reports/2025/people/photos"), 404)
  }

  "A changing request" should "need JSON as its content type" in {
    val fixture = Fixture()
    import fixture.*
    for (method, path) <- Vector(
        Method.Put -> "api/project/settings",
        Method.Post -> "api/check",
        Method.Post -> "api/runs",
        Method.Post -> "api/runs/current/stop"
      )
    do
      for contentType <- Vector(Some("text/plain"), None) do
        status(request(method, path, contentType, """{"year": 2025}"""), 415)
    register(typed("photos", "2025-03-10", "2025-03-20"))
    status(
      request(
        Method.Post,
        "api/check",
        Some("Application/JSON; charset=utf-8"),
        """{"year":2025}"""
      ),
      200
    )
  }

  it should "answer 400 for a body that is no such JSON" in {
    val fixture = Fixture()
    import fixture.*
    val bodies = Vector("", "nothing", "[]", "{}")
    for body <- bodies ++ Vector("""{"year": "2025"}""", """{"year": 2025.5}""") do
      withClue(body)(status(post("api/check", body), 400))
    for body <- bodies ++ Vector("""{"year": 2025, "keep": "no", "history": true}""") do
      withClue(body)(status(post("api/runs", body), 400))
    for body <- bodies ++ Vector("""{"zone": null, "language": "en"}""") do
      withClue(body)(status(put("api/project/settings", body), 400))
  }

  "A route" should "take only its method" in {
    val fixture = Fixture()
    import fixture.*
    val refused = get("api/runs")
    status(refused, 405)
    refused.headers shouldBe Vector("Allow" -> "POST")
    post("api/project", "{}").headers shouldBe Vector("Allow" -> "GET")
    handlers.allowed(Vector("api", "project", "settings")) shouldBe Vector(Method.Put)
    handlers.allowed(Vector("api", "nothing")) shouldBe empty
    handlers.allowed(Vector.empty) shouldBe Vector(Method.Get)
  }

  it should "leave what the API does not have to the page's files" in {
    val fixture = Fixture()
    import fixture.*
    text(get("")) shouldBe "<p>page</p>"
    post("", "{}").status shouldBe 405
    status(get("api/nothing"), 404)
    status(get("nothing"), 404)
  }

  "No answer" should "hold an account but those of names and people, nor the folder's path" in {
    val fixture = Fixture()
    import fixture.*
    val rows = Vector(accounts("contest", "signed-up.txt"), Photos)
    register(rows*)
    file("signed-up.txt", "ExampleUser")
    file("not-people.txt", "ExampleMuseum")
    count(keep = false, history = false)
    register(rows :+ accounts("meetup", "gone.txt")*)
    file(
      "report-2025/local/differences-before-20250601-120000.tsv",
      "account\tactivity\trule\tdecision\treason",
      "ExampleEditor\tphotos\tnew\tcount\tcame for it"
    )
    withClue("the report has the account: ") {
      text(get("api/reports/2025/people/contest")) should include("ExampleUser")
    }
    val report = get("api/reports/2025")
    status(report, 200)("state").str shouldBe "ready"
    val files = strings(json(report)("files")).map(name => get(s"api/reports/2025/files/$name"))
    files.map(_.status) shouldBe Vector(200, 200, 200)
    val answers = (report +: files) ++ Vector(
      get("api/reports/2025/files/people.tsv"),
      get("api/reports/2025/people/photos"),
      get("api/project"),
      put("api/project/settings", """{"zone": "UTC", "language": "en"}"""),
      get("api/documents/register"),
      get("api/documents/not-people"),
      get("api/names/gone.txt"),
      post("api/check", """{"year": 2025}"""),
      post("api/runs", """{"year": 2024, "keep": false, "history": false}"""),
      post("api/runs", """{"year": 2025, "keep": false, "history": false}"""),
      get("api/runs/current")
    )
    for answer <- answers.map(text) do
      for hidden <- Vector("ExampleUser", "ExampleMuseum", "ExampleEditor", dir.getParent.toString)
      do answer should not include hidden
  }
