package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.RevisionId

/** A document that figures were read from, and the name of its form. */
enum SourceRead:

  /** The page, in the revision that was saved at `savedAt`. */
  case Page(address: PageAddress, revision: RevisionId, savedAt: Instant, form: String)

  /** A tab by its name; `address` is `None` for one of a workbook that a person gave. */
  case Tab(name: String, address: Option[SheetAddress], form: String)

/** Why a report gives nothing: its page was not had, or no form reads it. */
enum ReadProblem:
  case Fetch(problem: FetchProblem)
  case Form(problem: FormProblem)

/** What the published report of a year says: the figures of its page and those of its sheets side
  * by side, told apart by their `place`; where they were read; and what was not read.
  */
final case class ReadReport(
    figures: Vector[PublishedFigure],
    sources: Vector[SourceRead],
    notRead: Vector[NotRead]
)

object ReadReport:

  /** Anybody can add links to a page; a year's report has two, to its plan and its results. */
  private val MostTabs = 20

  private val Spreadsheet = "Spreadsheet"

  /** Reads the page and then each tab that it links to, or the tabs of `workbook` in their place,
    * when nothing but the page is asked for. A tab that cannot be had or is not of `year` leaves
    * the other figures, and is told.
    */
  def of(
      source: PublishedSource,
      page: PageAddress,
      year: Int,
      workbook: Option[Vector[Sheet]]
  ): Either[ReadProblem, ReadReport] =
    for
      text <- source.page(page).left.map(ReadProblem.Fetch(_))
      reading <- PublishedForm
        .read(Document.Page(page.title, text.text), year)
        .left
        .map(ReadProblem.Form(_))
    yield
      val had = workbook.fold(fetched(source, reading.sheets, year))(tabs =>
        ofYear("The workbook", None, tabs, year)
      )
      val (tabs, unclear) = onePerPart(had.tabs.distinctBy(_.sheet))
      val figures = reading.figures ++ tabs.flatMap(_.reading.figures)
      val missing = Option.unless(figures.exists(_.level == Level.Programme))(
        NotRead(Spreadsheet, "figures by programme are missing")
      )
      ReadReport(
        figures,
        SourceRead.Page(page, text.revision, text.at, reading.form) +:
          tabs.map(tab => SourceRead.Tab(tab.sheet.name, tab.address, tab.reading.form)),
        reading.notRead ++ had.notRead ++ unclear ++ tabs.flatMap(_.reading.notRead) ++ missing
      )

  private final case class TabRead(
      sheet: Sheet,
      address: Option[SheetAddress],
      reading: Reading
  ):
    def part: Option[Part] = reading.figures.headOption.map(_.part)

  private final case class Had(tabs: Vector[TabRead], notRead: Vector[NotRead])

  private def fetched(source: PublishedSource, links: Vector[SheetAddress], year: Int): Had =
    val all = links.take(MostTabs).map { address =>
      val place = Spreadsheet + address.tab.fold("")(id => s", tab ${id.toString}")
      source.sheet(address) match
        case Right(sheets) => ofYear(place, Some(address), sheets, year)
        case Left(problem) => Had(Vector.empty, Vector(NotRead(place, problem.text)))
    }
    val more = Option.when(links.size > MostTabs)(
      NotRead(
        Spreadsheet,
        s"the page links to ${links.size.toString} tabs; " +
          s"only the first ${MostTabs.toString} were asked for"
      )
    )
    Had(all.flatMap(_.tabs), all.flatMap(_.notRead) ++ more)

  /** The tabs that a form reads as of `year`. The others are told only when there is none, since a
    * workbook has those of other years too.
    */
  private def ofYear(
      place: String,
      address: Option[SheetAddress],
      sheets: Vector[Sheet],
      year: Int
  ): Had =
    val tabs = for
      sheet <- sheets
      reading <- PublishedForm.read(Document.Grid(sheet), year).toOption
    yield TabRead(sheet, address, reading)
    val none = Option.when(tabs.isEmpty)(
      NotRead(place, s"it has no tab of ${year.toString} in a form that the bot knows")
    )
    Had(tabs, none.toVector)

  /** Of several tabs that all have the results, or the targets, none is chosen. */
  private def onePerPart(tabs: Vector[TabRead]): (Vector[TabRead], Vector[NotRead]) =
    val unclear = for
      (part, what) <- Vector(Part.Result -> "results", Part.Target -> "targets")
      same = tabs.filter(_.part.contains(part))
      if same.size > 1
    yield part -> NotRead(
      same.map(_.sheet.name).mkString(", "),
      s"several tabs have the year's $what"
    )
    val parts = unclear.map((part, _) => part)
    (tabs.filterNot(_.part.exists(parts.contains)), unclear.map((_, told) => told))
