package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.io.IOException
import java.nio.file.{Files, Path}
import java.time.{Instant, LocalDate}
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

import scala.annotation.tailrec
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{Cards, Rendered}
import ua.org.wikimedia.mediawiki4s.bots.popular.review.*
import ua.org.wikimedia.mediawiki4s.id.PageId

/** The run of one server: a value of its own, never global state. One count at a time; a count goes
  * on whether or not a page watches it, and the page reads where it is from [[stage]] and
  * [[lines]].
  *
  * @param engineFor
  *   the engine of a count, given where it tells its events
  * @param start
  *   runs a count's body: on a thread of its own in the UI, at once in the specs
  * @param readTable
  *   reads a review table that exists and is not empty: `ReviewFiles.read` in the UI, a held read
  *   in the specs
  * @param now
  *   the time, for how long a count takes
  */
final class Workspace(
    engineFor: (Event => Unit) => Engine,
    start: (() => Unit) => Unit,
    readTable: Path => Either[String, Vector[Decision]],
    now: () => Instant
):

  /** A workspace that tells the time by the clock. */
  def this(
      engineFor: (Event => Unit) => Engine,
      start: (() => Unit) => Unit,
      readTable: Path => Either[String, Vector[Decision]]
  ) = this(engineFor, start, readTable, () => Instant.now())

  /** A workspace that reads its review tables with `ReviewFiles.read`. */
  def this(engineFor: (Event => Unit) => Engine, start: (() => Unit) => Unit) =
    this(engineFor, start, ReviewFiles.read)

  private val state = AtomicReference(Snapshot(Stage.Idle, Vector.empty, None))

  // The thread of the count under way, to be interrupted by a stop.
  private val counter = AtomicReference(Option.empty[Thread])

  // Decisions one at a time, each read, applied, stored and saved whole; the poll takes no lock.
  private val deciding = ReentrantLock()

  // What was changed on an ended count, for the next one.
  private val chosen = AtomicReference(Chosen.Nothing)

  // The folder the files were last written to or that was chosen for them.
  private val place = AtomicReference(Folders.started)

  // The cards' fonts and logos, kept after the first load that succeeds.
  private val assets = AtomicReference(Option.empty[CardAssets])
  private val loading = ReentrantLock()

  /** The time, as the count's own is told. */
  private[ui] def time: Instant = now()

  /** Where the run is, its lines and what the table on disk lacks, read at one moment: a page that
    * shows more than one of them reads them here, so they agree.
    */
  def snapshot: Snapshot = state.get

  /** The folder the files go to: the one last chosen or written to, else the one the bot was
    * started in.
    */
  def folder: Path = place.get

  /** Remembers `folder` as the one the files go to. */
  def choose(folder: Path): Unit = place.set(folder)

  /** Where the run is. */
  def stage: Stage = state.get.stage

  /** The texts of the last [[Workspace.LineLimit]] events of the latest count, oldest first. */
  def lines: Vector[String] = state.get.lines

  /** Why the review table on disk lacks a decision made on the count, `None` when it holds them
    * all.
    */
  def unsaved: Option[String] = state.get.unsaved

  /** The review of the ended count, `None` before a count has ended. */
  def reviewed: Option[Reviewed] = counted.toOption.map(_.reviewed)

  /** Sets the decision on one counted article and saves the table; refused while counting
    * ([[Workspace.Running]]), before a count has ended ([[Workspace.NoCount]]) or for a page id the
    * count does not hold ([[Workspace.NotInCount]]). `leaveOut` and the reason `why` are read by
    * `Verdict.chosen`. An empty or blank field is `None`; a tab or line break in one is a space, as
    * the table would read it back. The table is written after the decision is stored: a write that
    * fails keeps the decision and tells why in [[unsaved]].
    */
  def decide(
      pageId: PageId,
      leaveOut: Boolean,
      why: Option[String],
      cardName: Option[String]
  ): Either[String, CountedRun] =
    deciding.lock()
    try
      for
        run <- counted
        row <- run.report.ranking.rows
          .find(_.article.pageId == pageId)
          .toRight(Workspace.NotInCount)
        was = run.table.find(_.pageId.contains(pageId)).fold(Verdict.Open)(_.leaveOut)
        flagged = run.options.flag.flags(row.views)
        decision = Decision(
          Some(pageId),
          row.article.title,
          Workspace.cell(cardName),
          Verdict.chosen(was, leaveOut, Workspace.cell(why), flagged)
        )
        decided = run.copy(decisions = Workspace.replaced(run.decisions, row.article, decision))
        _ <- stored(run, decided)
      yield
        save(decided)
        decided
    finally deciding.unlock()

  /** Changes the settings of the ended count that only show it, its cards' or its mobile limits, by
    * `change`, which reads them from its options or refuses; saves the table, which has the flags,
    * and keeps them for the next count. Refused without a count to change ([[WriteRefusal.NoRun]])
    * and with `change`'s refusals ([[WriteRefusal.Fields]]).
    */
  def adjust(
      change: Options => Either[Vector[(Field, String)], Options]
  ): Either[WriteRefusal, CountedRun] =
    deciding.lock()
    try
      for
        run <- counted.left.map(WriteRefusal.NoRun(_))
        options <- change(run.options).left.map(WriteRefusal.Fields(_))
        adjusted = run.copy(options = options)
        _ <- stored(run, adjusted).left.map(WriteRefusal.NoRun(_))
      yield
        chosen.updateAndGet(_.changed(run.options, options)): Unit
        save(adjusted)
        adjusted
    finally deciding.unlock()

  /** The four cards of the ended count's list as they would be written, or why there are none. The
    * fonts and logos are loaded once, on the first call that needs them, and loaded again after a
    * failure. A decision or a setting changed while they are drawn has them drawn again, so that of
    * two answers the later one never shows the older cards.
    */
  def previews: Either[String, Rendered] = counted.flatMap(newest)

  @tailrec
  private def newest(run: CountedRun): Either[String, Rendered] =
    val cards = drawn(run)
    counted match
      case Right(now) if now ne run => newest(now)
      case _                        => cards

  private def drawn(run: CountedRun): Either[String, Rendered] =
    for
      cards <- run.options.cards.toRight(Workspace.NoCards)
      reviewed = run.reviewed
      _ <- Cards.skipped(reviewed.list).toLeft(())
      names <- run.names.toRight(Workspace.NoNames)
      rendered <-
        try
          val loaded = cardAssets(run.options.cache)
          Right(engineFor(_ => ()).renderCards(run.options, cards, reviewed, names, loaded))
        catch case NonFatal(e) => Left(Workspace.notDrawn(e))
    yield rendered

  /** Writes the ended count's list in `format`, its cards and, with `copy`, a copy of its review
    * table into `folder`, by the names of [[WriteFiles]], through the engine as the command line
    * writes them, and gives what each wrote, every file named by its absolute path (a relative
    * folder is taken from the working directory). Refused, with nothing written, while a count runs
    * or before one has ended ([[WriteRefusal.NoRun]]), when the folder is not there or a file would
    * be written over the review table that was read ([[WriteRefusal.Fields]]), and when the review
    * has two rows for one article or leaves the list short ([[WriteRefusal.Held]]). The run is
    * taken as it stands, no decision landing halfway, and its cards are drawn afresh. A file that
    * cannot be written, and cards that cannot be drawn, are a line saying why, and the others are
    * written. Decisions that could not be saved when they were made are saved first, as far as they
    * can be now, which a line tells. The folder is remembered ([[Workspace.folder]]).
    */
  def write(
      format: Format,
      folder: Path,
      copy: Boolean
  ): Either[WriteRefusal, Vector[String]] =
    deciding.lock()
    try
      val at = folder.toAbsolutePath
      for
        run <- counted.left.map(why =>
          WriteRefusal.NoRun(if why == Workspace.NoCount then Workspace.CountFirst else why)
        )
        _ <- Either.cond(
          Files.isDirectory(at),
          (),
          WriteRefusal.Fields(Vector(Field.Out -> s"there is no folder ${at.toString}"))
        )
        places = WriteFiles.of(run.options, format).in(at)
        options = run.options.copy(
          format = format,
          out = Some(places.list),
          reviewOut = Option.when(copy)(places.table),
          cards = run.options.cards.map(_.copy(folder = places.cards))
        )
        _ <- Workspace.filesApart(options).toLeft(()).left.map(WriteRefusal.Fields(_))
        reviewed = run.reviewed
        _ <- Workspace.held(run, reviewed).toLeft(()).left.map(WriteRefusal.Held(_))
      yield
        choose(at)
        written(run, options, reviewed)
    finally deciding.unlock()

  /** Writes the list, the table and the cards, each whether or not another fails. */
  private def written(run: CountedRun, options: Options, reviewed: Reviewed): Vector[String] =
    val lines = Vector.newBuilder[String]
    val engine = engineFor(event => lines ++= event.line)
    def step(what: String, path: Path, body: () => Unit): Unit =
      try body()
      catch
        case e: IOException => lines += Workspace.notWritten(what, path, e)
    // Decisions that could not be saved when they were made: the list and the cards have them.
    if unsaved.nonEmpty then
      save(run)
      lines += unsaved.getOrElse(s"decisions saved: ${run.reviewPath.toString}")
    val names = run.names.getOrElse(Map.empty)
    options.out.foreach(path =>
      step(
        "the list",
        path,
        () =>
          engine.writeList(options, reviewed, _ => ())
          lines += s"list: ${path.toString}"
      )
    )
    options.reviewOut.foreach(path =>
      step(
        "the review table",
        path,
        () => engine.writeTable(path, run.report, run.settled, names, options)
      )
    )
    options.cards.foreach(card =>
      engine.writeCards(options, card, reviewed, run.names, () => cardAssets(options.cache)): Unit
    )
    lines.result()

  /** The ended count when its list is fit to publish, as it is to write, or why not. */
  private[ui] def publishable: Either[Vector[String], CountedRun] =
    for
      run <- counted.left.map(why =>
        Vector(if why == Workspace.NoCount then Workspace.CountFirst else why)
      )
      _ <- Workspace.held(run, run.reviewed).toLeft(())
    yield run

  /** The ended count, or why there is none. */
  private def counted: Either[String, CountedRun] = state.get.stage match
    case Stage.Counted(run) => Right(run)
    case Stage.Counting(_)  => Left(Workspace.Running)
    case _                  => Left(Workspace.NoCount)

  /** Puts `decided` in place of `run`, unless a count has started since. */
  @tailrec
  private def stored(run: CountedRun, decided: CountedRun): Either[String, Unit] =
    val now = state.get
    now.stage match
      case Stage.Counted(current) if current eq run =>
        if state.compareAndSet(now, now.copy(stage = Stage.Counted(decided))) then Right(())
        else stored(run, decided)
      case Stage.Counting(_) => Left(Workspace.Running)
      case _                 => Left(Workspace.NoCount)

  /** Writes `run`'s table to its review path and records whether it could. */
  private def save(run: CountedRun): Unit =
    val path = run.reviewPath
    val failure =
      try
        ReviewFiles.write(path, Iterator(ReviewTable.write(run.table, run.options.allTraffic)))
        None
      catch case e: IOException => Some(Workspace.notWritten("the review table", path, e))
    state.updateAndGet { now =>
      now.stage match
        case Stage.Counted(current) if current eq run => now.copy(unsaved = failure)
        case _                                        => now
    }: Unit

  /** The cards' fonts and logos, loaded on the first call that needs them and kept once loaded; the
    * failure of a load is thrown, and the next call loads again.
    */
  private[ui] def cardAssets(cache: Path): CardAssets =
    assets.get match
      case Some(found) => found
      case None        =>
        loading.lock()
        try
          assets.get match
            case Some(found) => found
            case None        =>
              val loaded = engineFor(tell).cardAssets(cache)
              assets.set(Some(loaded))
              loaded
        finally loading.unlock()

  /** Starts a count of `options` with the review table at `reviewPath`, which is read first: a path
    * that names nothing, or an empty file, is a new table, and the first line says which it is or
    * how many decisions it read. Refused with a message while a count runs ([[Workspace.Running]]),
    * while a decision or a write is being saved ([[Workspace.Saving]]: the count would read the
    * table without it), or with `ReviewFiles`' text when the table cannot be read, and then nothing
    * is counted.
    */
  def count(options: Options, reviewPath: Path): Either[String, Unit] =
    // Not waited for: a write may hold the lock through a first fetch of the fonts.
    if !deciding.tryLock() then Left(Workspace.Saving)
    else
      val read =
        try claimed(reviewPath)
        finally deciding.unlock()
      read.flatMap(decisions => started(chosen.get.in(options), reviewPath, decisions))

  /** Asks the count under way to stop: its thread is interrupted, and the next thing it tells ends
    * it should it have missed that. It has stopped once [[stage]] says so; without a count nothing
    * happens. What it fetched whole stays on the disk.
    */
  def stop(): Unit =
    val asked = state.updateAndGet { now =>
      now.stage match
        case Stage.Counting(count) => now.copy(stage = Stage.Counting(count.copy(stopping = true)))
        case _                     => now
    }
    if Workspace.stopping(asked.stage) then counter.get.foreach(_.interrupt())

  /** Claims the run for a count and reads the review table's decisions; on a refusal the run is as
    * it was. A failure of the read ends the run as failed rather than leave it counting.
    */
  private def claimed(reviewPath: Path): Either[String, Vector[Decision]] =
    val counting = Snapshot(Stage.Counting(Ongoing(now())), Vector.empty, None)
    val running = (now: Snapshot) =>
      now.stage match
        case Stage.Counting(_) => true
        case _                 => false
    Workspace.claim(state, running, counting) match
      case None         => Left(Workspace.Running)
      case Some(before) =>
        try
          decisionsAt(reviewPath) match
            case Left(why) =>
              state.updateAndGet(Workspace.unclaimed(before, _)): Unit
              Left(why)
            case found => found
        catch
          case NonFatal(e)      => Left(failed(e))
          case fatal: Throwable =>
            failed(fatal): Unit
            throw fatal

  /** Starts the claimed count. A count that never began says so rather than stay counting; a fatal
    * error goes on.
    */
  private def started(
      options: Options,
      reviewPath: Path,
      decisions: Vector[Decision]
  ): Either[String, Unit] =
    try Right(start(() => run(options, reviewPath, decisions)))
    catch
      case NonFatal(e)      => Left(failed(e))
      case fatal: Throwable =>
        failed(fatal): Unit
        throw fatal

  /** The decisions of the review table at `path`, telling whether the table is new or how many it
    * read.
    */
  private def decisionsAt(path: Path): Either[String, Vector[Decision]] =
    val empty =
      try Files.isRegularFile(path) && Files.size(path) == 0
      catch case _: IOException => false // ReviewFiles tells why it cannot be read
    val read = if Files.notExists(path) || empty then None else Some(readTable(path))
    read match
      case None =>
        tell(Event.Line(s"a new review table: ${path.toString}"))
        Right(Vector.empty)
      case Some(Right(decisions)) =>
        tell(Event.Line(Workspace.decisionsRead(decisions.size, path)))
        Right(decisions)
      case Some(refused) => refused

  private def run(options: Options, reviewPath: Path, decisions: Vector[Decision]): Unit =
    counter.set(Some(Thread.currentThread))
    val ended =
      try
        val engine = engineFor(told)
        val report = engine.count(options)
        val names = engine.names(options, report.ranking.rows)
        Stage.Counted(CountedRun(options, reviewPath, report, decisions, names))
      catch
        case NonFatal(e)             => Stage.Failed(RunFailure.of(e).text)
        case _: InterruptedException => Stage.Failed(Workspace.Interrupted)
        case fatal: Throwable        =>
          // The run must not stay counting for the life of the server: told, then let go on.
          counter.set(None)
          failed(fatal): Unit
          throw fatal
    counter.set(None)
    // However a count ends that was asked to stop, the stop is why.
    state.updateAndGet(now =>
      now.copy(stage = if Workspace.stopping(now.stage) then Stage.Stopped else ended)
    ): Unit

  /** Ends the run as failed with `error`'s description, the lines kept; the description. */
  private def failed(error: Throwable): String =
    val why = RunFailure.of(error).text
    state.updateAndGet(_.copy(stage = Stage.Failed(why))): Unit
    why

  /** [[tell]] for the count itself, which a stop ends here when nothing it waited for did. */
  private def told(event: Event): Unit =
    tell(event)
    if Workspace.stopping(state.get.stage) then throw InterruptedException(Workspace.Interrupted)

  private def tell(event: Event): Unit =
    val time = now()
    state.updateAndGet { before =>
      val stage = (before.stage, Workspace.progress(event)) match
        case (Stage.Counting(count), Some(progress)) =>
          Stage.Counting(count.advanced(progress, time))
        case (stage, _) => stage
      before.copy(
        stage = stage,
        lines = (before.lines ++ event.line).takeRight(Workspace.LineLimit)
      )
    }: Unit

object Workspace:

  /** The events whose texts [[Workspace.lines]] keeps. */
  val LineLimit: Int = 500

  /** The refusal of a count while another runs. */
  val Running: String = "a count is running"

  /** The refusal of a count while a decision or a write is being saved. */
  val Saving: String = "a decision or write is being saved"

  /** Why a count whose thread was interrupted stopped. */
  val Interrupted: String = "the count was interrupted"

  /** The refusal of a decision or of previews before a count has ended. */
  val NoCount: String = "no count has ended"

  /** The refusal of a decision on a page the count does not hold. */
  val NotInCount: String = "not in this count"

  /** Why there are no previews when the count asked for no cards. */
  val NoCards: String = "no cards asked for"

  /** The refusal of a write before a count has ended. */
  val CountFirst: String = "count first"

  /** Why there are no previews when the suggested names could not be looked up. */
  val NoNames: String = "cards not drawn: no names to give them"

  /** A field's value as the review table would read it back: tab, CR and LF as spaces (the TSV
    * writes them so), trimmed, and `None` when nothing is left.
    */
  private def cell(value: Option[String]): Option[String] =
    value
      .map(_.map(c => if c == '\t' || c == '\r' || c == '\n' then ' ' else c).trim)
      .filter(_.nonEmpty)

  private def stopping(stage: Stage): Boolean = stage match
    case Stage.Counting(count) => count.stopping
    case _                     => false

  /** How far `event` says the count is. */
  private def progress(event: Event): Option[Progress] = event match
    case Event.Line(_)                 => None
    case Event.Advanced(progress)      => Some(progress)
    case Event.Counted(_, done, total) =>
      Some(Progress(Phase.Views, done.toLong, Some(total.toLong)))

  /** `decisions` with `decision` in place of the one that applies to `article` (by page id, else a
    * row by title alone), or added after them.
    */
  private def replaced(
      decisions: Vector[Decision],
      article: Article,
      decision: Decision
  ): Vector[Decision] =
    val byId = decisions.indices.find(i => decisions(i).pageId.contains(article.pageId))
    val at = byId.orElse(
      decisions.indices.find(i =>
        decisions(i).pageId.isEmpty && decisions(i).title == article.title
      )
    )
    at.fold(decisions :+ decision)(decisions.updated(_, decision))

  private def notDrawn(error: Throwable): String = s"cards not drawn: ${Cards.describe(error)}"

  /** The line of a review table read with `count` decisions. */
  private def decisionsRead(count: Int, path: Path): String =
    val decisions = if count == 1 then "decision" else "decisions"
    s"read ${count.toString} $decisions from ${path.toString}"

  /** The run as it was `before` a claim given back, with the lines told since the claim (a font's
    * line of previews loading meanwhile) after its own: nothing told is dropped.
    */
  private[ui] def unclaimed(before: Snapshot, now: Snapshot): Snapshot =
    before.copy(lines = (before.lines ++ now.lines).takeRight(LineLimit))

  /** Why `what` was not written to `path`: the path and the kind of failure, no stack trace. */
  private def notWritten(what: String, path: Path, error: IOException): String =
    s"$what could not be written: ${path.toString} (${error.getClass.getSimpleName})"

  /** The refusals of the rule that the files are apart, at each setting it is about. Only the
    * files' rules are read: the rest were checked when the count started.
    */
  private def filesApart(options: Options): Option[Vector[(Field, String)]] =
    val apart = Options
      .problems(options, LocalDate.MAX)
      .flatMap(problem =>
        problem.fields.filter(FileFields.contains).map(_ -> problem.text(RunForm.label))
      )
    Option.when(apart.nonEmpty)(apart.distinct)

  /** Why the review leaves `run`'s list unfit to write, as the summary tells it. */
  private[ui] def held(run: CountedRun, reviewed: Reviewed): Option[Vector[String]] =
    val short =
      Option.when(reviewed.shortBy > 0)(
        s"list short by ${reviewed.shortBy.toString}: raise Extra articles and count again"
      )
    val why = run.conflicts ++ short
    Option.when(why.nonEmpty)(why)

  private val FileFields = Set(Field.Out, Field.ReviewOut, Field.ReviewIn, Field.Cards)

  /** Puts `claimed` in `ref` unless `running` holds for what it holds: what it held before, or
    * `None` when it was running. A change that lands between the read and the claim (a line told
    * while the cards load) is read again, so only a run that is running refuses the claim.
    */
  @tailrec
  private[ui] def claim[S](ref: AtomicReference[S], running: S => Boolean, claimed: S): Option[S] =
    val before = ref.get
    if running(before) then None
    else if ref.compareAndSet(before, claimed) then Some(before)
    else claim(ref, running, claimed)
