package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, FutureTask, TimeUnit}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.Outcome
import ua.org.wikimedia.mediawiki4s.bots.ui.{Method, Request, Response}

class PublishedFilesSpec extends AnyFlatSpec with Matchers with Eventually with InputFiles:
  import PublishedFixture.*

  override implicit val patienceConfig: PatienceConfig = PatienceConfig(Span(30, Seconds))

  private val Figures = "published-2025.tsv"
  private val Reading = "published-2025.json"
  private val Names = "published-names.tsv"
  private val Said = "published-explained.tsv"

  private val Nothing = ujson.Obj()

  private def fixture(): PublishedFixture = fixture(None)

  private def fixture(contact: Option[String]): PublishedFixture =
    PublishedFixture(
      Files.createDirectory(folder().resolve("example-project")),
      contact,
      () => Outcome.Done
    )

  private def answer(response: Response, status: Int): ujson.Value =
    val text = String(response.body, UTF_8)
    withClue(text)(response.status shouldBe status)
    ujson.read(text)

  private def ok(response: Response): ujson.Value = answer(response, 200)

  private def read(of: PublishedFixture): ujson.Value = ok(of.post("read", Nothing))

  private def strings(of: ujson.Value): Vector[String] = of.arr.map(_.str).toVector

  /** Everything in the project's folder, to tell that nothing was written. */
  private def files(of: PublishedFixture): Map[String, String] =
    val dir = of.path("")
    val all = Using.resource(Files.list(dir))(_.iterator.asScala.toVector)
    all
      .filter(Files.isRegularFile(_))
      .map(file => file.getFileName.toString -> Files.readString(file))
      .toMap

  /** A pair as the page asks for it when it shows the `view`. */
  private def asPaired(view: ujson.Value, pair: (String, ujson.Value)*) =
    ujson.Obj.from(
      Vector("version" -> view("names")("version"), "figures" -> view("figuresVersion")) ++ pair
    )

  private def pair(of: PublishedFixture, name: String, direction: ujson.Value, ids: ujson.Value) =
    of.put(
      "names",
      asPaired(
        ok(of.get()),
        "name" -> name,
        "direction" -> direction,
        "programmes" -> ids
      )
    )

  private def pairDirection(of: PublishedFixture, name: String, ids: ujson.Value) =
    of.put(
      "directions",
      asPaired(
        ok(of.get()),
        "name" -> name,
        "directions" -> ids
      )
    )

  private def explain(of: PublishedFixture, finding: ujson.Value, reason: String): Response =
    explainAll(of, Vector(finding), reason)

  private def explainAll(of: PublishedFixture, findings: Vector[ujson.Value], reason: String) =
    of.put("explained", explaining(ok(of.get())("explainedVersion"), findings, reason))

  private def explaining(version: ujson.Value, findings: Vector[ujson.Value], reason: String) =
    ujson.Obj(
      "version" -> version,
      "findings" -> findings.map(finding =>
        ujson.Obj.from(
          Vector("key", "published", "counted").map(name => name -> finding(name))
        )
      ),
      "reason" -> reason
    )

  "GET published" should "tell a project with nothing read, and write nothing" in {
    val of = fixture()
    val before = files(of)
    val view = ok(of.get())
    view("year").num shouldBe 2025
    view("address").str shouldBe Address
    view("cannotRead") shouldBe ujson.Null
    view("reading") shouldBe ujson.Null
    view("notRead") shouldBe ujson.Null
    view("edited").bool shouldBe false
    for key <- Vector("figures", "findings", "explained", "problems", "workbooks") do
      view(key) shouldBe ujson.Arr()
    view("names")("ours")("programmes").arr.map(_("id").str) shouldBe Vector("photos", "talks")
    view("names")("ours")("directions") shouldBe
      ujson.Arr(ujson.Obj("id" -> "contests", "name" -> "Example contests"))
    files(of) shouldBe before
  }

  it should "give the figures once, with their findings by their ids" in {
    val of = fixture()
    read(of)("state").str shouldBe "saved"
    val before = files(of)
    val view = ok(of.get())
    val figures = view("figures").arr.toVector
    figures.map(_("figure").num.toInt) shouldBe Vector(100, 100, 200, 100)
    figures(2)("comment").str shouldBe "two walks"
    figures(2)("ours") shouldBe ujson.Null
    figures(1)("ours") shouldBe ujson.Arr("photos")
    figures(3)("sum") shouldBe ujson.Obj(
      "rows" -> ujson.Arr("Example photos"),
      "without" -> ujson.Arr(),
      "times" -> ujson.Null,
      "roundedTo" -> ujson.Null
    )
    val finding = view("findings")(0)
    finding("kind").str shouldBe "rows-left-out"
    finding("published").num shouldBe 100
    finding("counted").num shouldBe 300
    finding("namesAre").str shouldBe "published"
    finding("names") shouldBe ujson.Arr(ujson.Obj("name" -> "Example walks", "figure" -> 200))
    finding("figures") shouldBe ujson.Arr(figures(3)("id"))
    view("reading")("readAt").str shouldBe Now.toString
    view("reading")("sources").arr.map(_("kind").str).toVector shouldBe Vector("page", "tab")
    view("reading")("sources")(0)("address").str shouldBe
      "https://meta.wikimedia.org/wiki/Example_affiliate/Report_2025"
    view("reading")("sources")(1)("address").str should endWith(
      "/Example_Sheet-1/edit?gid=11#gid=11"
    )
    view("notRead")(1) shouldBe ujson.Obj(
      "place" -> Tab,
      "reason" -> "by-order",
      "values" -> ujson.Arr(Fairs),
      "text" -> s"directions without a heading of their own are called by their order: $Fairs"
    )
    view("names")("unpaired") shouldBe ujson.Obj(
      "programmes" -> ujson.Arr(ujson.Obj("name" -> "Example walks", "direction" -> Fairs)),
      "directions" -> ujson.Arr(Fairs)
    )
    files(of) shouldBe before
  }

  it should "say why the report cannot be read, and refuse to read it with that" in {
    def told(of: PublishedFixture, id: String) =
      ok(of.get())("cannotRead").str shouldBe id
      answer(of.post("read", Nothing), 422)("why").str should not be empty
      of.has(Figures) shouldBe false
    val none = fixture()
    none.write("project.json", """{"zone": "UTC", "language": "en"}""")
    told(none, "no-address")
    val other = fixture()
    other.settings("https://example.org/wiki/Report_2025")
    told(other, "not-wikimedia")
    val silent = fixture(Some("set the contact first"))
    told(silent, "no-contact")
    answer(silent.post("read", Nothing), 422)("why").str should include(
      "MEDIAWIKI4S_USER_AGENT is set without an operator contact"
    )
  }

  it should "take only a year, and only the methods of each address" in {
    val of = fixture()
    val request = of.handlers.allowed(Vector("api", "reports", "2025", "published"))
    request shouldBe Vector(Method.Get)
    for path <- Vector("read", "keep") do
      of.handlers.allowed(Vector("api", "reports", "2025", "published", path)) shouldBe
        Vector(Method.Post)
    for path <- Vector("names", "directions", "explained", "workbook") do
      of.handlers.allowed(Vector("api", "reports", "2025", "published", path)) shouldBe
        Vector(Method.Put)
    for year <- Vector("25", "x", "02025", "../2025") do
      of.handlers.allowed(Vector("api", "reports", year, "published")) shouldBe empty
    answer(of.post("read", ujson.Null), 400): Unit
    for path <- Vector("names", "directions", "explained", "workbook") do
      answer(of.put(path, Nothing), 400)
  }

  "A reading" should "be kept at once when nothing of a person's would be lost" in {
    val of = fixture()
    val first = read(of)
    first("state").str shouldBe "saved"
    first("changes") shouldBe ujson.Null
    PublishedTable.read(of.path(Figures)) shouldBe Right(Published)
    of.has(Reading) shouldBe true

    of.gives(OfYear, Photos.copy(figure = 101), Walks.copy(comment = None), Rows)
    val second = read(of)
    second("state").str shouldBe "saved"
    second("changes") shouldBe ujson.Arr(
      ujson.Obj(
        "id" -> PublishedTable.id(Photos),
        "part" -> "result",
        "level" -> "programme",
        "name" -> "Example photos",
        "direction" -> Fairs,
        "metric" -> "files",
        "before" -> 100,
        "now" -> 101
      )
    )
    second("others").num shouldBe 1
    of.text(Figures) should include("\t101\t")
    // Nothing is left beside the files.
    files(of).keySet shouldBe
      Set("project.json", "programmes.tsv", "directions.tsv", Figures, Reading)
  }

  it should "ask before it replaces what a person edited, and then be kept by its id" in {
    val of = fixture()
    read(of): Unit
    val edited = of.text(Figures).replace("\t200\t", "\t222\t")
    of.write(Figures, edited)
    ok(of.get())("edited").bool shouldBe true
    val asked = read(of)
    asked("state").str shouldBe "asks"
    strings(asked("asks")) shouldBe Vector("edited")
    asked("changes")(0)("before").num shouldBe 222
    of.text(Figures) shouldBe edited
    answer(of.post("keep", ujson.Obj("read" -> "another")), 404): Unit
    val view = ok(of.post("keep", ujson.Obj("read" -> asked("read"))))
    view("edited").bool shouldBe false
    view("figures")(2)("figure").num shouldBe 200
    // It is kept once.
    answer(of.post("keep", ujson.Obj("read" -> asked("read"))), 404): Unit
  }

  it should "ask of a table without its reading, and of one that does not read" in {
    val of = fixture()
    of.write(Figures, PublishedTable.write(Vector(Photos)))
    strings(read(of)("asks")) shouldBe Vector("edited")
    of.write(Figures, "nothing")
    val asked = read(of)
    strings(asked("asks")) shouldBe Vector("edited")
    asked("changes") shouldBe ujson.Null
    // The same figures take nothing away.
    of.write(Figures, PublishedTable.write(Published))
    read(of)("state").str shouldBe "saved"
  }

  it should "not be kept over a table that was changed since" in {
    val of = fixture()
    of.write(Figures, PublishedTable.write(Vector(Photos)))
    val asked = read(of)
    val later = PublishedTable.write(Vector(Walks))
    of.write(Figures, later)
    answer(of.post("keep", ujson.Obj("read" -> asked("read"))), 412): Unit
    of.text(Figures) shouldBe later
    of.has(Reading) shouldBe false
  }

  it should "ask when it has no more figures by programme" in {
    val of = fixture()
    read(of): Unit
    of.gives(OfYear)
    val asked = read(of)
    strings(asked("asks")) shouldBe Vector("fewer")
    asked("changes").arr should have size 3
    ok(of.post("keep", ujson.Obj("read" -> asked("read"))))("figures").arr should have size 1
  }

  it should "tell why nothing was had, and change nothing" in {
    val of = fixture()
    read(of): Unit
    val before = files(of)
    def told(problem: ReadProblem): ujson.Value =
      of.report.set((_, _, _) => Left(problem))
      val answer = read(of)
      answer("state").str shouldBe "failed"
      answer("problem")
    told(ReadProblem.Fetch(FetchProblem.NotNow)) shouldBe ujson.Obj(
      "of" -> "page",
      "reason" -> "not-now",
      "values" -> ujson.Arr(),
      "text" -> "the site did not answer now: try later"
    )
    val form = told(ReadProblem.Form(FormProblem.Unknown(Vector("One", "Two"))))
    form("reason").str shouldBe "unknown-form"
    strings(form("values")) shouldBe Vector("One", "Two")
    told(ReadProblem.Form(FormProblem.Several(Vector("One", "Two"))))("reason").str shouldBe
      "several-forms"
    told(ReadProblem.Form(FormProblem.TooLarge(Vector("One"))))("reason").str shouldBe
      "large-sheet"
    files(of) shouldBe before
  }

  it should "be the only one at a time, also beside a count" in {
    val of = fixture()
    val (asked, go) = (CountDownLatch(1), CountDownLatch(1))
    of.report.set { (_, _, _) =>
      asked.countDown()
      go.await(30, TimeUnit.SECONDS)
      Right(report(Published))
    }
    val first = FutureTask(() => of.post("read", Nothing))
    Thread.ofVirtual().start(first): Unit
    asked.await(30, TimeUnit.SECONDS) shouldBe true
    answer(of.post("read", Nothing), 409): Unit
    // What does not read the report is answered meanwhile.
    ok(of.get())("reading") shouldBe ujson.Null
    go.countDown()
    ok(first.get(30, TimeUnit.SECONDS))("state").str shouldBe "saved"
    of.gives(Published*)
    read(of)("state").str shouldBe "saved"
    // It is no save of the count's.
    of.workspace.saving(read(of)("state").str) shouldBe Some("saved")
  }

  it should "end with the server, and write nothing then" in {
    val of = fixture()
    val asked = CountDownLatch(1)
    val interrupted = AtomicBoolean(false)
    of.report.set { (_, _, _) =>
      asked.countDown()
      try Thread.sleep(60_000)
      catch
        case e: InterruptedException =>
          interrupted.set(true)
          throw e
      Right(report(Published))
    }
    val statuses = ConcurrentLinkedQueue[Int]()
    val first =
      Thread.ofVirtual().start(() => statuses.add(of.post("read", Nothing).status): Unit)
    asked.await(30, TimeUnit.SECONDS) shouldBe true
    of.published.end()
    first.join()
    interrupted.get() shouldBe true
    statuses.peek() shouldBe 409
    answer(of.post("read", Nothing), 409): Unit
    of.has(Figures) shouldBe false
  }

  it should "drop the pairs of a direction by its order whose rows changed, and tell them" in {
    val of = fixture()
    read(of): Unit
    ok(pairDirection(of, Fairs, ujson.Arr("contests"))): Unit
    ok(pair(of, "Example walks", ujson.Null, ujson.Arr("talks"))): Unit
    of.text(Names) should include("direction 1 (2025)\t\tdirection:contests")
    of.gives(OfYear, Photos, Walks, Rows, row("Example fair", 5, "B5"))
    read(of)("dropped") shouldBe
      ujson.Obj(
        "programmes" -> ujson.Arr(),
        "directions" -> ujson.Arr(Fairs),
        "otherYears" -> ujson.Arr()
      )
    of.text(Names) should not include "direction:contests"
    of.text(Names) should include("Example walks")
    strings(ok(of.get())("names")("unpaired")("directions")) shouldBe Vector(Fairs)
  }

  it should "ask before a column of a person's own is lost" in {
    val of = fixture()
    read(of): Unit
    def withNotes(heading: String) =
      val lines = PublishedTable.write(Published).linesIterator.toVector
      (s"${lines.head}\t$heading" +: lines.tail.map(_ + "\tmine")).mkString("\n") + "\n"
    of.write(Figures, withNotes("note"))
    val asked = read(of)
    strings(asked("asks")) shouldBe Vector("edited")
    asked("changes") shouldBe ujson.Arr()
    of.text(Figures) shouldBe withNotes("note")
    ok(of.post("keep", ujson.Obj("read" -> asked("read"))))("edited").bool shouldBe false
    of.text(Figures) shouldBe PublishedTable.write(Published)
  }

  it should "drop no pair of a direction with a total alone that is read again" in {
    val of = fixture()
    of.gives(OfYear, Rows)
    read(of): Unit
    ok(pairDirection(of, Fairs, ujson.Arr("contests"))): Unit
    strings(read(of)("dropped")("directions")) shouldBe empty
    of.gives(OfYear, Rows.copy(figure = 101))
    strings(read(of)("dropped")("directions")) shouldBe Vector(Fairs)
  }

  it should "tell at its keeping what pairs were dropped, also one made meanwhile" in {
    val of = fixture()
    read(of): Unit
    of.write(Figures, of.text(Figures).replace("\t200\t", "\t222\t"))
    of.gives(OfYear, Photos, Walks, Rows, row("Example fair", 5, "B5"))
    val asked = read(of)
    strings(asked("dropped")("directions")) shouldBe empty
    ok(pairDirection(of, Fairs, ujson.Arr("contests"))): Unit
    val kept = ok(of.post("keep", ujson.Obj("read" -> asked("read"))))
    kept("dropped") shouldBe ujson.Obj(
      "programmes" -> ujson.Arr(),
      "directions" -> ujson.Arr(Fairs),
      "otherYears" -> ujson.Arr()
    )
    kept("names")("paired")("directions") shouldBe ujson.Arr()
    kept("figures").arr should have size 5
  }

  it should "tell the other years of a pair that was typed for any" in {
    val of = fixture()
    read(of): Unit
    of.write("published-2024.tsv", PublishedTable.write(Published))
    of.write("published-2023.tsv", PublishedTable.write(Vector(OfYear)))
    of.write("published-2022.tsv", PublishedTable.write(Published))
    val header = "name\tdirection\tprogramme\n"
    val ofAny = "direction 1\t\tdirection:contests\n"
    of.write(Names, header + ofAny + "direction 1 (2022)\t\tdirection:-\n")
    def paired = ok(of.get())("names")("paired")("directions")(0)("otherYears")
    paired shouldBe ujson.Arr(2024)
    of.gives(OfYear, Photos, Walks, Rows, row("Example fair", 5, "B5"))
    val dropped = read(of)("dropped")
    strings(dropped("directions")) shouldBe Vector(Fairs)
    dropped("otherYears") shouldBe ujson.Arr(2024)
    ok(pairDirection(of, Fairs, ujson.Arr("contests"))): Unit
    paired shouldBe ujson.Arr()
  }

  it should "leave a reading's list alone that is not of the table" in {
    val of = fixture()
    val table = PublishedTable.write(Published)
    of.write(Figures, table)
    val view = ok(of.get())
    view("findings") shouldBe ujson.Arr()
    read(of): Unit
    ok(of.get())("findings").arr should have size 1
    of.write(Figures, PublishedTable.write(Published.map(of => of.copy(comment = Some("why")))))
    val edited = ok(of.get())
    edited("notRead") shouldBe ujson.Null
    edited("findings").arr should have size 1
    edited("reading")("readAt").str shouldBe Now.toString
    of.write(Figures, table)
    ok(of.get())("findings").arr should have size 1
  }

  "An edited table" should "keep the findings that its correction does not touch" in {
    val of = fixture()
    read(of): Unit
    val table = of.text(Figures)
    val found = ok(of.get())("findings")
    found.arr should have size 1
    def after(edited: String): ujson.Value =
      edited should not be table
      of.write(Figures, edited)
      val view = ok(of.get())
      view("edited").bool shouldBe true
      view("notRead") shouldBe ujson.Null
      view("findings")
    after(table.replace("\n", "\r\n")) shouldBe found
    val told = after(table.replace("two walks", "three walks"))
    told(0)("key") shouldBe found(0)("key")
    strings(told(0)("comments")) shouldBe Vector("three walks")
    after(PublishedTable.write(Published.updated(0, OfYear.copy(figure = 120)))) shouldBe found
    // It is of the row that is another now, and what the correction makes is not certain.
    after(table.replace("\t200\t", "\t201\t")) shouldBe ujson.Arr()
    // One that takes the difference away.
    after(table.replace("\t200\t", "\t0\t")) shouldBe ujson.Arr()
  }

  it should "tell at once what a corrected figure of the page makes" in {
    val of = fixture()
    val editors = OfYear.copy(metric = "editors", place = "People: editors")
    val fresh = editors.copy(metric = "new_editors", figure = 90)
    of.gives(OfYear, editors, fresh, Photos, Walks, Rows)
    read(of): Unit
    def kinds = ok(of.get())("findings").arr.map(_("kind").str).toVector
    kinds shouldBe Vector("rows-left-out")
    of.write(Figures, of.text(Figures).replace("\t90\t", "\t900\t"))
    kinds shouldBe Vector("people-parts", "rows-left-out")
    of.write(Figures, of.text(Figures).replace("\t900\t", "\t80\t"))
    kinds shouldBe Vector("rows-left-out")
  }

  it should "be silent when it is an older one, put back beside a later reading" in {
    val of = fixture()
    val total = Rows.copy(
      figure = 300,
      sum = Some(PublishedSum(Vector("Example photos", "Example walks"), Vector.empty, None, None))
    )
    // Its reading told that a row was not read, so that nothing was found.
    val older = PublishedTable.write(Vector(OfYear, Photos, total))
    of.gives(OfYear, Photos, Walks, total)
    read(of): Unit
    ok(of.get())("findings") shouldBe ujson.Arr()
    of.write(Figures, older)
    ok(of.get())("findings") shouldBe ujson.Arr()
  }

  "A reading that drops pairs" should "wait when pairs are to be dropped from names that do not read" in {
    val of = fixture()
    of.write(Names, "name\tdirection\tprogramme\nExample\t\t\n")
    val asked = read(of)
    strings(asked("asks")) shouldBe Vector("names")
    answer(of.post("keep", ujson.Obj("read" -> asked("read"))), 422)("why").str should
      include(Names)
    of.has(Figures) shouldBe false
    of.write(Names, "name\tdirection\tprogramme\nExample\t\t-\n")
    ok(of.post("keep", ujson.Obj("read" -> asked("read")))): Unit
  }

  "A save that fails" should "leave every file as it was, or tell the pairs that are gone" in {
    val of = fixture()
    val fair = row("Example fair", 5, "B5")
    read(of): Unit
    ok(pairDirection(of, Fairs, ujson.Arr("contests"))): Unit
    of.gives(OfYear, Photos, Walks, Rows, fair)
    val before = files(of)
    for file <- Vector(Names, Figures, Reading) do
      of.failing((name, times) => name == file && times == 0)
      withClue(file) {
        answer(of.post("read", Nothing), 422)("why").str should include(file)
        files(of) shouldBe before
      }
    // The pairs cannot be put back either.
    of.failing((name, times) => name == Figures || name == Names && times == 1)
    val why = answer(of.post("read", Nothing), 422)("why").str
    why should include(Figures)
    why should endWith(s"pair them again: $Fairs")
    files(of).removed(Names) shouldBe before.removed(Names)
    // What is left is as before a first pairing: the next reading is kept, and finds the rest.
    of.failing((_, _) => false)
    read(of)("changes").arr should have size 1
  }

  it should "be told as a refusal of its own when pairs are gone, whatever came first" in {
    val of = fixture()
    read(of): Unit
    ok(pairDirection(of, Fairs, ujson.Arr("contests"))): Unit
    of.gives(OfYear, Photos, Walks, Rows, row("Example fair", 5, "B5"))
    of.failing((name, times) =>
      if name == Figures then Some(NotSaved.OtherVersion)
      else Option.when(name == Names && times == 1)(NotSaved.NotWritten("IOException"))
    )
    answer(of.post("read", Nothing), 422)("why").str should endWith(s"pair them again: $Fairs")
  }

  it should "leave a first reading without a file" in {
    val of = fixture()
    val before = files(of)
    of.failing((name, times) => name == Reading && times == 0)
    answer(of.post("read", Nothing), 422): Unit
    files(of) shouldBe before
    // A table that stays is told as one of which nothing else is known.
    of.failing((name, times) => name == Reading || name == Figures && times == 1)
    answer(of.post("read", Nothing), 422): Unit
    val view = ok(of.get())
    view("edited").bool shouldBe true
    view("notRead") shouldBe ujson.Null
    of.failing((_, _) => false)
    read(of)("state").str shouldBe "saved"
    ok(of.get())("edited").bool shouldBe false
  }

  it should "still wait to be kept when its keeping fails" in {
    val of = fixture()
    of.write(Figures, PublishedTable.write(Vector(Photos)))
    val asked = read(of)
    val body = ujson.Obj("read" -> asked("read"))
    of.failing((name, _) => name == Figures)
    answer(of.post("keep", body), 422): Unit
    of.failing((_, _) => false)
    ok(of.post("keep", body))("figures").arr should have size 4
  }

  "The names" should "be paired, be none of ours, and be taken back" in {
    val of = fixture()
    read(of): Unit
    val paired = ok(pair(of, "Example walks", Fairs, ujson.Arr("photos", "talks")))
    paired("figures")(2)("ours") shouldBe ujson.Arr("photos", "talks")
    paired("names")("paired")("programmes") shouldBe ujson.Arr(
      ujson.Obj(
        "name" -> "Example walks",
        "direction" -> Fairs,
        "programmes" -> ujson.Arr("photos", "talks"),
        "otherYears" -> ujson.Arr()
      )
    )
    ok(pair(of, "example WALKS", Fairs, ujson.Arr()))("figures")(2)("ours") shouldBe ujson.Arr()
    ok(pair(of, "Example walks", Fairs, ujson.Null))("figures")(2)("ours") shouldBe ujson.Null

    ok(pairDirection(of, Fairs, ujson.Arr("contests")))("figures")(3)("ours") shouldBe
      ujson.Arr("contests")
    ok(pairDirection(of, Fairs, ujson.Arr()))("names")("paired")("directions") shouldBe
      ujson.Arr(
        ujson.Obj("name" -> Fairs, "directions" -> ujson.Arr(), "otherYears" -> ujson.Arr())
      )
    ok(pairDirection(of, Fairs, ujson.Null))("names")("unpaired")("directions") shouldBe
      ujson.Arr(Fairs)
  }

  it should "be refused for what the report or the project has not" in {
    val of = fixture()
    read(of): Unit
    answer(pair(of, "Example fair", Fairs, ujson.Arr("photos")), 404): Unit
    answer(pair(of, "Example walks", Fairs, ujson.Arr("contests")), 422): Unit
    answer(pairDirection(of, "Example walks", ujson.Arr("contests")), 404): Unit
    answer(pairDirection(of, Fairs, ujson.Arr("photos")), 422): Unit
    answer(pairDirection(of, Fairs, ujson.Arr("contests", "contests")), 400): Unit
    of.has(Names) shouldBe false
  }

  it should "not be paired by a page that shows the figures of another table" in {
    val of = fixture()
    read(of): Unit
    val old = ok(of.get())
    of.gives(OfYear, Photos, Walks, Rows, row("Example fair", 5, "B5"))
    read(of): Unit
    def direction(view: ujson.Value) =
      of.put("directions", asPaired(view, "name" -> Fairs, "directions" -> ujson.Arr("contests")))
    def walks(view: ujson.Value) = of.put(
      "names",
      asPaired(
        view,
        "name" -> "Example walks",
        "direction" -> Fairs,
        "programmes" -> ujson.Arr("talks")
      )
    )
    answer(direction(old), 412)("why").str should include(Figures)
    answer(walks(old), 412): Unit
    of.has(Names) shouldBe false
    ok(direction(ok(of.get()))): Unit
    ok(walks(ok(of.get()))): Unit
  }

  it should "not be written over a file that was changed, or that has more or does not read" in {
    val of = fixture()
    read(of): Unit
    def asked(version: String) = of.put(
      "names",
      ujson.Obj(
        "version" -> version,
        "figures" -> ok(of.get())("figuresVersion"),
        "name" -> "Example walks",
        "direction" -> ujson.Null,
        "programmes" -> ujson.Arr("talks")
      )
    )
    def kept(text: String, status: Int, version: () => String) =
      of.write(Names, text)
      answer(asked(version()), status): Unit
      of.text(Names) shouldBe text
    def current = ok(of.get())("names")("version").str
    kept("name\tdirection\tprogramme\nExample\t\t-\n", 412, () => "")
    kept("name\tdirection\tprogramme\tnote\nExample\t\t-\tmine\n", 422, () => current)
    kept("name\t\tdirection\tprogramme\nExample\tmine\t\t-\n", 422, () => current)
    kept("name\tdirection\tprogramme\nExample\t\t\n", 422, () => current)
    ok(of.get())("names")("canSave").bool shouldBe false
  }

  "The findings" should "be made once for a save and the view after it" in {
    val of = fixture()
    of.gives(LargeTable.figures(24)*)
    ok(of.post("read", Nothing)): Unit
    // Those of an edited table are made of three. The first time has the classes loaded too.
    of.write(Figures, PublishedTable.write(LargeTable.figures(24).drop(1)))
    ok(of.get()): Unit
    of.write(Figures, PublishedTable.write(LargeTable.figures(24).drop(2)))
    val first = LargeTable.allocated(of.get())
    val view = ok(of.get())
    val asked =
      explaining(view("explainedVersion"), Vector(view("findings")(0)), "the first is left out")
    val save = LargeTable.allocated(of.put("explained", asked))
    save should be < first
  }

  "A finding" should "be explained, and come back when a figure of it changed" in {
    val of = fixture()
    read(of): Unit
    val finding = ok(of.get())("findings")(0)
    val view = ok(explain(of, finding, "the walks\nare  told apart"))
    view("findings") shouldBe ujson.Arr()
    view("explained")(0)("reason").str shouldBe "the walks are  told apart"
    view("explained")(0)("finding") shouldBe finding
    Explained.read(of.path(Said)).map(_.map(_.year)) shouldBe Right(Vector(2025))

    of.gives(OfYear, Photos, Walks.copy(figure = 201), Rows)
    read(of): Unit
    val changed = ok(of.get())
    changed("explained") shouldBe ujson.Arr()
    changed("findings")(0)("counted").num shouldBe 301

    of.gives(Published*)
    read(of): Unit
    ok(of.get())("explained").arr should have size 1
    ok(explain(of, finding, " "))("findings").arr should have size 1
    // There is nothing to explain in what was not found.
    finding("counted") = 1
    answer(explain(of, finding, "why"), 404): Unit
  }

  it should "be explained with others at once, or none of them" in {
    val of = fixture()
    def people(figure: PublishedFigure) = figure.copy(metric = "editors")
    of.gives(OfYear, Photos, Walks, Rows, people(Photos), people(Walks), people(Rows))
    read(of): Unit
    val both = ok(of.get())("findings").arr.toVector
    both should have size 2
    val before = files(of)
    val other = ujson.copy(both(1))
    other("counted") = 1
    for reason <- Vector("why", "") do
      answer(explainAll(of, Vector(both(0), other), reason), 404): Unit
      files(of) shouldBe before
    answer(explainAll(of, Vector.empty, "why"), 400): Unit

    // The file is written once, not once for each.
    of.failing((name, times) => name == Said && times > 0)
    val view = ok(explainAll(of, both, "one cause"))
    view("findings") shouldBe ujson.Arr()
    view("explained").arr.map(_("reason").str) shouldBe Vector("one cause", "one cause")
    of.failing((_, _) => false)
    val explained = files(of)
    answer(explainAll(of, Vector(both(0), other), ""), 404): Unit
    files(of) shouldBe explained
    ok(explainAll(of, both, ""))("findings").arr should have size 2
  }

  it should "not be explained in a file that was changed or does not read" in {
    val of = fixture()
    read(of): Unit
    val finding = ok(of.get())("findings")(0)
    val body = explaining("", Vector(finding), "why")
    of.write(Said, Explained.write(Vector.empty))
    answer(of.put("explained", body), 412): Unit
    of.write(Said, "year\tfinding\tpublished\tcounted\treason\n25\tx\t1\t2\twhy\n")
    answer(explain(of, finding, "why"), 422)("why").str should include(Said)
  }

  "A broken file" should "be told by its line, while a count is checked without it" in {
    val of = fixture()
    read(of): Unit
    of.write(Figures, of.text(Figures).replace("\t200\t", "\tmany\t"))
    of.write(Said, "year\tfinding\tpublished\tcounted\treason\n25\tx\t1\t2\twhy\n")
    val view = ok(of.get())
    view("figures") shouldBe ujson.Arr()
    view("findings") shouldBe ujson.Arr()
    view("problems").arr.map(of =>
      (of("role").str, of("file").str, of("line").num.toInt, of("column").str)
    ) shouldBe Vector(("published", Figures, 4, "figure"), ("published", Said, 2, "year"))
    val check = of.handlers(
      Request(
        Method.Post,
        Vector("api", "check"),
        None,
        Some("application/json"),
        """{"year": 2025}""".getBytes(UTF_8).toVector
      )
    )
    ok(check)("problems").arr.map(_("role").str) should not contain "published"
  }

  "A file that is a link" should "not be opened, and nothing be written in its place" in {
    val of = fixture()
    val outside = Files.writeString(folder().resolve("other.tsv"), PublishedTable.write(Published))
    Files.createSymbolicLink(of.path(Figures), outside)
    val view = ok(of.get())
    view("figures") shouldBe ujson.Arr()
    view("problems")(0)("file").str shouldBe Figures
    answer(of.post("read", Nothing), 422): Unit
    Files.isSymbolicLink(of.path(Figures)) shouldBe true
  }

  it should "not be replaced either when it is the other file of a reading" in {
    val of = fixture()
    val outside = Files.writeString(folder().resolve("other.json"), "{}")
    Files.createSymbolicLink(of.path(Reading), outside)
    answer(of.post("read", Nothing), 422)("why").str should include(Reading)
    Files.isSymbolicLink(of.path(Reading)) shouldBe true
    of.has(Figures) shouldBe false
  }

  it should "be told before the site is asked, whichever of the two it is" in {
    for name <- Vector(Figures, Reading) do
      val of = fixture()
      val isAsked = AtomicBoolean(false)
      of.report.set { (_, _, _) =>
        isAsked.set(true)
        Right(report(Published))
      }
      val outside = Files.writeString(folder().resolve("other.txt"), "{}")
      Files.createSymbolicLink(of.path(name), outside)
      answer(of.post("read", Nothing), 422)("why").str should include(name)
      withClue(name)(isAsked.get() shouldBe false)
  }

  "The server's end" should "let nothing be changed any more" in {
    val of = fixture()
    Files.write(of.path("example.xlsx"), Array[Byte](1))
    read(of): Unit
    val view = ok(of.get())
    val before = files(of)
    of.published.end()
    val finding = view("findings")(0)
    val changes = Vector(
      of.put("explained", explaining(view("explainedVersion"), Vector(finding), "why")),
      pair(of, "Example walks", ujson.Null, ujson.Arr("talks")),
      pairDirection(of, Fairs, ujson.Arr("contests")),
      of.put("workbook", ujson.Obj("file" -> "example.xlsx"))
    )
    changes.map(_.status) shouldBe changes.map(_ => 409)
    files(of) shouldBe before
  }

  it should "let no reading that waits be kept" in {
    val of = fixture()
    read(of): Unit
    of.write(Figures, of.text(Figures).replace("\t200\t", "\t201\t"))
    val asked = read(of)
    asked("state").str shouldBe "asks"
    val before = files(of)
    of.published.end()
    answer(of.post("keep", ujson.Obj("read" -> asked("read"))), 409): Unit
    files(of) shouldBe before
  }

  it should "wait for the choice of a workbook, as for every change" in {
    val of = fixture()
    Files.write(of.path("example.xlsx"), Array[Byte](1))
    read(of): Unit
    val (writing, go) = (CountDownLatch(1), CountDownLatch(1))
    of.failing { (_, _) =>
      writing.countDown()
      !go.await(30, TimeUnit.SECONDS)
    }
    val paired = FutureTask(() => pairDirection(of, Fairs, ujson.Arr("contests")))
    Thread.ofVirtual().start(paired): Unit
    writing.await(30, TimeUnit.SECONDS) shouldBe true
    val chosen = FutureTask(() => of.put("workbook", ujson.Obj("file" -> "example.xlsx")))
    val choosing = Thread.ofVirtual().start(chosen)
    // It stands behind the change under way, at the lock for which the end waits too.
    eventually(choosing.getState should (be(Thread.State.WAITING) or be(Thread.State.TERMINATED)))
    of.text("project.json") should not include "example.xlsx"
    go.countDown()
    ok(paired.get(30, TimeUnit.SECONDS)): Unit
    ok(chosen.get(30, TimeUnit.SECONDS))("workbook").str shouldBe "example.xlsx"
  }

  "A workbook" should "be chosen among those of the folder, and kept beside the settings" in {
    val of = fixture()
    val bytes = TestWorkbook("""<row r="1"><c r="A1"><v>5</v></c></row>""").bytes
    Files.write(of.path("example.xlsx"), bytes)
    Files.write(of.path("~$example.xlsx"), bytes)
    Files.write(folder().resolve("outside.xlsx"), bytes)
    val elsewhere = Files.write(folder().resolve("outside.xlsx"), bytes)
    Files.createSymbolicLink(of.path("link.xlsx"), elsewhere)
    Files.createDirectory(of.path("folder.xlsx"))
    strings(ok(of.get())("workbooks")) shouldBe Vector("example.xlsx")
    def choose(file: ujson.Value) = of.put("workbook", ujson.Obj("file" -> file))
    for name <- Vector(
        "../outside.xlsx",
        "sub/example.xlsx",
        "link.xlsx",
        "folder.xlsx",
        "x.xlsx",
        "project.json",
        ""
      )
    do answer(choose(name), 404)
    ok(choose("example.xlsx"))("workbook").str shouldBe "example.xlsx"
    val json = ujson.read(of.text("project.json"))
    json("own").num shouldBe 1
    json("workbooks") shouldBe ujson.Obj("2025" -> "example.xlsx")
    val isGiven = AtomicBoolean(false)
    of.report.set { (_, _, book) =>
      isGiven.set(book.exists(_.map(_.name) == Vector("Example results")))
      Right(report(Published))
    }
    read(of)("state").str shouldBe "saved"
    isGiven.get() shouldBe true
    ok(of.get())("reading")("workbook").str shouldBe "example.xlsx"
    ok(choose(ujson.Null))("workbook") shouldBe ujson.Null
    ujson.read(of.text("project.json")).obj.contains("workbooks") shouldBe false
  }

  it should "not be one that somebody wrote as a path" in {
    val of = fixture()
    for name <- Vector("/example/x.xlsx", "sub/x.xlsx", "C:\\x.xlsx", "..", "") do
      val json = ujson.read(of.text("project.json"))
      json("workbooks") = ujson.Obj("2025" -> name)
      of.write("project.json", ujson.write(json))
      ok(of.get())("workbook") shouldBe ujson.Null
  }

  it should "be told when it is gone, too large or none" in {
    val of = fixture()
    def told(bytes: Array[Byte]): String =
      Files.write(of.path("example.xlsx"), bytes)
      ok(of.put("workbook", ujson.Obj("file" -> "example.xlsx"))): Unit
      val problem = read(of)("problem")
      problem("of").str shouldBe "workbook"
      problem("reason").str
    told("none".getBytes(UTF_8)) shouldBe "not-workbook"
    told(Array.ofDim[Byte](10_485_761)) shouldBe "too-big"
    Files.delete(of.path("example.xlsx"))
    read(of)("problem")("reason").str shouldBe "gone"
    ok(of.get())("workbook").str shouldBe "example.xlsx"
    of.has(Figures) shouldBe false
  }

  "No answer" should "hold a path of the computer" in {
    val of = fixture()
    val all = Vector(
      of.post("read", Nothing),
      of.get(),
      of.put("workbook", ujson.Obj("file" -> "../x.xlsx")),
      of.post("keep", ujson.Obj("read" -> "x"))
    ) ++ {
      of.write(Figures, "nothing")
      of.write(Names, "nothing")
      Vector(of.get(), pair(of, "Example", ujson.Null, ujson.Null))
    }
    for one <- all do String(one.body, UTF_8) should not include of.path("").getParent.toString
  }
