package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.file.Path
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Affiliate, Checked, InputFile, ReportData, Target}
import ua.org.wikimedia.mediawiki4s.cache.KeptFile
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** Reads the published report of a year from its page, with a person's workbook in place of the
  * sheets when there is one. An interrupt of its thread ends it.
  */
type ReadPublished =
  (PageAddress, Int, Option[Vector[Sheet]]) => Either[ReadProblem, ReadReport]

/** Why something of the published report was not done. No case holds a path. */
enum PublishedRefusal:

  /** A reading is under way. */
  case Busy

  /** The server ends. */
  case Ending

  /** The report cannot be read, for a constant of [[PublishedView$ PublishedView]]. */
  case CannotRead(why: String)

  /** No reading of that id waits to be kept. */
  case NoReading

  /** The `file` was changed since it was read. */
  case OtherVersion(file: String)

  /** The `file` does not read, or is not opened. */
  case Unread(file: String)

  /** The `file` has columns of a person's own. */
  case WouldLose(file: String)

  /** Neither the report nor the pairs have the name. */
  case NoName

  /** The project has no programme, or direction, of an id asked for. */
  case NotOurs

  /** There is no such finding with these figures. */
  case NoFinding

  /** The project's folder has no such workbook. */
  case NoWorkbook

  /** A file could not be written, for `why`. */
  case NotWritten(why: String)

/** The published reports of a project: they are read, kept beside the project's own files, held
  * against the counts and explained. The figures of a year are in `published-{year}.tsv` and what
  * else is known of their reading in `published-{year}.json`, while `published-names.tsv` and
  * `published-explained.tsv` have what a person said, of all years. A count reads none of them, so
  * all of this may be done beside one.
  *
  * @param cannotAsk
  *   why no wiki can be asked, when none can
  * @param now
  *   the time, which a reading is kept with
  */
final class PublishedFiles(
    project: ProjectFolder,
    readReport: ReadPublished,
    cannotAsk: Option[String],
    now: () => Instant
):
  import PublishedFiles.*
  import PublishedRefusal.*

  /** Held while the files are read or written, so that what is told is of one state of them. */
  private val files = ReentrantLock()

  private val doing = AtomicReference[Doing](Doing.Nothing)

  /** The reading that a person is asked about, the last one alone. */
  private val waiting = AtomicReference(Option.empty[Pending])

  /** What there is of `year`, `problem` telling a file's problem to the page. It writes nothing. */
  def view(year: Int, problem: ReadError => ProblemView): PublishedView =
    locked(viewOf(state(year), problem))

  /** Reads the report of `year` and keeps it, unless a person is to be asked first. */
  def read(year: Int): Either[PublishedRefusal, ReadAnswer] =
    val began = Doing.Reading(Thread.currentThread)
    for
      page <- page(year).left.map(CannotRead(_))
      _ <- Either.cond(
        doing.compareAndSet(Doing.Nothing, began),
        (),
        if isEnded then Ending else Busy
      )
      answer <-
        try fetched(year, page).flatMap(had => locked(taken(year, had, began)))
        finally doing.updateAndGet(of => if of == Doing.Ended then of else Doing.Nothing): Unit
    yield answer

  /** Keeps the reading of the id `read`, which waits. */
  def keep(year: Int, read: String): Either[PublishedRefusal, Unit] = locked {
    for
      pending <- waiting
        .get()
        .filter(of => of.id == read && of.year == year)
        .toRight(NoReading)
      _ <- Either.cond(!isEnded, (), Ending)
      _ <- save(pending)
    yield waiting.set(None)
  }

  /** Pairs the name of a programme, or takes its pair back. */
  def pair(year: Int, asked: PairRequest): Either[PublishedRefusal, Unit] =
    changingNames(year, asked.version) { (names, pairs, affiliate) =>
      for
        _ <- Either.cond(names.exists(_.has(asked.name)), (), NoName)
        ids = asked.programmes.map(_.distinct)
        _ <- Either.cond(ids.forall(_.forall(affiliate.programmes.map(_.id).contains)), (), NotOurs)
      yield pairs.paired(year, asked.name, ids)
    }

  /** Pairs the name of a direction, or takes its pair back. */
  def pairDirection(year: Int, asked: DirectionPairRequest): Either[PublishedRefusal, Unit] =
    changingNames(year, asked.version) { (names, pairs, affiliate) =>
      for
        _ <- Either.cond(names.exists(_.hasDirection(asked.name)), (), NoName)
        id = asked.direction.flatten
        _ <- Either.cond(id.forall(affiliate.directions.map(_.id).contains), (), NotOurs)
      yield pairs.paired(year, asked.name, asked.direction)
    }

  /** Explains a finding, or takes that back. */
  def explain(year: Int, asked: ExplainRequest): Either[PublishedRefusal, Unit] = locked {
    val state = this.state(year)
    val said = Explained(year, asked.key, asked.published, asked.counted, asked.reason)
    for
      all <- state.explained.writable(ExplainedFile, asked.version)
      _ <- Either.cond(
        asked.reason.isBlank || state.findings.exists(isSaid(said, _)),
        (),
        NoFinding
      )
      _ <- replace(ExplainedFile, asked.version, Explained.write(Explained.having(all, said)))
    yield ()
  }

  /** Has the sheets of the year's report read from the workbook `file` of the project's folder, or
    * without one from the addresses that the page links to.
    */
  def choose(year: Int, file: Option[String]): Either[PublishedRefusal, Unit] =
    for
      _ <- Either.cond(file.forall(project.workbooks.contains), (), NoWorkbook)
      _ <- project.chooseWorkbook(year, file).left.map(NotWritten(_))
    yield ()

  /** Ends a reading that is under way, and lets none begin. Nothing is written once it is back. */
  def end(): Unit =
    doing.getAndSet(Doing.Ended) match
      case Doing.Reading(thread) => thread.interrupt()
      case _                     => ()
    // One that is being saved is let finish.
    locked(())

  private def isEnded: Boolean = doing.get() == Doing.Ended

  private def locked[A](act: => A): A =
    files.lock()
    try act
    finally files.unlock()

  /** The page of the year's report, or why it cannot be read. */
  private def page(year: Int): Either[String, PageAddress] =
    for
      address <- addressOf(year).toRight(PublishedView.NoAddress)
      page <- PageAddress.of(address).toRight(PublishedView.NotWikimedia)
      _ <- cannotAsk.map(_ => PublishedView.NoContact).toLeft(())
    yield page

  private def addressOf(year: Int): Option[String] = project.settings.links.reports.get(year)

  /** What a reading had, from which `workbook`, or why it had nothing. */
  private def fetched(year: Int, page: PageAddress): Either[PublishedRefusal, Had] =
    val workbook = project.workbook(year)
    try
      val report = for
        sheets <- workbook.fold(Right(None))(sheetsOf(_).map(Some(_)))
        report <- readReport(page, year, sheets).left.map(ReadProblemView.of)
      yield report
      Right(Had(workbook, report))
    // Whatever the interrupt of [[end]] became is no failure to tell.
    catch case _: Throwable if isEnded => Left(Ending)

  private def sheetsOf(workbook: String): Either[ReadProblemView, Vector[Sheet]] =
    for
      bytes <- project
        .workbookBytes(workbook, MostBytes + 1)
        .toRight(ReadProblemView.ofReason(ReadProblemView.Workbook, Reason.Gone))
      _ <- Either.cond(bytes.length <= MostBytes, (), ReadProblemView.of(WorkbookError.TooBig))
      sheets <- Workbook.read(bytes).left.map(ReadProblemView.of)
    yield sheets

  /** Keeps what was had, or has it wait for a person. */
  private def taken(
      year: Int,
      had: Had,
      began: Doing
  ): Either[PublishedRefusal, ReadAnswer] =
    if !doing.compareAndSet(began, Doing.Saving) then Left(Ending)
    else
      had.report match
        case Left(problem) => Right(ReadAnswer.failed(problem))
        case Right(report) =>
          for
            held <- project.held(figuresFile(year)) match
              case HeldFile.NotOpened => Left(Unread(figuresFile(year)))
              case other              => Right(other)
            pending = Pending(newId(), year, now(), report, had.workbook, held.version)
            answer <- answered(pending)
          yield answer

  private def answered(pending: Pending): Either[PublishedRefusal, ReadAnswer] =
    val state = this.state(pending.year)
    val now = pending.report.figures
    val before = Option.when(state.figures.isThere)(state.figures.content.toOption).flatten
    val changes = before.map(PublishedTable.changes(_, now))
    val isLost = state.figures.isThere && state.isEdited && !changes.exists(_.isEmpty)
    val pairs = pairsAfter(pending, state)
    val asks = Vector(
      Option.when(isLost)(ReadAnswer.Edited),
      Option.when(before.exists(hasFewer(_, now)))(ReadAnswer.Fewer),
      Option.when(pairs.isLeft)(ReadAnswer.Names)
    ).flatten
    val kept = pairs.toOption.flatten
    val dropped = kept.fold(PublishedNameLists.Empty)(pairs =>
      PublishedNameLists.of(
        state.pairs.of(pending.year).without(pairs.of(pending.year)).names
      )
    )
    val answer = ReadAnswer(
      ReadAnswer.Saved,
      None,
      asks,
      changes.map(_.figures.flatMap(FigureChangeView.of)),
      changes.fold(0)(_.others),
      dropped,
      None
    )
    if asks.isEmpty then
      waiting.set(None)
      save(pending).map(_ => answer)
    else
      waiting.set(Some(pending))
      Right(answer.copy(state = ReadAnswer.Asks, read = Some(pending.id)))

  /** The pairs that are to be written with the reading, `None` when the file stays as it is; or why
    * they cannot be.
    */
  private def pairsAfter(
      pending: Pending,
      state: State
  ): Either[PublishedRefusal, Option[Pairs]] =
    val before = state.figures.content.getOrElse(Vector.empty)
    val now = pending.report.figures
    if !state.names.isThere || !Pairs.mayDrop(before, now) then Right(None)
    else
      for
        pairs <- state.names.content.left.map(_ => Unread(NamesFile))
        left = pairs.reread(pending.year, before, now)
        _ <- Either.cond(left == pairs || !state.names.hasMore, (), WouldLose(NamesFile))
      yield Option.when(left != pairs)(left)

  /** Writes what was read in place of what is there, when that is still what it was read against.
    * What is written first is what a failure may leave alone: names without a pair, then a table of
    * which nothing else is known, by which too little is found and never too much.
    */
  private def save(pending: Pending): Either[PublishedRefusal, Unit] =
    val state = this.state(pending.year)
    val table = figuresFile(pending.year)
    val reading = readingFile(pending.year)
    val text = PublishedTable.write(pending.report.figures)
    val version = pending.version.getOrElse("")
    for
      _ <- Either.cond(state.figures.version == version, (), OtherVersion(table))
      pairs <- pairsAfter(pending, state)
      _ <- pairs.fold(Right(()))(left => replace(NamesFile, state.names.version, Pairs.write(left)))
      _ <- project.remove(reading).left.map(NotWritten(_))
      _ <- replace(table, version, text)
      _ <- replace(reading, "", ReadingFile.write(pending.kept(KeptFile.digest(text))))
    yield ()

  /** Writes what `change` makes of the pairs, given the names of the report and of the pairs. */
  private def changingNames(year: Int, version: String)(
      change: (Vector[PublishedNames], Pairs, Affiliate) => Either[PublishedRefusal, Pairs]
  ): Either[PublishedRefusal, Unit] = locked {
    val state = this.state(year)
    for
      pairs <- state.names.writable(NamesFile, version)
      names = Vector(PublishedNames.of(state.published), pairs.of(year).names)
      changed <- change(names, pairs, state.affiliate.getOrElse(NoAffiliate))
      _ <- replace(NamesFile, version, Pairs.write(changed))
    yield ()
  }

  private def replace(file: String, version: String, text: String): Either[PublishedRefusal, Unit] =
    project.replaceHeld(file, version, text).left.map {
      case NotSaved.NotWritten(why) => NotWritten(s"$file cannot be written: $why")
      case _                        => OtherVersion(file)
    }

  /** All that there is of a year, each file read once. */
  private def state(year: Int): State =
    val hasBoth = project.has(Role.Programmes) && project.has(Role.Directions)
    State(
      year,
      table(figuresFile(year), Vector.empty, PublishedTable.Header)(PublishedTable.read(_, _)),
      project.held(readingFile(year)).text.flatMap(ReadingFile.read).filter(_.year == year),
      table(NamesFile, Pairs.Empty, Pairs.Header)(Pairs.read(_, _)),
      table(ExplainedFile, Vector.empty, Explained.Header)(Explained.read(_, _)),
      if hasBoth then project.affiliate else Right(NoAffiliate),
      if hasBoth then project.targets(year) else Right(Vector.empty),
      if hasBoth then project.reportData(year) else None
    )

  private def table[A](file: String, none: A, header: Vector[String])(
      read: (Path, Array[Byte]) => Checked[A]
  ): Table[A] =
    val path = project.inRoot(file)
    project.held(file) match
      case HeldFile.Missing     => Table(isThere = false, "", Right(none), hasMore = false)
      case HeldFile.Read(bytes) =>
        Table(
          isThere = true,
          KeptFile.digest(bytes),
          read(path, bytes),
          InputFile.hasMore(bytes, header)
        )
      case HeldFile.NotOpened =>
        val why = "the file cannot be opened: it is a link or cannot be read"
        val problem = ReadError(path.toString, None, None, why)
        Table(isThere = true, "", Left(Vector(problem)), hasMore = false)

  private def viewOf(state: State, problem: ReadError => ProblemView): PublishedView =
    val year = state.year
    val pairs = state.pairs.of(year)
    val affiliate = state.affiliate.getOrElse(NoAffiliate)
    val pairing = pairs.pairing(state.published, affiliate)
    val (explained, open) = state.findings
      .map(finding => finding -> state.said.find(isSaid(_, finding)))
      .partition((_, said) => said.isDefined)
    def shown(finding: Finding) = PublishedFindingView.of(finding, state.published)
    val isOurs = affiliate != NoAffiliate
    PublishedView(
      year,
      addressOf(year),
      page(year).left.toOption,
      project.workbook(year),
      project.workbooks,
      state.reading.map(of =>
        PublishedReadingView(of.readAt, of.workbook, of.sources.map(PublishedSourceView.of))
      ),
      state.figures.isThere && state.isEdited,
      state.reading.flatMap(_.notRead).map(_.map(NotReadView.of)),
      state.published.map(PublishedFigureView.of(_, pairing)),
      state.report.exists(_.whole.isDefined),
      open.map((finding, _) => shown(finding)),
      explained.flatMap((finding, said) =>
        said.map(of => ExplainedView(shown(finding), of.reason))
      ),
      state.explained.version,
      PublishedNamesView(
        state.names.version,
        state.names.content.isRight && !state.names.hasMore,
        // Without the project's programmes nothing is there to pair a name with.
        if isOurs then PublishedNameLists.of(pairing.unpaired) else PublishedNameLists.Empty,
        PairsView.of(pairs),
        if isOurs then PublishedNameLists.of(pairs.gone(affiliate)) else PublishedNameLists.Empty,
        OursView.of(affiliate)
      ),
      state.problems.map(problem)
    )

object PublishedFiles:

  private[ui] val NamesFile = "published-names.tsv"
  private[ui] val ExplainedFile = "published-explained.tsv"

  /** As much as is taken of a workbook that a site gives. */
  private val MostBytes = 10_485_760

  private val NoAffiliate = Affiliate(Vector.empty, Vector.empty, Vector.empty)

  private def figuresFile(year: Int): String = s"published-${year.toString}.tsv"
  private def readingFile(year: Int): String = s"published-${year.toString}.json"

  /** Whether `name` is that of a table of these, which a person may edit. */
  private[ui] def isTable(name: String): Boolean =
    name == NamesFile || name == ExplainedFile || FiguresName.matches(name)

  private val FiguresName = "published-[1-9][0-9]{3}\\.tsv".r

  private def newId(): String = UUID.randomUUID.toString

  /** What the one reading at a time is doing. */
  private enum Doing:
    case Nothing
    case Reading(thread: Thread)
    case Saving
    case Ended

  /** What a reading had, and the `workbook` that it was given. */
  private final case class Had(
      workbook: Option[String],
      report: Either[ReadProblemView, ReadReport]
  )

  /** A reading that is not kept yet, against the table of the `version`. */
  private final case class Pending(
      id: String,
      year: Int,
      readAt: Instant,
      report: ReadReport,
      workbook: Option[String],
      version: Option[String]
  ):
    def kept(figures: String): ReadingFile =
      ReadingFile(year, readAt, figures, workbook, report.sources, Some(report.notRead))

  /** A file that a person may edit, as it was read once; `hasMore` tells of columns of their own.
    */
  private final case class Table[A](
      isThere: Boolean,
      version: String,
      content: Checked[A],
      hasMore: Boolean
  ):
    /** The content, when a save asked for against `version` may replace it. */
    def writable(file: String, asked: String): Either[PublishedRefusal, A] =
      for
        _ <- Either.cond(asked == version, (), PublishedRefusal.OtherVersion(file))
        held <- content.left.map(_ => PublishedRefusal.Unread(file))
        _ <- Either.cond(!hasMore, (), PublishedRefusal.WouldLose(file))
      yield held

  /** What the project has of a year. The `affiliate` is empty without its files. */
  private final case class State(
      year: Int,
      figures: Table[Vector[PublishedFigure]],
      reading: Option[ReadingFile],
      names: Table[Pairs],
      explained: Table[Vector[Explained]],
      affiliate: Checked[Affiliate],
      targets: Checked[Vector[Target]],
      report: Option[ReportData]
  ):
    def published: Vector[PublishedFigure] = figures.content.getOrElse(Vector.empty)
    def pairs: Pairs = names.content.getOrElse(Pairs.Empty)

    /** What was explained of the year. */
    def said: Vector[Explained] =
      explained.content.getOrElse(Vector.empty).filter(_.year == year)

    /** Whether the table is not the one that the bot wrote, or that cannot be told. */
    def isEdited: Boolean = !reading.exists(_.figures == figures.version)

    /** None by names or programmes that do not read: a finding must be certain. */
    lazy val findings: Vector[Finding] =
      val found = for
        pairs <- names.content.toOption
        affiliate <- affiliate.toOption
        if published.nonEmpty
      yield Findings.of(
        year,
        published,
        reading.flatMap(_.notRead),
        pairs.of(year),
        affiliate,
        report,
        targets.getOrElse(Vector.empty)
      )
      found.getOrElse(Vector.empty)

    def problems: Vector[ReadError] =
      Vector(figures.content, names.content, explained.content, affiliate, targets)
        .flatMap(_.left.getOrElse(Vector.empty))

  private def isSaid(said: Explained, finding: Finding): Boolean =
    said.finding == finding.key && said.published == finding.published &&
      said.counted == finding.other

  /** Whether a part had figures by programme and has none `now`. */
  private def hasFewer(before: Vector[PublishedFigure], now: Vector[PublishedFigure]): Boolean =
    def parts(of: Vector[PublishedFigure]) =
      of.filter(_.level == Level.Programme).map(_.part).toSet
    !parts(before).subsetOf(parts(now))
