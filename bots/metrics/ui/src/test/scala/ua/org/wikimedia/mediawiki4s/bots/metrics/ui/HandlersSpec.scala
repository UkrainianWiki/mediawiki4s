package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.{UTF_16LE, UTF_8}
import java.nio.file.attribute.FileTime
import java.nio.file.{Files, Path}
import java.security.MessageDigest
import java.time.Instant
import java.util.HexFormat
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.{CountDownLatch, TimeUnit}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run.Workspace
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Example, FakeReads, HeldReads, InputFiles}
import ua.org.wikimedia.mediawiki4s.bots.ui.{Guard, Method, Request, Response}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistorySite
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
      body: (Options, RunControl, RunEvent => Unit) => Outcome
  ):
    val dir: Path = Files.createDirectory(folder().resolve("example-project"))
    val project: ProjectFolder = ProjectFolder(dir, dir.resolveSibling("cache"))
    val workspace: Workspace = Workspace(body, () => Now)
    val handlers: Handlers = Handlers(
      project,
      workspace,
      cannotCount,
      false,
      () => Now,
      Page,
      PublishedFiles(
        project,
        (_, _, _) => fail("no published report is read"),
        cannotCount,
        () => Now
      ),
      BudgetFixture.unasked(project)
    )

    def this() = this(None, (_, _, _) => Outcome.Done)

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
    def count(keep: Boolean, history: Boolean): Unit = countOn(FakeReads(), keep, history)

    /** The same, compared with the targets of another year. */
    def countWithTargetsOf(year: Int): Unit =
      countWith(FakeReads(), keep = false, history = true, Some(year))

    def countOn(reads: FakeReads, keep: Boolean, history: Boolean): Unit =
      countWith(reads, keep, history, None)

    private def countWith(
        reads: FakeReads,
        keep: Boolean,
        history: Boolean,
        targetsOf: Option[Int]
    ): Unit =
      val files = HistorySite(Map.empty).files(folder())
      val options = project.options(2025, keep, history, targetsOf).fold(fail(_), identity)
      Engine(reads, HistorySource(files, _ => ()), _ => (), () => Now)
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

    /** The targets, each a year with how many files. */
    def targets(of: (Int, Int)*): Unit =
      val rows = of.map((year, files) => s"${year.toString}\tfiles\t\t${files.toString}\t")
      file("targets.tsv", ("year\tmetric\tprogramme\ttarget\tbasis" +: rows)*): Unit

    /** Gives a file of the report of 2025 a time of change `seconds` after the count's. */
    def touch(name: String, seconds: Long): Unit =
      val report = dir.resolve("report-2025")
      val counted = Files.getLastModifiedTime(report.resolve("report.json")).toInstant
      Files.setLastModifiedTime(
        report.resolve(name),
        FileTime.from(counted.plusSeconds(seconds))
      ): Unit

  private def sha256(file: Path): String =
    HexFormat.of.formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)))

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

  /** The body that asks for these settings, with no address. */
  private def settings(zone: String, language: String): String =
    import Api.given
    Api.text(Settings(zone, language, Links.Empty))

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
    view("settings") shouldBe ujson.Obj(
      "zone" -> "UTC",
      "language" -> "en",
      "links" -> ujson.Obj("grant" -> ujson.Null, "reports" -> ujson.Obj())
    )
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
    val fixture = Fixture(Some("set the contact first"), (_, _, _) => Outcome.Done)
    fixture.file("project.json", "nothing")
    val view = status(fixture.get("api/project"), 200)
    view("settingsProblem").str should startWith("project.json does not hold")
    view("cannotCount").str shouldBe "set the contact first"
  }

  "PUT api/project/settings" should "save them and give the project" in {
    val fixture = Fixture()
    import fixture.*
    val view = status(put("api/project/settings", settings("UTC", "uk")), 200)
    view("settings")("language").str shouldBe "uk"
    project.settings shouldBe Settings("UTC", "uk", Links.Empty)
  }

  it should "save the addresses that the page links to" in {
    val fixture = Fixture()
    import fixture.*
    val links = ujson.Obj(
      "grant" -> "https://example.org/grant",
      "reports" -> ujson.Obj("2025" -> "https://example.org/report-2025")
    )
    val asked = ujson.Obj("zone" -> "UTC", "language" -> "en", "links" -> links)
    status(put("api/project/settings", ujson.write(asked)), 200)("settings")("links") shouldBe links
    status(get("api/project"), 200)("settings") shouldBe asked
    asked("links")("grant") = "http://example.org/grant"
    val refused = put("api/project/settings", ujson.write(asked))
    status(refused, 422)
    why(refused) should startWith("the address of the grant request is not one that begins with")
    project.settings.links.grant shouldBe Some("https://example.org/grant")
  }

  it should "refuse wrong settings with 422" in {
    val fixture = Fixture()
    val refused = fixture.put("api/project/settings", settings("Nowhere", "en"))
    status(refused, 422)
    why(refused) should startWith("the time zone")
  }

  it should "not save while a count runs" in {
    val (held, open) = (CountDownLatch(1), CountDownLatch(1))
    val fixture = Fixture(
      None,
      (_, _, _) =>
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
    status(put("api/project/settings", settings("UTC", "uk")), 409)
    withClue("before it is looked for: ") {
      status(put(Decisions, asking("", "ExampleUser", None, "")), 409)
      status(post(Restore, "{}"), 409)
      status(put(Decisions, "{}"), 400)
    }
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
      ujson.Obj(
        "problems" -> ujson.Arr(),
        "keptAside" -> false,
        "notUsed" -> ujson.Null,
        "targetYears" -> ujson.Arr()
      )
  }

  it should "tell which years have targets, and how to mend a file without years" in {
    val fixture = Fixture()
    import fixture.*
    register(typed("photos", "2025-03-10", "2025-03-20"))
    affiliate()
    targets(2026 -> 5, 2024 -> 4)
    def checked = status(post("api/check", """{"year": 2025}"""), 200)
    checked("problems").arr shouldBe empty
    checked("targetYears") shouldBe ujson.Arr(2024, 2026)
    file("targets.tsv", "metric\tprogramme\ttarget\tbasis", "files\t\t5\t")
    val problem = checked("problems").arr.head
    (problem("role").str, problem("column").str) shouldBe ("targets", "year")
    val message = problem("message").str
    message should startWith("there is no column year")
    message should include("a tab, not a space, between the parts")
    message.filter(_.isControl) shouldBe empty
    checked("targetYears").arr shouldBe empty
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

  private val Current = "api/runs/current"
  private def about(id: String): String = ujson.write(ujson.Obj("activity" -> id))

  /** A page whose counts are the real engine's, with the reads of these categories held. */
  private def controlled(ids: String*): (Fixture, HeldReads) =
    val reads = HeldReads(FakeReads(), ids*)
    val fixture = Fixture(
      None,
      (options, control, tell) =>
        val files = HistorySite(Map.empty).files(folder())
        val history = HistorySource(files, tell)
        Engine(reads, history, tell, () => Now, Some(Engine.SizesPatience), Some(control))
          .run(options)
    )
    val rows = ids.map(id =>
      s"$id\t$id\tcontests\t2025-03-10\t2025-03-20\tuk.wikipedia\tcategory\t$id\t\t\t"
    )
    fixture.register(rows*): Unit
    (fixture, reads)

  "POST api/runs/current/…" should "skip an activity, put one off and take it up again" in {
    // Ids that would not survive in an address.
    val (fixture, reads) = controlled("..", "a/b")
    import fixture.*
    def state(at: Int) = status(get(Current), 200)("activities")(at)("state").str
    status(post(s"$Current/skip", about("..")), 409)
    status(post(s"$Current/finish", "{}"), 409)
    status(post("api/runs", """{"year": 2025, "keep": false, "history": false}"""), 202)
    reads.isAsked("..") shouldBe true
    status(post(s"$Current/later", about("..")), 200)("activities")(0)("state").str shouldBe
      "put-off"
    reads.isAsked("a/b") shouldBe true
    status(post(s"$Current/skip", about("a/b")), 200)("activities")(1)("state").str shouldBe
      "skipped"
    eventually(status(get(Current), 200)("waits").bool shouldBe true)
    status(post(s"$Current/continue", about("..")), 200)
    reads.isAsked("..") shouldBe true
    state(0) shouldBe "counting"
    status(post(s"$Current/skip", about("absent")), 409)
    for body <- Vector("{}", """{"activity": null}""", "[]") do
      status(post(s"$Current/skip", body), 400)
    get(s"$Current/skip").status shouldBe 405
    status(post(s"$Current/finish", "{}"), 200)
    eventually(status(get(Current), 200)("ended").str shouldBe "nothing-counted")
    status(get(s"$Current/report"), 404)
    status(post(s"$Current/report/save", "{}"), 404)
  }

  it should "give a report that is held, and save it over the year's" in {
    val (fixture, reads) = controlled("one", "two")
    import fixture.*
    affiliate()
    count(keep = false, history = false)
    val whole = status(get("api/reports/2025"), 200)("report")
    whole("activities").arr should have size 2
    // Its saved answers, for which the wiki would not be asked again.
    Option(
      project
        .options(2025, keep = false, history = false, None)
        .fold(fail(_), identity)
        .cache
        .toFile
        .listFiles
    )
      .foreach(_.foreach(_.delete()))
    status(post("api/runs", """{"year": 2025, "keep": false, "history": false}"""), 202)
    status(get(s"$Current/report"), 404)
    status(post(s"$Current/report/save", "{}"), 409)
    reads.isAsked("one") shouldBe true
    post(s"$Current/skip", about("two")).status shouldBe 200
    reads.open("one")
    eventually(status(get(Current), 200)("ended").str shouldBe "held")
    val held = status(get(s"$Current/report"), 200)
    held("existing") shouldBe ujson.Obj("counted" -> 2, "of" -> 2)
    held("report")("state").str shouldBe "ready"
    held("report")("report")("activities").arr.map(_("id").str) shouldBe Seq("one")
    held("report")("files").arr shouldBe empty
    held("report")("changed").arr shouldBe empty
    file("rules.tsv", "rule\tvalue", "year\tstart")
    status(get(s"$Current/report"), 200)("report")("changed").arr.map(_.str) shouldBe Seq("rules")
    Files.delete(dir.resolve("rules.tsv"))
    status(get("api/reports/2025"), 200)("report")("activities").arr should have size 2
    val saved = status(post(s"$Current/report/save", "{}"), 200)
    (saved("written").bool, saved("held").isNull) shouldBe (true, true)
    status(get("api/reports/2025"), 200)("report") shouldBe held("report")("report")
    status(get(s"$Current/report"), 404)
  }

  it should "count with the targets of the year asked for, and refuse one without any" in {
    val asked = AtomicReference(Option.empty[Options])
    val fixture = Fixture(
      None,
      (options, _, _) =>
        asked.set(Some(options))
        Outcome.Done
    )
    import fixture.*
    register(typed("photos", "2025-03-10", "2025-03-20"))
    affiliate()
    targets(2026 -> 5)
    def run(more: String) =
      post("api/runs", s"""{"year": 2025, "keep": false, "history": false$more}""")
    def chosen = asked.get.flatMap(_.affiliate).flatMap(_.targets).flatMap(_.of)
    why(run(""", "targetsOf": 2024""")) should include("no targets for 2024")
    status(run(""", "targetsOf": "2026""""), 400): Unit
    asked.get shouldBe None
    status(run(""", "targetsOf": 2026"""), 202): Unit
    eventually(chosen shouldBe Some(2026))
  }

  it should "refuse with 422 a year not offered and a page that cannot count" in {
    val fixture = Fixture()
    fixture.register(typed("photos", "2025-03-10", "2025-03-20"))
    val run = """{"year": 2024, "keep": false, "history": false}"""
    why(fixture.post("api/runs", run)) should include("2024")
    fixture.post("api/runs", run).status shouldBe 422
    val without = Fixture(Some("set the contact first"), (_, _, _) => Outcome.Done)
    without.register(typed("photos", "2025-03-10", "2025-03-20"))
    val refused = without.post("api/runs", run.replace("2024", "2025"))
    refused.status shouldBe 422
    why(refused) shouldBe "set the contact first"
    status(without.get("api/runs/current"), 200)("state").str shouldBe "idle"
  }

  private val Photos = typed("photos", "2025-03-10", "2025-03-20")

  "A report with targets of another year" should "not be changed until those are" in {
    val fixture = Fixture()
    import fixture.*
    register(Photos)
    affiliate()
    targets(2024 -> 5)
    countWithTargetsOf(2024)
    status(get("api/reports/2025"), 200)("report")("whole")("targets")(0)("year").num shouldBe 2024
    changed shouldBe empty
    targets(2026 -> 7, 2025 -> 6, 2024 -> 5)
    changed shouldBe empty
    targets(2024 -> 6, 2025 -> 6)
    changed shouldBe Vector("targets")
  }

  "A report without targets" should "be changed once its own year has some" in {
    val fixture = Fixture()
    import fixture.*
    register(Photos)
    affiliate()
    targets(2026 -> 5)
    count(keep = false, history = false)
    targets(2026 -> 6)
    changed shouldBe empty
    targets(2026 -> 6, 2025 -> 5)
    changed shouldBe Vector("targets")
  }

  "An older report, whose fingerprint has the whole file" should
    "be changed only when the file and its targets are" in {
      val fixture = Fixture()
      import fixture.*
      register(Photos)
      affiliate()
      targets(2025 -> 5)
      count(keep = false, history = false)
      // As the bot wrote it: a file without years, its bytes hashed, and targets without a year.
      val before = Vector("metric\tprogramme\ttarget\tbasis", "files\t\t5\t")
      val counted = file("targets.tsv", before*)
      val report = dir.resolve("report-2025/report.json")
      val json = ujson.read(Files.readString(report, UTF_8))
      json("from")("targets") = sha256(counted)
      json("whole")("targets").arr.foreach(_.obj.remove("year"))
      Files.writeString(report, ujson.write(json), UTF_8)
      withClue("the file as it was: ")(changed shouldBe empty)
      targets(2025 -> 5)
      withClue("the year added: ")(changed shouldBe empty)
      targets(2025 -> 5, 2026 -> 9)
      withClue("another year added: ")(changed shouldBe empty)
      targets(2025 -> 6)
      changed shouldBe Vector("targets")
      targets(2026 -> 5)
      changed shouldBe Vector("targets")
      Files.delete(counted)
      changed shouldBe Vector("targets")
    }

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
    put("api/project/settings", settings("UTC", "uk")).status shouldBe 200
    changed shouldBe Vector("language")
    // No figure depends on an address.
    file(
      "project.json",
      """{"zone": "UTC", "language": "en", "links": {"grant": "https://example.org/grant"}}"""
    )
    changed shouldBe empty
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
      "newer" -> ujson.Arr(),
      "certain" -> ujson.Arr(),
      "lacks" -> ujson.Null,
      "estimated" -> ujson.Obj()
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

  private val Differences = "report-2025/local/differences.tsv"
  private val Decisions = "api/reports/2025/decisions"
  private val Undecided = "api/reports/2025/undecided"
  private val Restore = "api/reports/2025/decisions/restore"
  private val DifferencesHeader =
    "activity\trule\taccount\tvalue\tcompare\tby_value\tby_compare\tdetail\tdecision\treason"

  private def differing(account: String, compare: String, decided: String): String =
    s"contest\tnew\t$account\twiki:0\t$compare\tyes\tno\tregistered 2025-03-12\t$decided"

  /** Two values compared for one account, one for another, a named editor and a decision that meets
    * no difference.
    */
  private val Table = Vector(
    "# incomplete: not counted: lost",
    DifferencesHeader,
    differing("ExampleUser", "global:0", "\t"),
    differing("ExampleEditor", "global:0", "count\tasked"),
    differing("ExampleUser", "no-edits-before:0", "\t"),
    "contest\tnamed\tExampleSigner\teditors\tany edit\tyes\tno\tno edit on xx.wikipedia\t\t",
    "photos\tphoto-person\tExampleGone\t\t\t\t\t\tleave-out\ta bot"
  )

  /** With the report of 2025 and the table `lines` of its differences. */
  private def withTable(lines: String*): Fixture =
    val fixture = Fixture()
    fixture.file("report-2025/notes.txt", "notes")
    fixture.file(Differences, lines*)
    fixture

  private def asking(
      version: String,
      account: String,
      verdict: Option[String],
      reason: String,
      rule: String = "new",
      activity: String = "contest"
  ): String =
    ujson.write(
      ujson.Obj(
        "version" -> version,
        "activity" -> activity,
        "rule" -> rule,
        "account" -> account,
        "verdict" -> verdict.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
        "reason" -> reason
      )
    )

  private def cards(view: ujson.Value): Vector[ujson.Value] = view("cards").arr.toVector

  private def accountsOf(view: ujson.Value): Vector[String] = cards(view).map(_("account").str)

  private def card(view: ujson.Value, account: String): ujson.Value =
    cards(view).find(_("account").str == account).getOrElse(fail(s"no card of $account"))

  /** The lines of the table as they are now. */
  private def tableOf(fixture: Fixture): Vector[String] =
    Files.readString(fixture.dir.resolve(Differences), UTF_8).split("\n", -1).toVector.dropRight(1)

  /** The names of the files beside the table, so that no part file is left. */
  private def beside(fixture: Fixture): Set[String] =
    Using.resource(Files.list(fixture.dir.resolve("report-2025/local")))(
      _.iterator.asScala.map(_.getFileName.toString).toSet
    )

  "GET api/reports/{year}/decisions" should "give a card for each activity, rule and account" in {
    val fixture = withTable(Table*)
    import fixture.*
    val view = status(get(Decisions), 200)
    accountsOf(view) shouldBe Vector("ExampleUser", "ExampleEditor", "ExampleSigner", "ExampleGone")
    val user = card(view, "ExampleUser")
    user("compared").arr.map(_("compare").str) shouldBe Vector("global:0", "no-edits-before:0")
    user("compared")(0) shouldBe ujson.Obj(
      "value" -> "wiki:0",
      "compare" -> "global:0",
      "byValue" -> true,
      "byCompare" -> false,
      "detail" -> "registered 2025-03-12",
      "found" -> ujson.Arr(
        ujson.Obj("kind" -> "registered", "date" -> "2025-03-12", "works" -> "", "more" -> 0)
      )
    )
    (user("verdict"), user("reason").str, user("canDecide").bool) shouldBe (ujson.Null, "", true)
    val editor = card(view, "ExampleEditor")
    (editor("verdict").str, editor("reason").str) shouldBe ("count", "asked")
    card(view, "ExampleSigner")("canDecide").bool shouldBe false
    card(view, "ExampleGone")("compared") shouldBe ujson.Arr()
    card(view, "ExampleGone")("verdict").str shouldBe "leave-out"
    view("undecided").num shouldBe 1
    view("version").str should fullyMatch regex "[0-9a-f]{64}"
    view("hasMore").bool shouldBe false
    view("keptAside").bool shouldBe false
    view("problems") shouldBe ujson.Arr()
  }

  it should "tell what was found as data, each form of it, and nothing of another text" in {
    val fixture = Fixture()
    import fixture.*
    def found(rule: String, compare: String, detail: String) =
      file(
        Differences,
        DifferencesHeader,
        s"contest\t$rule\tExampleUser\tvalue\t$compare\tyes\tno\t$detail\t\t"
      )
      val view = card(status(get(Decisions), 200), "ExampleUser")("compared")(0)
      view("detail").str shouldBe detail
      view("found").arr.toVector.map(of =>
        (of("kind").str, of("date").strOpt.getOrElse(""), of("works").str, of("more").num.toInt)
      )
    def dated(kind: String, date: String) = (kind, date, "", 0)
    val day = "2025-03-10"
    found("new", "global:0", s"registered $day; unified account registered $day") shouldBe
      Vector(dated("registered", day), dated("unified", day))
    found("new", "global:0", "registered on an unknown date") shouldBe
      Vector(dated("registered-unknown", ""))
    found("new", "global:0", s"registered $day, on an unknown date, so long ago") shouldBe
      Vector(dated("registered-long-ago", ""), dated("registered-elsewhere", day))
    found("new", "global:0", "registered on an unknown date, so long ago") shouldBe
      Vector(dated("registered-long-ago", ""))
    found("new", "global:0", "unified account registered on an unknown date") shouldBe
      Vector(dated("unified-unknown", ""))
    found("new", "no-edits-before:0", s"edited before $day; no edit before $day") shouldBe
      Vector(dated("edited", day), dated("not-edited", day))
    found("new", "no-edits-before:0", s"not known whether edited before $day") shouldBe
      Vector(dated("edited-unknown", day))
    val files = Vector.tabulate(10)(at => s"File:$at.jpg").mkString("; ")
    found("photo-person", "author", s"$files; and 3 more") shouldBe
      Vector(("works", "", files, 3))
    found("tagged", "source", "Example article; Another") shouldBe
      Vector(("works", "", "Example article; Another", 0))
    found("new", "global:0", "a note of an older bot") shouldBe empty
    found("named", "any-edit", "no edit on xx.wikipedia") shouldBe empty
  }

  it should "tell of an activity by the register, else by the report, else that none has it" in {
    val fixture = Fixture()
    import fixture.*
    val named = "contest\tExample contest\tcontests\t2025-03-10\t2025-03-20\txx.wikipedia\t" +
      "category\tExample articles\t\t\t"
    val photos = "\t\t\t\t\tcommons.wikimedia\tcategory\tExample photos\t\t\t"
    register(named, "contest" + photos)
    count(keep = false, history = false)
    file(
      Differences,
      DifferencesHeader,
      differing("ExampleUser", "global:0", "\t"),
      "contest\tphoto-person\tExampleUser\tuploader\tauthor\tyes\tno\tExample.jpg\t\t",
      "gone\tnew\tExampleUser\twiki:0\tglobal:0\tyes\tno\t\t\t"
    )
    def told =
      cards(status(get(Decisions), 200)).map(of =>
        (of("activityName").strOpt.getOrElse("no name"), strings(of("wikis")))
      )
    val both = Vector("xx.wikipedia", "commons.wikimedia")
    told shouldBe Vector(
      "Example contest" -> both,
      "Example contest" -> Vector("commons.wikimedia"),
      "no name" -> Vector.empty
    )
    withClue("the report has the wikis of the accounts: ") {
      file("activities.tsv", "nothing")
      told shouldBe
        Vector("Example contest" -> both, "Example contest" -> both, "no name" -> Vector.empty)
    }
    Files.delete(dir.resolve("report-2025/report.json"))
    told shouldBe
      Vector("no name" -> Vector.empty, "no name" -> Vector.empty, "no name" -> Vector.empty)
  }

  it should "tell the programme of an activity as it tells its name" in {
    val fixture = withTable(Table*)
    import fixture.*
    def programmes = cards(status(get(Decisions), 200)).map(_("programme").str).distinct
    programmes shouldBe Vector("")
    register(accounts("contest", "people.txt"))
    file("people.txt", "ExampleUser")
    programmes shouldBe Vector("contests", "")
    count(keep = false, history = false)
    file("activities.tsv", "nothing")
    file(Differences, Table*)
    withClue("by the report: ")(programmes shouldBe Vector("contests", ""))
  }

  it should "tell the lists that name an editor on a card of that rule alone" in {
    val fixture = withTable(Table*)
    import fixture.*
    file("lists/people.txt", "ExampleSigner")
    register(
      "contest\tcontest\tcontests\t2025-03-10\t2025-03-20\txx.wikipedia\tpeople-page\t" +
        "Project:Example\teditors\t\t",
      "contest\t\t\t\t\t\taccounts\tlists/people.txt\teditors\t\t"
    )
    val view = status(get(Decisions), 200)
    card(view, "ExampleSigner")("lists") shouldBe ujson.Arr(
      ujson.Obj("source" -> "people-page", "name" -> "Project:Example", "wiki" -> "xx.wikipedia"),
      ujson.Obj("source" -> "accounts", "name" -> "people.txt", "wiki" -> "")
    )
    card(view, "ExampleUser")("lists") shouldBe ujson.Arr()
  }

  it should "tell whether rules.tsv compares a value, and yes when it cannot be read" in {
    val fixture = withTable(Table*)
    import fixture.*
    def compares = status(get(Decisions), 200)("compares").bool
    compares shouldBe false
    file("rules.tsv", "rule\tvalue\tcompare", "new\twiki:0\t")
    compares shouldBe false
    file("rules.tsv", "rule\tvalue\tcompare", "new\twiki:0\tglobal:0")
    compares shouldBe true
    file("rules.tsv", "rule\tvalue\tcompare", "tagged\ttag\t")
    compares shouldBe false
    file("rules.tsv", "rule\tvalue\tcompare", "tagged\ttag\tsource")
    compares shouldBe true
    file("rules.tsv", "nothing")
    compares shouldBe true
  }

  it should "tell that the edits with a hashtag are compared where the year asks for sources" in {
    val fixture = withTable(Table*)
    import fixture.*
    file("report-2024/notes.txt", "notes")
    def tagged(year: Int, counts: String) =
      s"week\tExample week\tcontent\t$year-03-10\t$year-03-20\txx.wikipedia\thashtag\t" +
        s"#ExampleWeek\t$counts\t\t"
    def compares(year: Int = 2025) =
      status(get(s"api/reports/$year/decisions"), 200)("compares").bool
    register(tagged(2025, ""))
    compares() shouldBe false
    register(tagged(2025, "sources"))
    compares() shouldBe true
    compares(2024) shouldBe false
    file("rules.tsv", "rule\tscope\tvalue\tcompare", "tagged\tweek\tsource\t")
    compares() shouldBe false
    file(
      "rules.tsv",
      "rule\tscope\tvalue\tcompare",
      "tagged\t\tsource\t",
      "tagged\tweek\ttag\tsource"
    )
    compares() shouldBe true
  }

  it should "tell of what a save would not keep" in {
    val fixture = withTable("# mine" +: Table.drop(1)*)
    status(fixture.get(Decisions), 200)("hasMore").bool shouldBe true
  }

  it should "have no cards without a table, and say whether one was kept aside" in {
    val fixture = Fixture()
    import fixture.*
    file("report-2025/notes.txt", "notes")
    val view = status(get(Decisions), 200)
    (view("version").str, view("cards"), view("problems"), view("keptAside").bool) shouldBe
      ("", ujson.Arr(), ujson.Arr(), false)
    file("report-2025/local/differences-before-20250601-120000.tsv", Table*)
    status(get(Decisions), 200)("keptAside").bool shouldBe true
  }

  it should "give the problems of a table that cannot be read, and no cards" in {
    val rows = Vector(
      differing("ExampleUser", "global:0", "count\ta secret"),
      differing("ExampleUser", "no-edits-before:0", "leave-out\t")
    )
    val fixture = withTable(DifferencesHeader +: rows*)
    import fixture.*
    def refusedAsItIs(): ujson.Value =
      val before = Files.readAllBytes(dir.resolve(Differences)).toVector
      val view = status(get(Decisions), 200)
      view("cards") shouldBe ujson.Arr()
      view("version").str should not be empty
      status(put(Decisions, asking(view("version").str, "ExampleUser", Some("count"), "")), 422)
      Files.readAllBytes(dir.resolve(Differences)).toVector shouldBe before
      text(get(Decisions)) should not include "secret"
      view("problems")(0)
    val twice = refusedAsItIs()
    (twice("role").str, twice("file").str, twice("folder").str) shouldBe
      ("report", "differences.tsv", "report-2025/local")
    (twice("line").num, twice("column").str) shouldBe (3, "decision")
    // As a spreadsheet saves it, with its mark of the encoding.
    Files.write(dir.resolve(Differences), ("\uFEFF" + Table.mkString("\n")).getBytes(UTF_16LE))
    refusedAsItIs()("message").str should include("UTF-8")
  }

  it should "answer 404 for what is no year with a report's folder" in {
    val fixture = withTable(Table*)
    import fixture.*
    val elsewhere = Files.createDirectory(dir.resolveSibling("elsewhere"))
    write(elsewhere.resolve("notes.txt"), Vector("notes"))
    Files.createSymbolicLink(dir.resolve("report-2023"), elsewhere)
    for year <- Vector("2022", "2023", "02025", "..", "year") do
      status(guarded(handlers, s"api/reports/$year/decisions"), 404)
      status(put(s"api/reports/$year/decisions", asking("", "ExampleUser", None, "")), 404)
      status(post(s"api/reports/$year/decisions/restore", "{}"), 404)
  }

  "GET api/reports/{year}/undecided" should "tell how many wait as the decisions do, and nobody" in {
    val fixture = withTable(Table*)
    import fixture.*
    def undecided = status(get(Undecided), 200)("undecided")
    status(get(Undecided), 200) shouldBe ujson.Obj("undecided" -> 1)
    val version = status(get(Decisions), 200)("version").str
    status(put(Decisions, asking(version, "ExampleUser", Some("count"), "")), 200)
    undecided shouldBe ujson.Num(0)
    file(Differences, "nothing")
    withClue("a table that does not read: ")(undecided shouldBe ujson.Null)
    Files.delete(dir.resolve(Differences))
    withClue("no table: ")(undecided shouldBe ujson.Null)
    withClue("no report: ") {
      status(get("api/reports/2024/undecided"), 200) shouldBe ujson.Obj("undecided" -> ujson.Null)
    }
    handlers.allowed(Undecided.split("/").toVector) shouldBe Vector(Method.Get)
  }

  "PUT api/reports/{year}/decisions" should "write one verdict on both rows of a card" in {
    val fixture = withTable(Table*)
    import fixture.*
    val first = status(get(Decisions), 200)
    val asked = asking(first("version").str, "exampleUser", Some("leave-out"), "a\tb\n\"c\"")
    val view = status(put(Decisions, asked), 200)
    val user = card(view, "ExampleUser")
    (user("verdict").str, user("reason").str) shouldBe ("leave-out", "a b \"c\"")
    view("undecided").num shouldBe 0
    view("version").str should not be first("version").str
    status(get(Decisions), 200) shouldBe view
    accountsOf(view) shouldBe accountsOf(first)
    val decided = "leave-out\ta b \"c\""
    // The rows, the mark and the other decisions are as they were.
    tableOf(fixture) shouldBe Table
      .updated(2, differing("ExampleUser", "global:0", decided))
      .updated(4, differing("ExampleUser", "no-edits-before:0", decided))
    beside(fixture) shouldBe Set("differences.tsv")
  }

  it should "change no byte for another version than the file's" in {
    val fixture = withTable(Table*)
    import fixture.*
    val version = status(get(Decisions), 200)("version").str
    val asked = asking(version, "ExampleUser", Some("count"), "")
    status(put(Decisions, asked), 200)
    val after = tableOf(fixture)
    status(put(Decisions, asked), 412)
    withClue("the version comes before the card: ") {
      status(put(Decisions, asking(version, "ExampleOther", Some("count"), "")), 412)
    }
    tableOf(fixture) shouldBe after
    Files.delete(dir.resolve(Differences))
    status(put(Decisions, asked), 412)
    status(put(Decisions, asking("", "ExampleUser", Some("count"), "")), 404)
    beside(fixture) shouldBe empty
  }

  it should "clear a decision, and the card with it when it meets no difference" in {
    val fixture = withTable(Table*)
    import fixture.*
    def version = status(get(Decisions), 200)("version").str
    val editor = status(put(Decisions, asking(version, "ExampleEditor", None, "")), 200)
    card(editor, "ExampleEditor")("verdict") shouldBe ujson.Null
    editor("undecided").num shouldBe 2
    val gone = asking(version, "ExampleGone", None, " ", "photo-person", "photos")
    accountsOf(status(put(Decisions, gone), 200)) shouldBe
      Vector("ExampleUser", "ExampleEditor", "ExampleSigner")
    tableOf(fixture) should have size (Table.size - 1L)
  }

  it should "keep a changed card in its place" in {
    val more = "photos\tphoto-person\tExampleOther\t\t\t\t\t\tcount\t"
    val fixture = withTable(Table :+ more*)
    import fixture.*
    val first = status(get(Decisions), 200)
    val asked =
      asking(first("version").str, "ExampleGone", Some("count"), "", "photo-person", "photos")
    accountsOf(status(put(Decisions, asked), 200)) shouldBe accountsOf(first)
  }

  it should "take a reason on a named editor, and no verdict" in {
    val fixture = withTable(Table*)
    import fixture.*
    val version = status(get(Decisions), 200)("version").str
    val refused =
      put(Decisions, asking(version, "ExampleSigner", Some("count"), "asked", "named"))
    status(refused, 422)
    why(refused) should include("list")
    tableOf(fixture) shouldBe Table
    val view =
      status(put(Decisions, asking(version, "ExampleSigner", None, "asked", "named")), 200)
    card(view, "ExampleSigner")("reason").str shouldBe "asked"
    view("undecided").num shouldBe 1
  }

  it should "make no card that the file lacks" in {
    val fixture = withTable(Table*)
    import fixture.*
    val version = status(get(Decisions), 200)("version").str
    for asked <- Vector(
        asking(version, "ExampleOther", Some("count"), ""),
        asking(version, " ", Some("count"), ""),
        asking(version, "ExampleUser", Some("count"), "", rule = "improved"),
        asking(version, "ExampleUser", Some("count"), "", rule = "nothing"),
        asking(version, "ExampleUser", Some("count"), "", activity = "photos")
      )
    do status(put(Decisions, asked), 404)
    tableOf(fixture) shouldBe Table
  }

  it should "write nothing when the table would lose a decision by it" in {
    // An id of an earlier register, which the table has in its first column when it is written.
    val rows = Vector(
      "account\tactivity\trule\tdecision",
      "ExampleUser\t#photos\tnew\tcount",
      "ExampleEditor\tcontest\tnew\tcount"
    )
    val fixture = withTable(rows*)
    import fixture.*
    val version = status(get(Decisions), 200)("version").str
    status(put(Decisions, asking(version, "ExampleEditor", Some("leave-out"), "")), 422)
    tableOf(fixture) shouldBe rows
  }

  it should "leave the table as it was when it cannot be written, and tell no name" in {
    val fixture = withTable(Table*)
    import fixture.*
    val version = status(get(Decisions), 200)("version").str
    val local = dir.resolve("report-2025/local").toFile
    local.setWritable(false) shouldBe true
    assume(!Files.isWritable(local.toPath), "root writes everywhere")
    val refused =
      try put(Decisions, asking(version, "ExampleUser", Some("count"), "secret"))
      finally local.setWritable(true): Unit
    status(refused, 422)
    for hidden <- Vector("secret", "ExampleUser", dir.toString) do
      why(refused) should not include hidden
    tableOf(fixture) shouldBe Table
    beside(fixture) shouldBe Set("differences.tsv")
  }

  it should "neither read nor write a table that is a link" in {
    val fixture = Fixture()
    import fixture.*
    file("report-2025/notes.txt", "notes")
    val outside = write(dir.resolveSibling("differences.tsv"), Table)
    Files.createDirectory(dir.resolve("report-2025/local"))
    val link = dir.resolve(Differences)
    Files.createSymbolicLink(link, outside)
    def notOpened() =
      val view = status(get(Decisions), 200)
      view("cards") shouldBe ujson.Arr()
      view("problems").arr should have size 1
      status(
        put(Decisions, asking(view("version").str, "ExampleUser", Some("count"), "")),
        422
      )
      status(post(Restore, "{}"), 409)
      Files.readString(outside, UTF_8) shouldBe Table.map(_ + "\n").mkString
    notOpened()
    Files.isSymbolicLink(link) shouldBe true
    withClue("its folder a link: ") {
      Files.delete(link)
      Files.delete(link.getParent)
      Files.createSymbolicLink(link.getParent, outside.getParent)
      notOpened()
    }
  }

  "POST api/reports/{year}/decisions/restore" should "put back the last table kept aside" in {
    val fixture = Fixture()
    import fixture.*
    file("report-2025/local/differences-before-20250601-120000.tsv", "earlier")
    val last = "differences-before-20250601-120000-2.tsv"
    val aside = file(s"report-2025/local/$last", Table*)
    val view = status(post(Restore, "{}"), 200)
    accountsOf(view) should contain("ExampleGone")
    view("keptAside").bool shouldBe false
    tableOf(fixture) shouldBe Table
    Files.readString(aside, UTF_8) shouldBe Table.map(_ + "\n").mkString
    beside(fixture) shouldBe
      Set("differences.tsv", last, "differences-before-20250601-120000.tsv")
    status(post(Restore, "{}"), 409)
  }

  it should "write nothing when it cannot, and put back a table that cannot be read as it is" in {
    val fixture = Fixture()
    import fixture.*
    val aside = file("report-2025/local/differences-before-20250601-120000.tsv", "earlier")
    val local = aside.getParent.toFile
    local.setWritable(false) shouldBe true
    assume(!Files.isWritable(local.toPath), "root writes everywhere")
    try status(post(Restore, "{}"), 422)
    finally local.setWritable(true): Unit
    beside(fixture) shouldBe Set(aside.getFileName.toString)
    status(post(Restore, "{}"), 200)("problems").arr should not be empty
    tableOf(fixture) shouldBe Vector("earlier")
  }

  it should "answer 409 over a link that leads nowhere, and 404 with nothing to put back" in {
    val fixture = Fixture()
    import fixture.*
    file("report-2025/notes.txt", "notes")
    status(post(Restore, "{}"), 404)
    val name = "report-2025/local/differences-before-20250601-120000.tsv"
    val aside = file(name, Table*)
    val link = dir.resolve(Differences)
    Files.createSymbolicLink(link, dir.resolve("gone.tsv"))
    status(post(Restore, "{}"), 409)
    Files.isSymbolicLink(link) shouldBe true
    Files.delete(link)
    val outside = Files.move(aside, dir.resolveSibling("aside.tsv"))
    Files.createSymbolicLink(aside, outside)
    status(post(Restore, "{}"), 404)
    beside(fixture) shouldBe Set("differences-before-20250601-120000.tsv")
  }

  "A verdict saved" should "be taken by the next count, and is not in the figures until then" in {
    val fixture = Fixture()
    import fixture.*
    val wiki = Example.Wikipedia
    register(
      s"contest\tcontest\tcontests\t2025-03-10\t2025-03-20\t$wiki\taccounts\tnamed.txt\teditors\t\t"
    )
    file("named.txt", "ExampleUser")
    file("rules.tsv", "rule\tvalue\tcompare", "new\twiki:0\tglobal:0")
    val registered = Example.account("ExampleUser", Some(Example.Inside))
    def counted(): Unit = countOn(
      FakeReads(
        users = Map((wiki, "ExampleUser") -> registered),
        registrations = Map("ExampleUser" -> Example.Before)
      ),
      keep = false,
      history = false
    )
    def newEditors =
      val report = status(get("api/reports/2025"), 200)("report")
      report("activities")(0)("figures").arr
        .find(_("metric").str == "new_editors")
        .map(_("value").num)
    counted()
    newEditors shouldBe Some(1)
    val before = status(get(Decisions), 200)
    (before("undecided").num, before("notInFigures").bool, before("compares").bool) shouldBe
      (1, false, true)
    val asked = asking(before("version").str, "ExampleUser", Some("leave-out"), "came before")
    status(put(Decisions, asked), 200)("notInFigures").bool shouldBe true
    counted()
    newEditors shouldBe Some(0)
    val after = status(get(Decisions), 200)
    after("notInFigures").bool shouldBe false
    (card(after, "ExampleUser")("verdict").str, card(after, "ExampleUser")("reason").str) shouldBe
      ("leave-out", "came before")
  }

  "A count" should "give the same report, byte for byte, whatever budget the project has" in {
    def files(budget: Fixture => Unit) =
      val fixture = Fixture()
      import fixture.*
      register(typed("photos", "2025-03-10", "2025-03-20"))
      affiliate()
      targets(2025 -> 10)
      budget(fixture)
      status(post("api/check", """{"year": 2025}"""), 200)("problems") shouldBe ujson.Arr()
      count(keep = false, history = false)
      changed shouldBe empty
      val report = dir.resolve("report-2025")
      Using.resource(Files.walk(report))(
        _.iterator.asScala
          .filter(Files.isRegularFile(_))
          .map(file => report.relativize(file).toString -> Files.readString(file, UTF_8))
          .toMap
      )
    val without = files(_ => ())
    without.keySet should contain allOf ("report.json", "report.wiki", "totals.tsv")
    files(of => BudgetFixture.kept(of.dir, 2025)) shouldBe without
    files(of => BudgetFixture.spent(of.dir, 2025)) shouldBe without
    // A table that does not read says nothing to a count either.
    files(_.file("budget/lines.tsv", "Example prizes\t123.45"): Unit) shouldBe without
  }

  it should "be told as not in the figures also when the register is gone or no table" in {
    val fixture = Fixture()
    import fixture.*
    register(typed("photos", "2025-03-10", "2025-03-20"))
    count(keep = false, history = false)
    def notInFigures = status(get(Decisions), 200)("notInFigures").bool
    file(Differences, DifferencesHeader, differing("ExampleUser", "global:0", "\t"))
    file("activities.tsv", "nothing")
    notInFigures shouldBe false
    file(Differences, Table*)
    notInFigures shouldBe true
    Files.delete(dir.resolve("activities.tsv"))
    notInFigures shouldBe true
  }

  "A changing request" should "need JSON as its content type" in {
    val fixture = Fixture()
    import fixture.*
    for (method, path) <- Vector(
        Method.Put -> "api/project/settings",
        Method.Post -> "api/check",
        Method.Post -> "api/runs",
        Method.Post -> "api/runs/current/stop",
        Method.Put -> Decisions,
        Method.Post -> Restore,
        Method.Post -> "api/budget/expenses/headings",
        Method.Put -> "api/budget/expenses",
        Method.Put -> "api/budget/expense-lines",
        Method.Put -> "api/budget/rates",
        Method.Put -> "api/budget/payments",
        Method.Post -> "api/budget/moves",
        Method.Post -> "api/budget/moves/remove"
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
    val asked = settings("UTC", "en")
    for body <- bodies ++ Vector(
        asked.replace("\"UTC\"", "null"),
        """{"zone": "UTC", "language": "en"}""",
        asked.replace("\"grant\":null", "\"grant\":5")
      )
    do withClue(body)(status(put("api/project/settings", body), 400))
    val decision = asking("", "ExampleUser", None, "")
    for body <- bodies ++ Vector(
        decision.replace("null", "\"perhaps\""),
        decision.replace("null", "true"),
        decision.replace("\"verdict\":null,", ""),
        decision.replace("\"reason\":\"\"", "\"reason\":null")
      )
    do withClue(body)(status(put(Decisions, body), 400))
    for body <- Vector("", "nothing", "[]") do withClue(body)(status(post(Restore, body), 400))
  }

  "A route" should "take only its methods" in {
    val fixture = Fixture()
    import fixture.*
    val refused = get("api/runs")
    status(refused, 405)
    refused.headers shouldBe Vector("Allow" -> "POST")
    post("api/project", "{}").headers shouldBe Vector("Allow" -> "GET")
    handlers.allowed(Vector("api", "project", "settings")) shouldBe Vector(Method.Put)
    handlers.allowed(Vector("api", "nothing")) shouldBe empty
    val both = post(Decisions, "{}")
    status(both, 405)
    both.headers shouldBe Vector("Allow" -> "GET, PUT")
    why(both) shouldBe "this address takes only GET and PUT"
    handlers.allowed(Decisions.split("/").toVector) shouldBe Vector(Method.Get, Method.Put)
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

  private val Live = s"$Current/live"

  "GET api/runs/current/live" should "give the report of what is counted so far" in {
    val (fixture, reads) = controlled("one", "two")
    import fixture.*
    affiliate()
    targets(2025 -> 0)
    status(get(Live), 404)("why").str shouldBe "there is no report of a count that runs"
    status(post("api/runs", """{"year": 2025, "keep": false, "history": false}"""), 202)
    eventually(status(get(Live), 200))
    reads.isAsked("one") shouldBe true
    val first = status(get(Live), 200)
    first("number") shouldBe status(get(Current), 200)("live")
    val none = first("report")("report")
    none("activities").arr shouldBe empty
    none("notCounted").arr.map(_("failure").str).toSet shouldBe Set("waiting")
    none("whole")("targets")(0)("target").num shouldBe 0
    none("whole")("targets")(0)("reached")("value").isNull shouldBe true
    first("report")("certain").arr shouldBe empty
    reads.open("one")
    reads.isAsked("two") shouldBe true
    eventually(status(get(Live), 200)("number").num should be > first("number").num)
    val next = status(get(Live), 200)("report")
    next("report")("activities").arr.map(_("id").str) shouldBe Seq("one")
    for of <- Vector("changed", "files", "newer") do next(of).arr shouldBe empty
    // Nothing is written of it.
    status(get("api/reports/2025"), 404)
    reads.open("two")
    eventually(status(get(Current), 200)("ended").str shouldBe "done")
    status(get(Live), 404)
    status(get(Current), 200)("live").isNull shouldBe true
    status(get("api/reports/2025"), 200)("certain").arr shouldBe empty
  }

  it should "tell which targets are reached for certain, as of a finished report" in {
    val (fixture, reads) = controlled("held")
    import fixture.*
    affiliate()
    targets(2025 -> 3)
    val held = "held\theld\tcontests\t2025-03-10\t2025-03-20\tuk.wikipedia\tcategory\theld\t\t\t"
    register(typed("photos", "2025-03-10", "2025-03-20"), held)
    status(post("api/runs", """{"year": 2025, "keep": false, "history": false}"""), 202)
    reads.isAsked("held") shouldBe true
    val files = ujson.Arr(ujson.Obj("metric" -> "files", "programme" -> ujson.Null))
    eventually(status(get(Live), 200)("report")("certain") shouldBe files)
    reads.open("held")
    eventually(status(get(Current), 200)("ended").str shouldBe "done")
    status(get("api/reports/2025"), 200)("certain") shouldBe files
  }

  "The people of an activity" should "be the count's by its own address, and the saved report's by the year's" in {
    val (fixture, reads) = controlled("held")
    import fixture.*
    val signUp = accounts("contest", "signed-up.txt")
    val held = "held\theld\tcontests\t2025-03-10\t2025-03-20\tuk.wikipedia\tcategory\theld\t\t\t"
    register(signUp)
    file("signed-up.txt", "ExampleEarlier")
    count(keep = false, history = false)
    text(get("api/reports/2025/people/contest")) should include("ExampleEarlier")
    register(signUp, held)
    file("signed-up.txt", "ExampleUser")
    status(post("api/runs", """{"year": 2025, "keep": false, "history": false}"""), 202)
    reads.isAsked("held") shouldBe true
    eventually(status(get(Live), 200)("report")("report")("activities").arr should have size 1)
    def accountsAt(path: String) = status(get(path), 200)("people").arr.map(_("account").str)
    accountsAt(s"$Current/people/contest") shouldBe Seq("ExampleUser")
    accountsAt("api/reports/2025/people/contest") shouldBe Seq("ExampleEarlier")
    status(get(s"$Current/people/held"), 404)("why").str shouldBe
      "the count has no such activity yet"
    status(get("api/reports/2024/people/contest"), 404)
    status(post(s"$Current/people/contest", "{}"), 405)
    for answer <- Vector(get(Live), get(Current), get("api/reports/2025")) do
      text(answer) should not include "ExampleUser"
    status(post(s"$Current/stop", "{}"), 200)
    eventually(status(get(Current), 200)("ended").str shouldBe "stopped")
    accountsAt("api/reports/2025/people/contest") shouldBe Seq("ExampleEarlier")
    text(get(s"$Current/people/contest")) should not include "ExampleUser"
    status(get(s"$Current/people/contest"), 404)
  }

  "A report whose file somebody has changed" should "be shown without a target reached for certain" in {
    val fixture = Fixture()
    import fixture.*
    affiliate()
    targets(2025 -> 3)
    register(typed("photos", "2025-03-10", "2025-03-20"))
    count(keep = false, history = false)
    val path = dir.resolve("report-2025/report.json")
    val good = ujson.read(Files.readString(path))
    status(get("api/reports/2025"), 200)("certain").arr should have size 1
    def changed(change: ujson.Value => Unit) =
      val data = ujson.copy(good)
      change(data)
      Files.writeString(path, ujson.write(data)): Unit
      val report = status(get("api/reports/2025"), 200)
      (report("state").str, report("certain").arr.size)
    changed(_("whole")("programmes")(0)("overlap") = "most") shouldBe ("ready", 0)
    changed(_("activities")(0)("within") = "photos") shouldBe ("ready", 0)
  }

  "No answer" should "hold an account but those of names, people and decisions, nor the folder's path" in {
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
    withClue("the table has the account: ") {
      Files.delete(dir.resolve(Differences))
      status(post(Restore, "{}"), 200)
      text(get(Decisions)) should include("ExampleEditor")
    }
    val version = json(get(Decisions))("version").str
    val report = get("api/reports/2025")
    status(report, 200)("state").str shouldBe "ready"
    val files = strings(json(report)("files")).map(name => get(s"api/reports/2025/files/$name"))
    files.map(_.status) shouldBe Vector(200, 200, 200)
    val answers = (report +: files) ++ Vector(
      get("api/reports/2025/files/people.tsv"),
      get("api/reports/2025/people/photos"),
      get("api/project"),
      put("api/project/settings", settings("UTC", "en")),
      get("api/documents/register"),
      get("api/documents/not-people"),
      get("api/names/gone.txt"),
      post("api/check", """{"year": 2025}"""),
      post("api/runs", """{"year": 2024, "keep": false, "history": false}"""),
      post("api/runs", """{"year": 2025, "keep": false, "history": false}"""),
      get("api/runs/current"),
      get(Undecided),
      put(
        Decisions,
        asking("", "ExampleEditor", Some("count"), "came for it", activity = "photos")
      ),
      put(Decisions, asking(version, "ExampleUser", Some("count"), "came for it")),
      post(Restore, "{}")
    )
    for answer <- answers.map(text) do
      for hidden <- Vector(
          "ExampleUser",
          "ExampleMuseum",
          "ExampleEditor",
          "came for it",
          dir.getParent.toString
        )
      do answer should not include hidden
  }
