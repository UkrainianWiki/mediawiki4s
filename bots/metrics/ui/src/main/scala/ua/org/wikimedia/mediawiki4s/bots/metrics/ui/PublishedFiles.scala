package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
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

  /** A reading was not kept, for `why`, and the pairs of these names, which it had dropped before
    * that, could not be put back.
    */
  case PairsGone(why: PublishedRefusal, names: PublishedNames)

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
  * @param held
  *   the files of the project's folder, which are read and written through it
  */
final class PublishedFiles private[ui] (
    project: ProjectFolder,
    readReport: ReadPublished,
    cannotAsk: Option[String],
    now: () => Instant,
    held: HeldFiles
):
  def this(
      project: ProjectFolder,
      readReport: ReadPublished,
      cannotAsk: Option[String],
      now: () => Instant
  ) = this(project, readReport, cannotAsk, now, project)

  import PublishedFiles.*
  import PublishedRefusal.*

  /** Held while the files are read or written, so that what is told is of one state of them. */
  private val files = ReentrantLock()

  private val doing = AtomicReference[Doing](Doing.Nothing)

  /** What findings were made of the last time. */
  private val compared = AtomicReference(Option.empty[Compared])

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
      // The site is not asked for what could not be kept.
      _ <- locked(replaceable(year))
      _ <- Either.cond(
        doing.compareAndSet(Doing.Nothing, began),
        (),
        if isEnded then Ending else Busy
      )
      answer <-
        try fetched(year, page).flatMap(had => locked(taken(year, had, began)))
        finally doing.updateAndGet(of => if of == Doing.Ended then of else Doing.Nothing): Unit
    yield answer

  /** Keeps the reading of the id `read`, which waits, and gives the names whose pairs it dropped,
    * of those that the file has now.
    */
  def keep(year: Int, read: String): Either[PublishedRefusal, DroppedView] = changing {
    for
      pending <- waiting
        .get()
        .filter(of => of.id == read && of.year == year)
        .toRight(NoReading)
      dropped <- save(pending)
    yield
      waiting.set(None)
      dropped
  }

  /** Pairs the name of a programme, or takes its pair back. */
  def pair(year: Int, asked: PairRequest): Either[PublishedRefusal, Unit] =
    changingNames(year, asked.version, asked.figures) { (names, pairs, affiliate) =>
      for
        _ <- Either.cond(names.exists(_.has(asked.name)), (), NoName)
        ids = asked.programmes.map(_.distinct)
        _ <- Either.cond(ids.forall(_.forall(affiliate.programmes.map(_.id).contains)), (), NotOurs)
      yield pairs.paired(year, asked.name, ids)
    }

  /** Pairs the name of a direction, or takes its pair back. */
  def pairDirection(year: Int, asked: DirectionPairRequest): Either[PublishedRefusal, Unit] =
    changingNames(year, asked.version, asked.figures) { (names, pairs, affiliate) =>
      for
        _ <- Either.cond(names.exists(_.hasDirection(asked.name)), (), NoName)
        id = asked.direction.flatten
        _ <- Either.cond(id.forall(affiliate.directions.map(_.id).contains), (), NotOurs)
      yield pairs.paired(year, asked.name, asked.direction)
    }

  /** Explains findings, or takes that back: all of them, or none when one is not found. */
  def explain(year: Int, asked: ExplainRequest): Either[PublishedRefusal, Unit] = changing {
    val state = this.state(year)
    val said =
      asked.findings.map(of => Explained(year, of.key, of.published, of.counted, asked.reason))
    for
      all <- state.explained.writable(ExplainedFile, asked.version)
      _ <- Either.cond(said.forall(one => state.findings.exists(isSaid(one, _))), (), NoFinding)
      text = Explained.write(said.foldLeft(all)(Explained.having))
      _ <- replace(ExplainedFile, asked.version, text)
    yield ()
  }

  /** Has the sheets of the year's report read from the workbook `file` of the project's folder, or
    * without one from the addresses that the page links to.
    */
  def choose(year: Int, file: Option[String]): Either[PublishedRefusal, Unit] = changing {
    for
      _ <- Either.cond(file.forall(project.workbooks.contains), (), NoWorkbook)
      _ <- project.chooseWorkbook(year, file).left.map(NotWritten(_))
    yield ()
  }

  /** Ends a reading that is under way, and lets none begin. Nothing is written once it is back. */
  def end(): Unit =
    doing.getAndSet(Doing.Ended) match
      case Doing.Reading(thread) => thread.interrupt()
      case _                     => ()
    // A change that is being written is let finish.
    locked(())

  private def isEnded: Boolean = doing.get() == Doing.Ended

  /** Every change but that of a reading, which [[taken]] looks after, goes through this: once the
    * server ends none begins.
    */
  private def changing[A](change: => Either[PublishedRefusal, A]): Either[PublishedRefusal, A] =
    locked(if isEnded then Left(Ending) else change)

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
            table <- replaceable(year)
            version = versionOf(table)
            pending = Pending(newId(), year, now(), report, had.workbook, version)
            answer <- answered(pending)
          yield answer

  /** The table of `year`, when it and the file of its reading can be opened, or are not there. */
  private def replaceable(year: Int): Either[PublishedRefusal, HeldFile] =
    for
      table <- opened(figuresFile(year), held.held(figuresFile(year)))
      _ <- opened(readingFile(year), held.held(readingFile(year)))
    yield table

  private def answered(pending: Pending): Either[PublishedRefusal, ReadAnswer] =
    val state = this.state(pending.year)
    val now = pending.report.figures
    val before = Option.when(state.figures.isThere)(state.figures.content.toOption).flatten
    val changes = before.map(PublishedTable.changes(_, now))
    val isLost = state.figures.hasMore ||
      state.figures.isThere && state.isEdited && !changes.exists(_.isEmpty)
    val pairs = pairsAfter(pending, state)
    val asks = Vector(
      Option.when(isLost)(ReadAnswer.Edited),
      Option.when(before.exists(hasFewer(_, now)))(ReadAnswer.Fewer),
      Option.when(pairs.isLeft)(ReadAnswer.Names)
    ).flatten
    val answer = ReadAnswer(
      ReadAnswer.Saved,
      None,
      asks,
      changes.map(_.figures.flatMap(FigureChangeView.of)),
      changes.fold(0)(_.others),
      droppedBy(state, pairs.toOption.flatten),
      None
    )
    if asks.isEmpty then
      waiting.set(None)
      save(pending).map(dropped => answer.copy(dropped = dropped))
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

  /** The names whose pairs `after` lacks; without it nothing is dropped. */
  private def droppedBy(state: State, after: Option[Pairs]): DroppedView =
    after.fold(DroppedView.Empty) { after =>
      val names = gone(state, after)
      DroppedView.of(names, losing(namesElsewhere(state.year), state.pairs, after))
    }

  private def gone(state: State, after: Pairs): PublishedNames =
    state.pairs.of(state.year).without(after.of(state.year)).names

  /** The names in the published reports of the other years whose tables read. */
  private def namesElsewhere(year: Int): Vector[(Int, PublishedNames)] =
    for
      other <- project.publishedYears.filter(_ != year)
      figures <- figuresOf(other).content.toOption
    yield other -> PublishedNames.of(figures)

  /** Those years in which a pair of `before` holds for a name of the report that has none `after`.
    */
  private def losing(
      years: Vector[(Int, PublishedNames)],
      before: Pairs,
      after: Pairs
  ): Vector[Int] = years.collect {
    case (year, names) if isLosing(names, before.of(year).without(after.of(year)).names) => year
  }

  private def isLosing(names: PublishedNames, lost: PublishedNames): Boolean =
    lost.programmes.exists(names.has) || lost.directions.exists(names.hasDirection)

  /** Writes what was read in place of what is there, when that is still what it was read against,
    * and gives the names whose pairs were dropped. The names are written first, since a pair of
    * other rows would give what is not so, and are put back when what follows fails.
    */
  private def save(pending: Pending): Either[PublishedRefusal, DroppedView] =
    val state = this.state(pending.year)
    val table = figuresFile(pending.year)
    val reading = readingFile(pending.year)
    val text = PublishedTable.write(pending.report.figures)
    for
      _ <- Either.cond(state.figures.version == pending.version, (), OtherVersion(table))
      _ <- opened(reading, state.readingFile)
      pairs <- pairsAfter(pending, state)
      dropped = droppedBy(state, pairs)
      writes = pairs.map(left => Write(NamesFile, state.names.was, Pairs.write(left))).toVector ++
        Vector(
          Write(table, state.figures.was, text),
          Write(
            reading,
            state.readingFile,
            ReadingFile.write(pending.kept(text))
          )
        )
      _ <- writeAll(writes).left.map { failed =>
        val lost = pairs.filter(_ => failed.left.exists(_.file == NamesFile))
        lost.fold(failed.why)(after => PairsGone(failed.why, gone(state, after)))
      }
    yield dropped

  /** Makes all the `writes` in their order. When one fails, those before it are undone, the last
    * first, until one cannot be: that and those before it are `left`.
    */
  private def writeAll(writes: Vector[Write]): Either[Failed, Unit] =
    val began: Either[Failed, List[Write]] = Right(Nil)
    writes
      .foldLeft(began) { (before, one) =>
        before.flatMap(done =>
          replace(one.file, versionOf(one.was), one.text)
            .map(_ => one :: done)
            .left
            .map(why => Failed(why, done.dropWhile(isUndone)))
        )
      }
      .map(_ => ())

  /** Puts back what the file was; not over what somebody wrote since. */
  private def isUndone(write: Write): Boolean =
    val version = KeptFile.digest(write.text)
    write.was match
      case HeldFile.Read(bytes) => held.replaceHeld(write.file, version, bytes).isRight
      case _                    => held.removeHeld(write.file, version).isRight

  /** Writes what `change` makes of the pairs, given the names of the report and of the pairs. It is
    * asked for against the `version` of their file and that of the table of `figures`: another
    * table may have other rows under the name of a direction that is called by its order.
    */
  private def changingNames(year: Int, version: String, figures: String)(
      change: (Vector[PublishedNames], Pairs, Affiliate) => Either[PublishedRefusal, Pairs]
  ): Either[PublishedRefusal, Unit] = changing {
    val state = this.state(year)
    for
      pairs <- state.names.writable(NamesFile, version)
      _ <- Either.cond(figures == state.figures.version, (), OtherVersion(figuresFile(year)))
      names = Vector(PublishedNames.of(state.published), pairs.of(year).names)
      changed <- change(names, pairs, state.affiliate.getOrElse(NoAffiliate))
      _ <- replace(NamesFile, version, Pairs.write(changed))
    yield ()
  }

  private def replace(file: String, version: String, text: String): Either[PublishedRefusal, Unit] =
    held.replaceHeld(file, version, text.getBytes(UTF_8)).left.map {
      case NotSaved.NotWritten(why) => NotWritten(s"$file cannot be written: $why")
      case _                        => OtherVersion(file)
    }

  /** The findings of `asked`, those made the last time when they were of the same: a save and the
    * view after it have them made once.
    */
  private def findings(asked: Compared): Vector[Finding] =
    val own = compared.get().filter(_ == asked).getOrElse(asked)
    compared.set(Some(own))
    own.findings

  /** All that there is of a year, each file read once. */
  private def state(year: Int): State =
    val hasBoth = project.has(Role.Programmes) && project.has(Role.Directions)
    State(
      year,
      figuresOf(year),
      held.held(readingFile(year)),
      table(NamesFile, Pairs.Empty, Pairs.Header)(Pairs.read(_, _)),
      table(ExplainedFile, Vector.empty, Explained.Header)(Explained.read(_, _)),
      if hasBoth then project.affiliate else Right(NoAffiliate),
      if hasBoth then project.targets(year) else Right(Vector.empty),
      if hasBoth then project.reportData(year) else None,
      findings
    )

  private def figuresOf(year: Int): Table[Vector[PublishedFigure]] =
    table(figuresFile(year), Vector.empty, PublishedTable.Header)(PublishedTable.read(_, _))

  private def table[A](file: String, none: A, header: Vector[String])(
      read: (Path, Array[Byte]) => Checked[A]
  ): Table[A] =
    val path = project.inRoot(file)
    held.held(file) match
      case was @ HeldFile.Missing     => Table(was, Right(none), hasMore = false)
      case was @ HeldFile.Read(bytes) =>
        Table(was, read(path, bytes), InputFile.hasMore(bytes, header))
      case was @ HeldFile.NotOpened =>
        val why = "the file cannot be opened: it is a link or cannot be read"
        val problem = ReadError(path.toString, None, None, why)
        Table(was, Left(Vector(problem)), hasMore = false)

  private def viewOf(state: State, problem: ReadError => ProblemView): PublishedView =
    val year = state.year
    val pairs = state.pairs.of(year)
    val affiliate = state.affiliate.getOrElse(NoAffiliate)
    val pairing = pairs.pairing(state.published, affiliate)
    val (explained, open) = state.findings
      .map(finding => finding -> state.said.find(isSaid(_, finding)))
      .partition((_, said) => said.isDefined)
    val elsewhere = if state.names.isThere then namesElsewhere(year) else Vector.empty
    def shown(finding: Finding) = PublishedFindingView.of(finding)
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
      state.notRead.map(_.map(NotReadView.of)),
      state.published.map(PublishedFigureView.of(_, pairing)),
      state.figures.version,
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
        PairsView.of(state.pairs, year, losing(elsewhere, state.pairs, _)),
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

  private def figuresFile(year: Int): String = ProjectFolder.publishedName(year)
  private def readingFile(year: Int): String = ProjectFolder.readingName(year)

  /** Whether `name` is that of a table of these, which a person may edit. */
  private[ui] def isTable(name: String): Boolean =
    name == NamesFile || name == ExplainedFile || ProjectFolder.PublishedName.matches(name)

  /** The version of a file that is not [[HeldFile.NotOpened]]; empty for that one too. */
  private def versionOf(file: HeldFile): String = file.version.getOrElse("")

  private def opened(name: String, file: HeldFile): Either[PublishedRefusal, HeldFile] =
    Either.cond(file.version.isDefined, file, PublishedRefusal.Unread(name))

  /** A file that is to be given the `text` in place of what it `was`. */
  private final case class Write(file: String, was: HeldFile, text: String)

  /** Why not all was written, and what of it was `left` so. */
  private final case class Failed(why: PublishedRefusal, left: List[Write])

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
      version: String
  ):
    def kept(table: String): ReadingFile =
      ReadingFile(year, readAt, table, workbook, report.sources, Some(report.notRead))

  /** A file that a person may edit, as it was read once; `hasMore` tells of columns of their own.
    */
  private final case class Table[A](was: HeldFile, content: Checked[A], hasMore: Boolean):
    def isThere: Boolean = was != HeldFile.Missing
    def version: String = versionOf(was)

    /** The content, when a save asked for against `version` may replace it. */
    def writable(file: String, asked: String): Either[PublishedRefusal, A] =
      for
        _ <- Either.cond(asked == version, (), PublishedRefusal.OtherVersion(file))
        held <- content.left.map(_ => PublishedRefusal.Unread(file))
        _ <- Either.cond(!hasMore, (), PublishedRefusal.WouldLose(file))
      yield held

  /** All that the findings of a year are made of: the `reading` is the last one, also when the
    * table was edited since.
    */
  private final case class Compared(
      year: Int,
      published: Vector[PublishedFigure],
      reading: Option[ReadingFile],
      isEdited: Boolean,
      names: Option[Pairs],
      affiliate: Option[Affiliate],
      report: Option[ReportData],
      targets: Vector[Target]
  ):

    /** None by names or programmes that do not read: a finding must be certain. */
    lazy val findings: Vector[Finding] =
      val known = reading.flatMap(of => of.notRead.map(of.table -> _))
      known match
        case Some((table, notRead)) if isEdited =>
          val read = PublishedTable.read(Path.of(""), table.getBytes(UTF_8)).getOrElse(Vector.empty)
          Findings.ofEdited(
            of(published, Some(notRead)),
            of(read, Some(notRead)),
            of(published, None)
          )
        case _ => of(published, known.map((_, notRead) => notRead))

    private def of(
        figures: Vector[PublishedFigure],
        notRead: Option[Vector[NotRead]]
    ): Vector[Finding] =
      val found = for
        pairs <- names
        affiliate <- affiliate
        if figures.nonEmpty
      yield Findings.of(year, figures, notRead, pairs.of(year), affiliate, report, targets)
      found.getOrElse(Vector.empty)

  /** What the project has of a year. The `affiliate` is empty without its files. */
  private final case class State(
      year: Int,
      figures: Table[Vector[PublishedFigure]],
      readingFile: HeldFile,
      names: Table[Pairs],
      explained: Table[Vector[Explained]],
      affiliate: Checked[Affiliate],
      targets: Checked[Vector[Target]],
      report: Option[ReportData],
      made: Compared => Vector[Finding]
  ):
    def published: Vector[PublishedFigure] = figures.content.getOrElse(Vector.empty)
    def pairs: Pairs = names.content.getOrElse(Pairs.Empty)

    /** What is known of the last reading, also when the table was edited since. */
    val reading: Option[ReadingFile] =
      readingFile.text.flatMap(ReadingFile.read).filter(_.year == year)

    /** What was not read; `None` when it is not known, as for a table that is not of that reading.
      */
    def notRead: Option[Vector[NotRead]] = reading.filterNot(_ => isEdited).flatMap(_.notRead)

    /** What was explained of the year. */
    def said: Vector[Explained] =
      explained.content.getOrElse(Vector.empty).filter(_.year == year)

    /** Whether the table is not the one that the bot wrote, or that cannot be told. */
    val isEdited: Boolean =
      !reading.exists(of => KeptFile.digest(of.table) == figures.version)

    lazy val findings: Vector[Finding] = made(
      Compared(
        year,
        published,
        reading,
        isEdited,
        names.content.toOption,
        affiliate.toOption,
        report,
        targets.getOrElse(Vector.empty)
      )
    )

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
