package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.time.Instant

import scala.concurrent.duration.*

import ua.org.wikimedia.mediawiki4s.id.RevisionId

/** A document that figures were read from, and the name of its form. */
enum SourceRead:

  /** The page that was read, where the address given may have led to another, in the revision that
    * was saved at `savedAt`.
    */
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

  /** For the whole reading; a document has a limit of its own. */
  private val Patience = 3.minutes

  private val Spreadsheet = "Spreadsheet"

  /** Reads the page and then each tab that it links to, or the tabs of `workbook` in their place,
    * when nothing but the page is asked for. A tab that cannot be had or is not of `year` leaves
    * the other figures, and is told. A tab without a year in its name is read only when the page
    * links to it: among the other tabs of a document it may be of any year. A tab that was not
    * asked for, since the reading had taken too long by then, is told too.
    */
  def of(
      source: PublishedSource,
      page: PageAddress,
      year: Int,
      workbook: Option[Vector[Sheet]]
  ): Either[ReadProblem, ReadReport] =
    of(source, page, year, workbook, () => System.nanoTime().nanos)

  /** `clock` tells the time since some moment. */
  private[published] def of(
      source: PublishedSource,
      page: PageAddress,
      year: Int,
      workbook: Option[Vector[Sheet]],
      clock: () => FiniteDuration
  ): Either[ReadProblem, ReadReport] =
    for
      began = clock()
      PublishedPage(title, text) <- source.page(page).left.map(ReadProblem.Fetch(_))
      // Where the address led to another page, neither title may name another year.
      _ <- if title == page.title then Right(()) else read(page.title, text.text, year)
      reading <- read(title, text.text, year)
    yield
      val had = workbook.fold(
        fetched(source, reading.sheets, year, () => clock() - began > Patience)
      )(tabs => ofYear("The workbook", None, tabs, year, isLinked = false))
      val (sure, nameless) = once(had.tabs).partition(tab => tab.isLinked || tab.isNamed(year))
      val unsure = Option.when(nameless.nonEmpty)(
        NotRead(
          names(nameless),
          s"its name has no year, so it is not read as that of ${year.toString}"
        )
      )
      val (tabs, unclear) = onePerPart(sure)
      val figures = reading.figures ++ tabs.flatMap(_.reading.figures)
      ReadReport(
        figures,
        SourceRead.Page(PageAddress(page.wiki, title), text.revision, text.at, reading.form) +:
          tabs.map(tab => SourceRead.Tab(tab.sheet.name, tab.address, tab.reading.form)),
        reading.notRead ++ had.notRead ++ unsure ++ unclear ++ tabs.flatMap(
          _.reading.notRead
        ) ++ missing(figures)
      )

  /** Tells it when no tab gave figures by programme, or only that of the results or the targets. */
  private def missing(figures: Vector[PublishedFigure]): Option[NotRead] =
    val had = figures.filter(_.level == Level.Programme).map(_.part).toSet
    val what = (had(Part.Result), had(Part.Target)) match
      case (true, true)   => None
      case (true, false)  => Some("the year's targets")
      case (false, true)  => Some("the year's results")
      case (false, false) => Some("figures")
    what.map(of => NotRead(Spreadsheet, s"$of by programme are missing"))

  private def read(title: String, text: String, year: Int): Either[ReadProblem, Reading] =
    PublishedForm.read(Document.Page(title, text), year).left.map(ReadProblem.Form(_))

  /** A tab that a form reads. `isLinked` when the page links to this very tab, and not to the
    * document that it stands in.
    */
  private final case class TabRead(
      sheet: Sheet,
      address: Option[SheetAddress],
      reading: Reading,
      isLinked: Boolean
  ):
    def has(part: Part): Boolean = reading.figures.exists(_.part == part)

    /** Whether nothing is read of a tab that has this part, or may have it. */
    def isSilent(part: Part): Boolean =
      reading.figures.isEmpty && reading.part.forall(_ == part)
    def isNamed(year: Int): Boolean = PublishedText.years(sheet.name).contains(year)

    /** One tab may come by several addresses, its formulas written in another way. */
    def tab: (Option[String], String) = (address.map(_.document), sheet.name)

  private final case class Had(tabs: Vector[TabRead], notRead: Vector[NotRead])

  private def fetched(
      source: PublishedSource,
      links: Vector[SheetAddress],
      year: Int,
      isLate: () => Boolean
  ): Had =
    val all = links.take(MostTabs).map { address =>
      val place = Spreadsheet + address.tab.fold("")(id => s", tab ${id.toString}")
      if isLate() then told(place, "the reading had taken too long, so it was not asked for")
      else
        source.sheet(address) match
          case Right(sheets) =>
            // More than the tab asked for does not tell which of them it is.
            val isLinked = address.tab.isDefined && sheets.size == 1
            ofYear(place, Some(address), sheets, year, isLinked)
          case Left(problem) => told(place, problem.text)
    }
    val more = Option.when(links.size > MostTabs)(
      NotRead(
        Spreadsheet,
        s"the page links to ${links.size.toString} tabs; " +
          s"only the first ${MostTabs.toString} were asked for"
      )
    )
    Had(all.flatMap(_.tabs), all.flatMap(_.notRead) ++ more)

  private def told(place: String, why: String): Had = Had(Vector.empty, Vector(NotRead(place, why)))

  /** The tabs that a form reads as of `year`. The others are told only when there is none, since a
    * workbook has those of other years too.
    */
  private def ofYear(
      place: String,
      address: Option[SheetAddress],
      sheets: Vector[Sheet],
      year: Int,
      isLinked: Boolean
  ): Had =
    val fitting = for
      sheet <- sheets
      reading <- PublishedForm.read(Document.Grid(sheet), year).toOption
    yield TabRead(sheet, address, reading, isLinked)
    val none = Option.when(fitting.isEmpty)(
      NotRead(place, s"it has no tab of ${year.toString} in a form that the bot knows")
    )
    Had(fitting, none.toVector)

  private def names(tabs: Vector[TabRead]): String = tabs.map(_.sheet.name).mkString(", ")

  /** Each tab once, as the page links to it where it does. */
  private def once(tabs: Vector[TabRead]): Vector[TabRead] =
    val (linked, found) = tabs.partition(_.isLinked)
    (linked ++ found).distinctBy(_.tab)

  /** Of several tabs that all have the results, or the targets, the one that the page links to is
    * read, and otherwise none. Where that one gave no figure, no other is read in its place.
    */
  private def onePerPart(tabs: Vector[TabRead]): (Vector[TabRead], Vector[NotRead]) =
    val (linked, found) = tabs.partition(_.isLinked)
    val left = for
      (part, what) <- Vector(Part.Result -> "results", Part.Target -> "targets")
      others = found.filter(_.has(part))
      out <- linked.filter(_.has(part)) match
        case Vector() if linked.exists(_.isSilent(part)) =>
          leftOut(
            others,
            s"the page links to another tab with the year's $what, which gave no figure"
          )
        case Vector() if others.sizeIs > 1 =>
          leftOut(others, s"several tabs have the year's $what")
        case Vector()  => None
        case Vector(_) => leftOut(others, s"the page links to another tab with the year's $what")
        case several   => leftOut(several ++ others, s"several tabs have the year's $what")
    yield out
    val out = left.flatMap(_.tabs)
    (tabs.filterNot(out.contains), left.map(_.told))

  private final case class LeftOut(tabs: Vector[TabRead], told: NotRead)

  private def leftOut(tabs: Vector[TabRead], why: String): Option[LeftOut] =
    Option.when(tabs.nonEmpty)(LeftOut(tabs, NotRead(names(tabs), why)))
