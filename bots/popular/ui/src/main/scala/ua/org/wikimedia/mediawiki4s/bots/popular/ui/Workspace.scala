package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.io.IOException
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

import scala.annotation.tailrec
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{Cards, DisplayName, Rendered}
import ua.org.wikimedia.mediawiki4s.bots.popular.review.*
import ua.org.wikimedia.mediawiki4s.id.PageId

/** A count that has ended: what was asked, the review table it was read with and its decisions, the
  * report, and the names Wikidata suggests for every counted row (`None` when they could not be
  * looked up, as the run's lines tell).
  */
final case class CountedRun(
    options: Options,
    reviewPath: Path,
    report: Report,
    decisions: Vector[Decision],
    names: Option[Map[PageId, DisplayName]]
):
  /** The review applied to the count. */
  def reviewed: Reviewed = Review(report.ranking.rows, decisions, options.selection)

  /** The review table's articles with a row by page id and one by title alone, as the page tells
    * them.
    */
  def conflicts: Vector[String] =
    val file = reviewPath.toString
    reviewed.conflicts.map(title =>
      s"$file: two rows for $title, one by page_id and one by title alone: keep one"
    )

  /** The table the review path holds after a decision: every counted article with its decision and
    * suggested name, then the decisions on articles this count lacks.
    */
  def table: Vector[TableRow] =
    val suggested = names.getOrElse(Map.empty).view.mapValues(_.name).toMap
    Review.table(report.ranking.rows, decisions, suggested, options.flag)

/** Where the run is. */
enum Stage:
  /** No count has started. */
  case Idle

  /** A count runs: `done` dump files counted of `total` (both 0 before the first is counted). */
  case Counting(done: Int, total: Int)

  /** The count stopped; `why` tells it as the command line does. */
  case Failed(why: String)

  /** The count has ended. */
  case Counted(run: CountedRun)

/** Why a write wrote nothing. */
enum WriteRefusal:
  /** No count has ended, or one runs: `why` tells which. */
  case NoRun(why: String)

  /** The paths break a rule of the files, each refusal at the setting it is about. */
  case Fields(refusals: Vector[(Field, String)])

  /** The review leaves the list unfit to write, as the command line would refuse it: the lines say
    * why.
    */
  case Held(why: Vector[String])

/** The run of one server: a value of its own, never global state. One count at a time; a count goes
  * on whether or not a page watches it, and the page reads where it is from [[stage]] and
  * [[lines]].
  *
  * @param engineFor
  *   the engine of a count, given where it tells its events
  * @param start
  *   runs a count's body: on a thread of its own in the UI, at once in the specs
  */
final class Workspace(engineFor: (Event => Unit) => Engine, start: (() => Unit) => Unit):

  /** `unsaved`: why the review table on disk lacks a decision made, `None` when it holds them all.
    */
  private final case class State(stage: Stage, lines: Vector[String], unsaved: Option[String])

  private val state = AtomicReference(State(Stage.Idle, Vector.empty, None))

  // Decisions one at a time, each read, applied, stored and saved whole; the poll takes no lock.
  private val deciding = ReentrantLock()

  // The cards' fonts and logos, kept after the first load that succeeds.
  private val assets = AtomicReference(Option.empty[CardAssets])
  private val loading = ReentrantLock()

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
    * count does not hold ([[Workspace.NotInCount]]). An empty or blank field is `None`; a tab or
    * line break in one is a space, as the table would read it back. The table is written after the
    * decision is stored: a write that fails keeps the decision and tells why in [[unsaved]].
    */
  def decide(
      pageId: PageId,
      leaveOut: Option[String],
      cardName: Option[String]
  ): Either[String, CountedRun] =
    deciding.lock()
    try
      for
        run <- counted
        row <- run.report.ranking.rows
          .find(_.article.pageId == pageId)
          .toRight(Workspace.NotInCount)
        decision = Decision(
          Some(pageId),
          row.article.title,
          Workspace.cell(cardName),
          Workspace.cell(leaveOut)
        )
        decided = run.copy(decisions = Workspace.replaced(run.decisions, row.article, decision))
        _ <- stored(run, decided)
      yield
        save(decided)
        decided
    finally deciding.unlock()

  /** The four cards of the ended count's list as they would be written, or why there are none. The
    * fonts and logos are loaded once, on the first call that needs them, and loaded again after a
    * failure.
    */
  def previews: Either[String, Rendered] =
    for
      run <- counted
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

  /** Writes the ended count's list in `format` to `list`, its review table to `table` and its cards
    * to the folder `cards`, through the engine as the command line writes them, and gives what each
    * wrote, every file named by its absolute path (a relative path is taken from the working
    * directory). Refused, with nothing written, while a count runs or before one has ended
    * ([[WriteRefusal.NoRun]]), when the paths break the rule that the files are apart, or the list
    * file or the table is the cards' folder ([[WriteRefusal.Fields]]), and when the review has two
    * rows for one article or leaves the list short ([[WriteRefusal.Held]]). The run is taken as it
    * stands, no decision landing halfway, and its cards are drawn afresh. A file that cannot be
    * written ends the write with a line saying why, the files before it kept; the cards that cannot
    * be drawn or written are a line too, the list and the table kept.
    */
  def write(
      format: Format,
      list: Path,
      cards: Path,
      table: Path
  ): Either[WriteRefusal, Vector[String]] =
    deciding.lock()
    try
      for
        run <- counted.left.map(why =>
          WriteRefusal.NoRun(if why == Workspace.NoCount then Workspace.CountFirst else why)
        )
        options = run.options.copy(
          format = format,
          out = Some(list.toAbsolutePath),
          reviewOut = Some(table.toAbsolutePath),
          cards = run.options.cards.map(_.copy(folder = cards.toAbsolutePath))
        )
        _ <- Workspace.filesApart(options).toLeft(()).left.map(WriteRefusal.Fields(_))
        reviewed = run.reviewed
        _ <- Workspace.held(run, reviewed).toLeft(()).left.map(WriteRefusal.Held(_))
      yield written(run, options, reviewed)
    finally deciding.unlock()

  /** Writes the list, then the table, then the cards, stopping at the first file that fails. */
  private def written(run: CountedRun, options: Options, reviewed: Reviewed): Vector[String] =
    val lines = Vector.newBuilder[String]
    val engine = engineFor(event => lines += event.text)
    def step(what: String, path: Path, body: () => Unit): Boolean =
      try
        body()
        true
      catch
        case e: IOException =>
          lines += Workspace.notWritten(what, path, e)
          false
    val names = run.names.getOrElse(Map.empty)
    val wrote = options.out.forall(path =>
      step(
        "the list",
        path,
        () =>
          engine.writeList(options, reviewed, _ => ())
          lines += s"list: ${path.toString}"
      )
    ) && options.reviewOut.forall(path =>
      step(
        "the review table",
        path,
        () => engine.writeTable(path, run.report, run.decisions, names, options)
      )
    )
    if wrote then
      options.cards.foreach(card =>
        engine.writeCards(options, card, reviewed, run.names, () => cardAssets(options.cache)): Unit
      )
    lines.result()

  /** The ended count, or why there is none. */
  private def counted: Either[String, CountedRun] = state.get.stage match
    case Stage.Counted(run)   => Right(run)
    case Stage.Counting(_, _) => Left(Workspace.Running)
    case _                    => Left(Workspace.NoCount)

  /** Puts `decided` in place of `run`, unless a count has started since. */
  @tailrec
  private def stored(run: CountedRun, decided: CountedRun): Either[String, Unit] =
    val now = state.get
    now.stage match
      case Stage.Counted(current) if current eq run =>
        if state.compareAndSet(now, now.copy(stage = Stage.Counted(decided))) then Right(())
        else stored(run, decided)
      case Stage.Counting(_, _) => Left(Workspace.Running)
      case _                    => Left(Workspace.NoCount)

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
  private def cardAssets(cache: Path): CardAssets =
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
    * that names nothing, or an empty file, is a new table. Refused with a message while a count
    * runs ([[Workspace.Running]]), or with `ReviewFiles`' text when the table cannot be read, and
    * then nothing is counted.
    */
  def count(options: Options, reviewPath: Path): Either[String, Unit] =
    val before = state.get
    val claimed = State(Stage.Counting(0, 0), Vector.empty, None)
    val running = before.stage match
      case Stage.Counting(_, _) => true
      case _                    => false
    if running || !state.compareAndSet(before, claimed) then Left(Workspace.Running)
    else
      decisionsAt(reviewPath) match
        case Left(why) =>
          state.set(before)
          Left(why)
        case Right(decisions) =>
          // A count that never began says so rather than stay counting; a fatal error goes on.
          try Right(start(() => run(options, reviewPath, decisions)))
          catch
            case NonFatal(e)      => Left(failed(e))
            case fatal: Throwable =>
              failed(fatal): Unit
              throw fatal

  private def decisionsAt(path: Path): Either[String, Vector[Decision]] =
    val empty =
      try Files.isRegularFile(path) && Files.size(path) == 0
      catch case _: IOException => false // ReviewFiles tells why it cannot be read
    if Files.notExists(path) || empty then Right(Vector.empty) else ReviewFiles.read(path)

  private def run(options: Options, reviewPath: Path, decisions: Vector[Decision]): Unit =
    val ended =
      try
        val engine = engineFor(tell)
        val report = engine.count(options)
        val names = engine.names(options, report.ranking.rows)
        Stage.Counted(CountedRun(options, reviewPath, report, decisions, names))
      catch
        case NonFatal(e)             => Stage.Failed(RunFailure.of(e).text)
        case _: InterruptedException =>
          Thread.currentThread.interrupt()
          Stage.Failed(Workspace.Interrupted)
        case fatal: Throwable =>
          // The run must not stay counting for the life of the server: told, then let go on.
          failed(fatal): Unit
          throw fatal
    state.updateAndGet(_.copy(stage = ended)): Unit

  /** Ends the run as failed with `error`'s description, the lines kept; the description. */
  private def failed(error: Throwable): String =
    val why = RunFailure.of(error).text
    state.updateAndGet(_.copy(stage = Stage.Failed(why))): Unit
    why

  private def tell(event: Event): Unit =
    state.updateAndGet { now =>
      val stage = event match
        case Event.Counted(_, done, total) => Stage.Counting(done, total)
        case Event.Line(_)                 => now.stage
      now.copy(stage = stage, lines = (now.lines :+ event.text).takeRight(Workspace.LineLimit))
    }: Unit

object Workspace:

  /** The events whose texts [[Workspace.lines]] keeps. */
  val LineLimit: Int = 500

  /** The refusal of a count while another runs. */
  val Running: String = "a count is running"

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

  /** Why `what` was not written to `path`: the path and the kind of failure, no stack trace. */
  private def notWritten(what: String, path: Path, error: IOException): String =
    s"$what could not be written: ${path.toString} (${error.getClass.getSimpleName})"

  /** The refusals of the rule that the files are apart, at each setting it is about, and of a list
    * file or a review table that is the cards' folder itself, at both. Only the files' rules are
    * read: the rest were checked when the count started.
    */
  private def filesApart(options: Options): Option[Vector[(Field, String)]] =
    val apart = Options
      .problems(options, LocalDate.MAX)
      .filter(_.fields.exists(FileFields.contains))
      .flatMap(problem =>
        problem.fields.filter(FileFields.contains).map(_ -> problem.text(RunForm.label))
      )
    val folder = options.cards.map(_.folder.normalize)
    val atFolder = Vector(Field.Out -> options.out, Field.ReviewOut -> options.reviewOut).collect {
      case (field, Some(path)) if folder.contains(path.normalize) =>
        val text = s"${RunForm.label(field)} and ${RunForm.label(Field.Cards)} are one path: " +
          "give each its place"
        Vector(field -> text, Field.Cards -> text)
    }.flatten
    Option.when(apart.nonEmpty || atFolder.nonEmpty)((apart ++ atFolder).distinct)

  /** Why the review leaves `run`'s list unfit to write, as the summary tells it. */
  private def held(run: CountedRun, reviewed: Reviewed): Option[Vector[String]] =
    val short =
      Option.when(reviewed.shortBy > 0)(s"list short by ${reviewed.shortBy.toString}: raise spare")
    val why = run.conflicts ++ short
    Option.when(why.nonEmpty)(why)

  private val FileFields = Set(Field.Out, Field.ReviewOut, Field.ReviewIn, Field.Cards)
