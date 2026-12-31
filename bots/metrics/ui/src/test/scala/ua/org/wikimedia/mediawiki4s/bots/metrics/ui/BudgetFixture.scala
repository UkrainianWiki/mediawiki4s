package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Instant, LocalDate}
import java.util.concurrent.atomic.AtomicReference

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.Outcome
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget.{
  AskPublished,
  BudgetFiles,
  ColumnsView,
  ExpenseTableAsked
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run.Workspace
import ua.org.wikimedia.mediawiki4s.bots.ui.{Method, Request, Response}

/** A project in `dir` with a made-up budget to be read, and nothing asked of the network. */
private final class BudgetFixture(dir: Path, contact: Option[String]):
  import BudgetFixture.*

  /** What the sites give. */
  val source: AtomicReference[PublishedSource] = AtomicReference(Nowhere)

  val project: ProjectFolder = ProjectFolder(dir, dir.resolveSibling("cache"))
  private val held = FailingFiles(project)
  export held.failing

  private val ask = new AskPublished:
    def apply[A](use: PublishedSource => A): A = use(source.get())

  val budget: BudgetFiles = BudgetFiles(project, ask, contact, () => Now, held)
  val workspace: Workspace = Workspace((_, _, _) => Outcome.Done, () => Now)
  val handlers: Handlers = handlersOn(workspace)

  def handlersOn(workspace: Workspace): Handlers = Handlers(
    project,
    workspace,
    contact,
    false,
    () => Now,
    _ => None,
    PublishedFiles(
      project,
      (_, _, _) => throw IllegalStateException("no published report is read"),
      contact,
      () => Now
    ),
    budget
  )

  def path(name: String): Path = dir.resolve(name)
  def write(name: String, text: String): Unit = BudgetFixture.write(dir, name, text)
  def text(name: String): String = Files.readString(path(name), UTF_8)
  def has(name: String): Boolean = Files.exists(path(name))
  def book(name: String, sheets: Sheet*): Unit =
    Files.write(path(name), workbook(sheets*).bytes): Unit

  def request(method: Method, path: String, body: ujson.Value): Response =
    requestOn(handlers, method, path, body)

  def requestOn(
      handlers: Handlers,
      method: Method,
      path: String,
      body: ujson.Value
  ): Response = handlers(
    Request(
      method,
      path.split('/').toVector.filter(_.nonEmpty),
      None,
      Some("application/json"),
      ujson.write(body).getBytes(UTF_8).toVector
    )
  )

  def get(year: Int): Response =
    request(Method.Get, s"api/budget/${year.toString}", ujson.Null)
  def post(path: String, body: ujson.Value): Response =
    request(Method.Post, s"api/budget/$path", body)
  def put(path: String, body: ujson.Value): Response =
    request(Method.Put, s"api/budget/$path", body)

  write(
    "programmes.tsv",
    "programme\tname\tdirection\toverlap\nphotos\tExample photos\tcontests\t\n" +
      "talks\tExample talks\tcontests\t\n"
  )
  write(
    "directions.tsv",
    "direction\tname\tpeople\torganisers\tpartnerships\tpartnerships_to\n" +
      "contests\tExample contests\t0.9\t0.5\t0.9\t10\n"
  )
  write(
    "activities.tsv",
    "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcounts\tcohort\twithin\n" +
      "week\tExample week\tphotos\t2026-03-10\t2026-03-20\t\ttyped\t3\tfiles\t\t\n"
  )

private object BudgetFixture:
  val Now: Instant = Instant.parse("2026-02-03T04:05:06Z")
  val Grant: String = "https://meta.wikimedia.org/wiki/Example_grant"
  val Address: String = "https://docs.google.com/spreadsheets/d/Example_Sheet-1/edit?gid=11#gid=11"

  /** Sites that nothing may be asked of. */
  object Nowhere extends PublishedSource:
    def page(address: PageAddress): Either[FetchProblem, PublishedPage] =
      throw IllegalStateException("no page is asked for")
    def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] =
      throw IllegalStateException("no sheet is asked for")

  /** The budget of a project in a spec of other requests. */
  def unasked(project: ProjectFolder): BudgetFiles = BudgetFiles(
    project,
    new AskPublished:
      def apply[A](use: PublishedSource => A): A = use(Nowhere)
    ,
    None,
    () => Now
  )

  def write(dir: Path, name: String, text: String): Unit =
    Files.createDirectories(dir.resolve(name).getParent)
    Files.writeString(dir.resolve(name), text, UTF_8): Unit

  /** A budget with one line of `year` in the folder of a project. */
  def kept(dir: Path, year: Int): Unit = kept(dir, year, "Example prizes")

  /** That and another line, with a move between the two, a rate, a pair, and a table of expenses
    * with rows that are counted and one that is not.
    */
  def spent(dir: Path, year: Int): Unit =
    kept(dir, year, "Example prizes", "Example postage")
    val day = LocalDate.of(year, 1, 2)
    val prizes = LineKey.of("Example prizes", Set.empty)
    val postage = LineKey.of("Example postage", Set.empty)
    val move = Move(day, "main", Some(year), prizes, postage, BigDecimal(5), "Example reason")
    val pair = LinePair("main", Some(year), "Example parcels", postage)
    val rate = LocalRate("USD", "XXX", RatePeriod.Year(year), BigDecimal(4))
    write(dir, "budget/moves.tsv", Move.write(Vector(move)))
    write(dir, "budget/expense-lines.tsv", LinePair.write(Vector(pair)))
    write(dir, "budget/rates.tsv", Rates.write(Rates(Vector(rate))))
    val rows = Vector("Example prizes", "Example parcels", "Something else")
      .map(name => s"${day.toString}\t20\t$name\n")
    write(dir, "expenses.tsv", rows.mkString("Date\tSum\tItem\n", "", ""))
    val table =
      ExpenseTableAsked("expenses.tsv", None, Some("main"), Some("XXX"), Vector.empty, Columns)
    ProjectFolder(dir, dir.resolveSibling("cache")).chooseExpenses("", Vector(table)) match
      case Right(_)  => ()
      case Left(why) => throw IllegalStateException(why.toString)

  /** The columns of a table with `Date`, `Sum` and `Item`. */
  val Columns: ColumnsView = ColumnsView(
    head = None,
    separator = None,
    date = "Date",
    amount = "Sum",
    line = Some("Item"),
    currency = None,
    inFund = None,
    fund = None,
    year = None,
    payments = None,
    received = None,
    dates = None,
    trueDates = None,
    decimal = None,
    payee = None,
    purpose = None,
    taxNumber = None,
    document = None,
    ownAccount = None,
    otherAccount = None
  )

  private def kept(dir: Path, year: Int, names: String*): Unit =
    val plan = SourceId("plan")
    val day = LocalDate.of(year, 1, 1)
    val lines = names.toVector.map(name =>
      Line(
        fund = "main",
        year = Some(year),
        key = LineKey.of(name, Set.empty),
        under = None,
        number = None,
        name = name,
        requested = None,
        granted = Some(BigDecimal("123.45")),
        reported = None,
        of = LineOf.Nothing,
        activity = None,
        note = None,
        from = Origins(plan, None, Some(plan), None)
      )
    )
    val fund = Fund("main", "Example grant", "USD", day, day.plusYears(1), byYear = true)
    val from =
      Source(plan, SourceOf.File("plan.xlsx"), Some("Plan"), day, Some(Fills.Granted))
    write(dir, "budget/lines.tsv", Budget.write(lines))
    write(dir, "budget/funds.tsv", Budget.writeFunds(Vector(fund)))
    write(dir, "budget/sources.tsv", Budget.writeSources(Vector(from)))

  private val Number = "-?[0-9]+(?:\\.[0-9]+)?".r

  /** A sheet of these rows of cells. */
  def sheet(name: String, rows: Vector[String]*): Sheet =
    val cells = for
      (row, at) <- rows.toVector.zipWithIndex
      (text, column) <- row.zipWithIndex
      if text.nonEmpty
    yield CellRef(column, at) -> SheetCell(text, None, None)
    Sheet(name, cells.toMap)

  def row(cells: String*): Vector[String] = cells.toVector

  private def workbook(sheets: Sheet*): TestWorkbook =
    def cell(at: CellRef, text: String): String = text match
      case Number() => s"""<c r="${at.text}"><v>$text</v></c>"""
      case _        => s"""<c r="${at.text}" t="inlineStr"><is><t>$text</t></is></c>"""
    def rows(of: Sheet): String =
      of.cells.toVector
        .groupBy((at, _) => at.row)
        .toVector
        .sortBy((row, _) => row)
        .map { (row, cells) =>
          val inside =
            cells.sortBy((at, _) => at.column).map((at, of) => cell(at, of.value)).mkString
          s"""<row r="${(row + 1).toString}">$inside</row>"""
        }
        .mkString
    val numbered = sheets.toVector.zip(LazyList.from(1).map(_.toString))
    val links =
      numbered.map((_, id) => TestWorkbook.link(s"rId$id", "worksheet", s"worksheets/sheet$id.xml"))
    val names =
      numbered.map((of, id) => s"""<sheet name="${of.name}" sheetId="$id" r:id="rId$id"/>""")
    numbered.foldLeft(
      TestWorkbook("")
        .having(TestWorkbook.WorkbookPart, TestWorkbook.workbook(names.mkString))
        .having(TestWorkbook.WorkbookLinks, TestWorkbook.links(links*))
    ) { case (book, (of, id)) =>
      book.having(s"xl/worksheets/sheet$id.xml", TestWorkbook.sheet(rows(of)))
    }

  private val PlanHead = row("", "Item", "Unit", "Units", "Price (USD)", "Total (USD)", "Notes")

  /** What was granted. */
  val Plan: Sheet = sheet(
    "Budget 2026",
    row("Example grant"),
    PlanHead,
    row("", "Revenues"),
    row("", "Example donations", "", "", "", "1000"),
    row("", "Total revenues", "", "", "", "1000"),
    row("", "Expenses"),
    row("1", "Example contests", "", "", "", "600"),
    row("1.1", "Example prizes", "prize", "10", "40.05", "400.5"),
    row("1.2", "Example postage", "parcel", "1", "199.5", "199.5", "By weight"),
    row("2", "Example lessons", "", "", "", "400"),
    row("", "Total expenses", "", "", "", "1000")
  )

  /** What was spent of it, with one budgeted sum of its own. */
  val Report: Sheet = sheet(
    "Report 2026",
    row("Example grant"),
    row("No.", "Item", "Budgeted (USD)", "Spent (USD)"),
    row("1", "Example contests", "600", "500"),
    row("1.1", "Example prizes", "390.5", "350.25"),
    row("1.2", "Example postage", "209.5", "149.75"),
    row("2", "Example lessons", "400", "300"),
    row("", "Total", "1000", "800")
  )
