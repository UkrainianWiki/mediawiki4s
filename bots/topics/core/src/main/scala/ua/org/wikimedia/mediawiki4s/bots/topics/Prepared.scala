package ua.org.wikimedia.mediawiki4s.bots.topics

import java.io.IOException
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.time.temporal.ChronoUnit.DAYS

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Rulebook
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Selections
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryGraph
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, DumpRun}

/** Why there is no graph or there are no statements to work on. The message says what is missing,
  * not what to do about it.
  */
sealed abstract class PrepareError(message: String) extends RuntimeException(message)

object PrepareError:

  /** The run asked for cannot be used, for the reason `why`.
    *
    * @param before
    *   the day of the newest complete run before it
    * @param after
    *   the day of the oldest complete run after it
    */
  final case class NoRun(
      wiki: String,
      run: LocalDate,
      why: String,
      before: Option[LocalDate],
      after: Option[LocalDate]
  ) extends PrepareError(
        s"the run ${Kept.stamp(run)} of $wiki cannot be used: $why; complete runs nearest to it: " +
          s"${NoRun.named(before)} before, ${NoRun.named(after)} after"
      )

  object NoRun:
    private def named(run: Option[LocalDate]): String = run.fold("none")(Kept.stamp)

  /** The wiki has no run with the tables that are needed. */
  final case class NoRuns(wiki: String) extends PrepareError(s"$wiki has no complete run")

  /** No graph is kept, of `run` when one was asked for, or the kept one cannot be read. */
  final case class NoGraph(wiki: String, run: Option[LocalDate], damaged: Boolean)
      extends PrepareError(NoGraph.text(wiki, run, damaged))

  object NoGraph:
    private def text(wiki: String, run: Option[LocalDate], damaged: Boolean): String =
      val of = run.fold("")(day => s" of the run ${Kept.stamp(day)}")
      if damaged then s"the kept graph$of of $wiki cannot be read"
      else s"no graph$of of $wiki is kept"

  /** No statements are kept for the wiki, or, `why`, the newest ones cannot be used. */
  final case class NoStatements(wiki: String, why: Option[String])
      extends PrepareError(why.getOrElse(s"no statements are kept for $wiki"))

  /** The statements' file that was asked for is not there. */
  final case class NoFile(file: Path) extends PrepareError(s"no such file: ${file.toString}")

  /** The statements' file that was asked for holds those for the wiki `found`. */
  final case class OtherWiki(file: Path, found: String, wiki: String)
      extends PrepareError(
        s"${file.toString} holds the statements for $found, not for $wiki"
      )

  /** The statements' file that was asked for cannot be read. */
  final case class Unreadable(text: String) extends PrepareError(text)

/** What the preparing tells as it goes. */
enum Preparing:

  /** The graph is being read from the run; `checked` says whether its files can be checked. */
  case Reading(run: LocalDate, checked: Boolean)

  /** The graph of the run is kept already; `checked` as in [[Prepared]]. */
  case GraphKept(run: LocalDate, file: Path, checked: Boolean)
  case GraphMade(file: Path, categories: Int, articles: Int, links: Int)

  /** The statements of this day are kept already. */
  case StatementsKept(file: Path)

  /** The statements of this day that are kept are without the sets `lacking`, so all are fetched
    * again.
    */
  case StatementsLack(file: Path, lacking: Vector[Wanted])
  case Fetching(progress: Progress)
  case StatementsMade(file: Path)

  /** Kept selections were removed, whose graph or statements are not kept any more. */
  case SelectionsRemoved(size: KeptSelections.Size)

  /** So many of them could not be removed, the first of them for the reason `why`; no command reads
    * them, so nothing else fails.
    */
  case SelectionsLeft(files: Int, why: IOException)

/** Makes the graph of a run and the statements, once, and keeps them in `kept`. `tell` is given
  * each step.
  */
final class Preparation(kept: Kept, tell: Preparing => Unit):

  /** Makes the graph of the run `asked` for, or of the newest one that has the tables it takes, and
    * gives the run's day. The graph of a run of the site is not made again when it is kept whole
    * and was made of files that were checked; that of a folder always is ([[Runs.remade]]).
    *
    * The site removes its runs after some months: a run asked for that it has no more keeps the
    * graph that was made of it, checked or not. A run asked for that is missing otherwise, not
    * finished or broken is [[PrepareError.NoRun]]: another one is never taken in its place.
    */
  def graph(wiki: String, asked: Option[LocalDate], runs: Runs): LocalDate =
    def enough(day: LocalDate): Boolean =
      isKept(wiki, day, true) || (runs.open(wiki, day).isEmpty && isKept(wiki, day, false))
    asked.filter(day => !runs.remade && enough(day)).getOrElse {
      val run = asked match
        case None      => runs.newest(wiki).getOrElse(throw PrepareError.NoRuns(wiki))
        case Some(day) => Prepared.finished(runs, wiki, day)
      if runs.remade || !isKept(wiki, run.date, true) then
        tell(Preparing.Reading(run.date, run.described))
        val graph = Prepared.read(runs, run)
        val file = kept.keep(graph, run.described)
        tell(Preparing.GraphMade(file, graph.categories, graph.articles, graph.links))
      run.date
    }

  /** Whether the graph of the run of `day` is kept whole, and tells so; with `needsChecked` only
    * when its run's files were checked.
    */
  private def isKept(wiki: String, day: LocalDate, needsChecked: Boolean): Boolean =
    val file = kept.graphFile(wiki, day)
    val checked = kept.isChecked(wiki, day)
    val whole = Files.isRegularFile(file) && (checked || !needsChecked) &&
      CategoryGraph.load(file).isDefined
    if whole then tell(Preparing.GraphKept(day, file, checked))
    whole

  /** Fetches what the rules and the judging of articles may ask of `wiki` and the statements with
    * `properties`, which the topics' files name, unless a file of `today` that has them all is
    * kept. One that lacks some is fetched again whole, with what it has beside, which another
    * rulebook may need.
    */
  def statements(
      wiki: String,
      properties: Set[Property],
      source: => StatementSource,
      today: LocalDate
  ): Unit =
    val file = kept.statementsFile(wiki, today)
    val wanted = StatementSource.forRules(wiki) ++ StatementSource.forJudging(wiki) ++
      StatementSource.forTopics(wiki, properties)
    def fetch(sets: Vector[Wanted]): Unit =
      val fetched =
        source.fetch(wiki, sets, today, progress => tell(Preparing.Fetching(progress)))
      StatementsCopy.keep(fetched, file)
      tell(Preparing.StatementsMade(file))
    val held = Option
      .when(Files.isRegularFile(file))(StatementsCopy.read(file))
      .flatMap(_.toOption)
      .filter(_.wiki == wiki)
      .map(_.fetched)
    held match
      case None       => fetch(wanted)
      case Some(sets) =>
        val lacking = wanted.diff(sets)
        if lacking.isEmpty then tell(Preparing.StatementsKept(file))
        else
          tell(Preparing.StatementsLack(file, lacking))
          fetch(wanted ++ sets.diff(wanted))

  /** Removes the kept selections of rules whose graph or statements are not there any more, and
    * tells of those that cannot be removed.
    */
  def selections(wiki: String): Unit =
    val cleaned = KeptSelections.clean(kept, wiki)
    if cleaned.removed.files > 0 then tell(Preparing.SelectionsRemoved(cleaned.removed))
    cleaned.left.headOption.foreach(why => tell(Preparing.SelectionsLeft(cleaned.left.size, why)))

/** The graph and the statements that a command works on.
  *
  * @param checked
  *   whether the files that the graph is made of were checked against their run's status, now or
  *   when it was kept
  * @param selections
  *   what rules select from them, as far as it is kept; none for a run that is read from a folder
  */
final case class Prepared(
    graph: CategoryGraph,
    statements: Statements,
    checked: Boolean,
    selections: Option[KeptSelections]
):

  /** The decider of `book`, which runs only the rules whose links are not kept. */
  def decider(book: Rulebook): Decider =
    val facts = Facts(graph, statements)
    Decider(facts, book, selections.fold(Selections.of(facts))(Selections.of(facts, _)))

  /** How many days the statements are from the run, when that is more than [[Prepared.Near]]. */
  def apart: Option[Long] = Prepared.apart(graph.date, statements.date)

object Prepared:

  /** The most days between a run and the statements that need no warning. */
  val Near: Long = 45

  /** What is told of a graph of the run of `run` that has no mark of its files being checked. */
  def unchecked(run: LocalDate): String =
    s"the run ${Kept.stamp(run)}: its files are not known to have been checked"

  def apart(run: LocalDate, statements: LocalDate): Option[Long] =
    Some(math.abs(DAYS.between(run, statements))).filter(_ > Near)

  /** The graph and the statements for `wiki`; nothing is asked of the network, and what is missing
    * is a [[PrepareError]].
    *
    * @param run
    *   the run's day, else the newest there is
    * @param folder
    *   where to read the run from, instead of the kept graph
    * @param statements
    *   the statements' file, else the newest that is kept
    */
  def open(
      wiki: String,
      run: Option[LocalDate],
      folder: Option[Path],
      statements: Option[Path],
      kept: Kept
  ): Prepared =
    def facts = statements.fold(newest(wiki, kept))(asked(wiki, _))
    folder.map(Runs.in) match
      case Some(runs) =>
        // The statements first: a folder's run takes long to read.
        val held = facts
        val found = run match
          case None      => runs.newest(wiki).getOrElse(throw PrepareError.NoRuns(wiki))
          case Some(day) => finished(runs, wiki, day)
        Prepared(read(runs, found), held, found.described, None)
      case None =>
        val (read, selections) = KeptSelections.beside(kept, wiki, run, statements) {
          AtOnce.both(facts, graph(wiki, run, kept))
        }
        val (held, found) = read
        Prepared(found, held, kept.isChecked(wiki, found.date), selections)

  /** The kept graph of `wiki` alone, of the run of the day `run`, else of the newest one: for a
    * wiki without statements or a rulebook. [[Kept.isChecked]] tells whether its run's files were
    * checked.
    */
  def graph(wiki: String, run: Option[LocalDate], kept: Kept): CategoryGraph =
    val day = run.orElse(kept.graphs(wiki).headOption)
    val file = day.map(kept.graphFile(wiki, _)).filter(Files.isRegularFile(_))
    file match
      case None        => throw PrepareError.NoGraph(wiki, run, false)
      case Some(found) =>
        CategoryGraph.load(found).getOrElse(throw PrepareError.NoGraph(wiki, day, true))

  private def asked(wiki: String, file: Path): Statements =
    if !Files.isRegularFile(file) then throw PrepareError.NoFile(file)
    val statements =
      StatementsCopy.read(file).fold(error => throw PrepareError.Unreadable(error.text), identity)
    if statements.wiki != wiki then throw PrepareError.OtherWiki(file, statements.wiki, wiki)
    statements

  private def newest(wiki: String, kept: Kept): Statements =
    val day = kept.statements(wiki).headOption
    val read = day.map(at => at -> StatementsCopy.read(kept.statementsFile(wiki, at)))
    read match
      case Some((at, Right(statements))) =>
        if statements.wiki != wiki then
          val why =
            s"the kept statements of ${Kept.stamp(at)} are for ${statements.wiki}, not for $wiki"
          throw PrepareError.NoStatements(wiki, Some(why))
        statements
      case Some((at, Left(error))) =>
        val why = s"the kept statements of ${Kept.stamp(at)} cannot be read: ${error.message}"
        throw PrepareError.NoStatements(wiki, Some(why))
      case None => throw PrepareError.NoStatements(wiki, None)

  /** The run of `day` when it has the tables that every graph is read from. */
  private[topics] def finished(runs: Runs, wiki: String, day: LocalDate): DumpRun =
    val run = runs.open(wiki, day).getOrElse(throw unusable(runs, wiki, day, "it is not there"))
    val lacking =
      CategoryGraph.OlderTables.map(_.tableName).filterNot(run.tables.contains).toVector.sorted
    if lacking.nonEmpty then throw unusable(runs, wiki, day, s"it lacks ${lacking.mkString(", ")}")
    run

  /** The graph of `run`; a run that turns out broken is named with the ones nearest to it. */
  private[topics] def read(runs: Runs, run: DumpRun): CategoryGraph =
    try CategoryGraph.read(run)
    catch
      case error: (DumpError.NoTable | DumpError.NoFile | DumpError.NoColumn | DumpError.Damaged |
            DumpError.Mismatch) =>
        throw unusable(runs, run.wiki, run.date, error.getMessage)

  private def unusable(runs: Runs, wiki: String, day: LocalDate, why: String): PrepareError =
    val dates = runs.dates(wiki)
    // Only the newest run may still be without the link targets it needs; an older one without them
    // is of the form that names a category by its title.
    def complete(date: LocalDate): Boolean =
      runs.open(wiki, date).exists { run =>
        Runs.has(run, CategoryGraph.Tables) ||
        (Runs.has(run, CategoryGraph.OlderTables) && !dates.headOption.contains(date))
      }
    PrepareError.NoRun(
      wiki,
      day,
      why,
      dates.filter(_.isBefore(day)).find(complete),
      dates.filter(_.isAfter(day)).reverseIterator.find(complete)
    )
