package ua.org.wikimedia.mediawiki4s.bots.topics.prepare

import java.io.{IOException, UncheckedIOException}
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.time.temporal.ChronoUnit.DAYS

import scala.annotation.tailrec
import scala.util.control.NonFatal

import sttp.client4.SttpClientException
import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.topics.book.Rulebook
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.*
import ua.org.wikimedia.mediawiki4s.bots.topics.project.{
  ProjectName,
  ProjectSource,
  TheirArticle,
  TheirProject
}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{KeptSelections, Selections}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleRatings, CategoryGraph, RatingNames}
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, DumpRun}
import ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable
import ua.org.wikimedia.mediawiki4s.replicas.ReplicaError
import ua.org.wikimedia.mediawiki4s.title.CategoryName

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

  /** The graph is being read from the run, whose files are as `checking` says. */
  case Reading(run: LocalDate, checking: Checking)

  /** The graph of the run is kept already; `checking` as in [[Prepared]]. */
  case GraphKept(run: LocalDate, file: Path, checking: Checking)
  case GraphMade(file: Path, categories: Int, articles: Int, links: Int)

  /** The ratings of the graph's articles are kept already. */
  case RatingsKept(file: Path)

  /** @param almost
    *   the categories that [[RatingNames.isAlmost almost]] have a name of `ratings.tsv`
    */
  case RatingsMade(file: Path, articles: Int, projects: Int, almost: Vector[CategoryName])

  /** The run of the kept graph gives no ratings, for the reason `why`. */
  case RatingsNotMade(run: LocalDate, why: String)

  /** The project of another wiki is kept already as it is today. */
  case ProjectKept(name: ProjectName, file: Path)

  /** The project is being read from `source`. */
  case ProjectReading(name: ProjectName, source: String)
  case ProjectMade(file: Path, project: TheirProject)

  /** The project could not be read from `source`, for the reason `why`; the next one is asked. */
  case ProjectElsewhere(name: ProjectName, source: String, why: String)

  /** The project could not be read, for the reason `why`. */
  case ProjectNotMade(name: ProjectName, why: String)

  /** The file has the statements of this `day` from `origin` already. */
  case StatementsKept(file: Path, origin: StatementOrigin, day: LocalDate)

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

  /** The statements of this day that are kept are of a dump that was cut short, so all are taken
    * again.
    */
  case StatementsCut(file: Path)

  /** The kept statements of the same day, of the other origin, are in this file too, before others
    * take their place.
    */
  case StatementsAside(file: Path)

  /** The statements of the file are kept, but the commands take those of `newest`, which are newer.
    */
  case StatementsNewer(file: Path, newest: LocalDate)

/** Why there are no ratings to show. */
enum NoRatings:

  /** None are kept, or they cannot be read. */
  case NotKept

  /** The kept ones were read by other names than the rulebook's. */
  case OtherNames

  /** The rulebook names no categories of ratings. */
  case NotForWiki

/** Makes the graph of a run and the statements, once, and keeps them in `kept`. `tell` is given
  * each step.
  */
final class Preparation(kept: Kept, tell: Preparing => Unit):

  /** Makes the graph of the run `asked` for, or of the newest one that has the tables it takes, and
    * gives the run's day. The graph of a run is not made again when it is kept whole and was made
    * of files that were checked or, where the runs are a mounted copy, of such a copy's
    * ([[Runs.matches]]); that of a folder always is ([[Runs.remade]]).
    *
    * The site removes its runs after some months: a run asked for that is there no more keeps the
    * graph that was made of it, checked or not. A run asked for that is missing otherwise, not
    * finished or broken is [[PrepareError.NoRun]]: another one is never taken in its place.
    */
  def graph(wiki: String, asked: Option[LocalDate], runs: Runs): LocalDate =
    def enough(day: LocalDate): Boolean =
      def gone = runs.open(wiki, day).isEmpty
      isKept(wiki, day, runs.matches) || (gone && isKept(wiki, day, _ => true))
    asked.filter(day => !runs.remade && enough(day)).getOrElse {
      val run = asked match
        case None      => runs.newest(wiki).getOrElse(throw PrepareError.NoRuns(wiki))
        case Some(day) => Prepared.finished(runs, wiki, day)
      if runs.remade || !isKept(wiki, run.date, runs.matches) then
        val checking = runs.checking(run)
        tell(Preparing.Reading(run.date, checking))
        val graph = Prepared.read(runs, run)
        val file = kept.keep(graph, checking)
        tell(Preparing.GraphMade(file, graph.categories, graph.articles, graph.links))
      run.date
    }

  /** Whether the graph of the run of `day` is kept whole, of files that are `enough`, and tells so.
    */
  private def isKept(wiki: String, day: LocalDate, enough: Checking => Boolean): Boolean =
    val file = kept.graphFile(wiki, day)
    val checking = kept.checking(wiki, day)
    val whole = Files.isRegularFile(file) && enough(checking) &&
      CategoryGraph.load(file).isDefined
    if whole then tell(Preparing.GraphKept(day, file, checking))
    whole

  /** Reads the ratings of the articles of the kept graph of `run`, by `names`, unless they are kept
    * already. A run that is gone, broken or cannot be reached is told and no error: a list needs no
    * ratings.
    */
  def ratings(wiki: String, run: LocalDate, runs: Runs, names: RatingNames): Unit =
    val file = kept.ratingsFile(wiki, run)
    if Prepared.keptRatings(file, names).isRight then tell(Preparing.RatingsKept(file))
    else
      val read =
        for
          graph <- CategoryGraph.load(kept.graphFile(wiki, run)).toRight("its graph is not kept")
          ratings <- Prepared.ratingsOf(runs, graph, names)
        yield ratings
      read match
        case Left(why)      => tell(Preparing.RatingsNotMade(run, why))
        case Right(ratings) =>
          ArticleRatings.save(ratings, file)
          val projects = ratings.projects.size
          tell(Preparing.RatingsMade(file, ratings.rated, projects, ratings.almost))

  /** Reads the projects `names` of other wikis, each once, from the first of `sources` that gives
    * its articles, but for those that are kept as they are `today`. One that none gives is told and
    * no error: only the comparison needs it, and an older file of it stays.
    */
  def projects(
      names: Vector[ProjectName],
      sources: => Vector[ProjectSource],
      today: LocalDate
  ): Unit =
    names.distinct.foreach { name =>
      val file = kept.projectFile(name, today)
      if TheirProject.load(file).exists(_.name == name) then tell(Preparing.ProjectKept(name, file))
      else
        read(name, sources.toList).foreach { (source, articles) =>
          val project = TheirProject(name, today, source, articles)
          TheirProject.save(project, file)
          tell(Preparing.ProjectMade(file, project))
        }
    }

  /** The articles of the project from the first of `sources` that gives some, and what it is. */
  @tailrec
  private def read(
      name: ProjectName,
      sources: List[ProjectSource]
  ): Option[(source: String, articles: Vector[TheirArticle])] = sources match
    case Nil            => None
    case source :: rest =>
      tell(Preparing.ProjectReading(name, source.line))
      Preparation.articlesOf(name, source) match
        case Right(articles)           => Some((source.line, articles))
        case Left(why) if rest.isEmpty =>
          tell(Preparing.ProjectNotMade(name, why))
          None
        case Left(why) =>
          tell(Preparing.ProjectElsewhere(name, source.line, why))
          read(name, rest)

  /** Fetches what the rules and the judging of articles may ask of `wiki` and the statements with
    * `properties`, which the topics' files name and the rules beside, each set once, unless a file
    * of the same day and origin that has them all is kept: of `today`, or of the dump's day. One
    * that lacks some is fetched again whole, with what it has beside, which another rulebook may
    * need, and so is one of a dump that was cut short. One of the other origin is put aside first
    * ([[Kept.putAside]]), since the service's of a past day cannot be fetched again; the day has a
    * file all the time.
    */
  def statements(
      wiki: String,
      properties: Set[Property],
      source: StatementAnswers,
      today: LocalDate
  ): Unit =
    val day = source.day(today)
    val file = kept.statementsFile(wiki, day)
    val wanted = StatementSource.once(
      StatementSource.forRules(wiki) ++ StatementSource.forJudging(wiki) ++
        StatementSource.forTopics(wiki, properties)
    )
    def fetch(sets: Vector[Wanted], aside: Option[StatementOrigin]): Unit =
      val fetched =
        source.fetch(wiki, sets, today, progress => tell(Preparing.Fetching(progress)))
      aside.foreach(origin => tell(Preparing.StatementsAside(kept.putAside(wiki, day, origin))))
      StatementsCopy.keep(fetched, file)
      tell(Preparing.StatementsMade(file))
    held(file, wiki) match
      case None                                                      => fetch(wanted, None)
      case Some(own) if Preparation.other(own.origin, source.origin) =>
        fetch(wanted, Some(own.origin))
      case Some(own) =>
        val lacking = wanted.filterNot(set => own.sets.exists(_.covers(set)))
        // What there is less of than there could be is not kept
        val cut = own.origin == StatementOrigin.Dump(isWhole = false)
        if lacking.isEmpty && !cut then tell(Preparing.StatementsKept(file, own.origin, day))
        else
          if cut then tell(Preparing.StatementsCut(file))
          else tell(Preparing.StatementsLack(file, lacking))
          // The whole ones stay when the source has only those of a cut dump
          val aside = Option.when(!cut && own.origin != source.origin)(own.origin)
          fetch(StatementSource.once(wanted ++ own.sets), aside)
    kept
      .statements(wiki)
      .headOption
      .filter(_.isAfter(day))
      .foreach(newest => tell(Preparing.StatementsNewer(file, newest)))

  /** Removes the kept selections of rules whose graph or statements are not there any more, and
    * tells of those that cannot be removed.
    */
  def selections(wiki: String): Unit =
    val cleaned = KeptSelections.clean(
      kept.folder,
      wiki,
      kept.graphs(wiki).map(kept.graphFile(wiki, _)),
      kept.statements(wiki).map(kept.statementsFile(wiki, _))
    )
    if cleaned.removed.files > 0 then tell(Preparing.SelectionsRemoved(cleaned.removed))
    cleaned.left.headOption.foreach(why => tell(Preparing.SelectionsLeft(cleaned.left.size, why)))

  /** What the file of statements for `wiki` has, if it is there and can be read; not the
    * statements, which would take their room while others are fetched.
    */
  private def held(file: Path, wiki: String): Option[Preparation.Held] =
    Option
      .when(Files.isRegularFile(file))(StatementsCopy.read(file))
      .flatMap(_.toOption)
      .filter(_.wiki == wiki)
      .map(read => Preparation.Held(read.origin, read.fetched))

private[topics] object Preparation:

  /** The origin and the sets of kept statements. */
  private final case class Held(origin: StatementOrigin, sets: Vector[Wanted])

  /** Whether one of the two is the service and the other a dump. */
  private def other(a: StatementOrigin, b: StatementOrigin): Boolean =
    (a == StatementOrigin.Service) != (b == StatementOrigin.Service)

  /** The articles of the project, or why there are none. */
  private def articlesOf(
      name: ProjectName,
      source: ProjectSource
  ): Either[String, Vector[TheirArticle]] =
    try
      val articles = source.articles(name)
      Either.cond(
        articles.nonEmpty,
        articles,
        "it has no articles there: is its name as that wiki writes it, capitals too?"
      )
    catch
      case _: ModuleUnavailable => Left("that wiki has no ratings of its projects")
      // Its text names hosts and tables, never an account or a value.
      case error: ReplicaError => Left(error.getMessage)
      // Whatever it is, such as the JDK's refusal of a host: only the comparison needs the project.
      case NonFatal(error) => Left(SafeError.describe(error))

/** The graph and the statements that a command works on.
  *
  * @param checking
  *   what is known of the files that the graph is made of, now or when it was kept
  * @param selections
  *   what rules select from them, as far as it is kept; none for a run that is read from a folder
  */
final case class Prepared(
    graph: CategoryGraph,
    statements: Statements,
    checking: Checking,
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
    // Missing statements are told at once, before anything is loaded.
    val facts: () => Statements = statements match
      case Some(file) =>
        if !Files.isRegularFile(file) then throw PrepareError.NoFile(file)
        () => asked(wiki, file)
      case None =>
        val day = kept.statements(wiki).headOption
        val newest = day.getOrElse(throw PrepareError.NoStatements(wiki, None))
        () => keptOf(wiki, newest, kept)
    folder.map(Runs.in) match
      case Some(runs) =>
        // The statements first: a folder's run takes long to read.
        val held = facts()
        val found = run match
          case None      => runs.newest(wiki).getOrElse(throw PrepareError.NoRuns(wiki))
          case Some(day) => finished(runs, wiki, day)
        Prepared(read(runs, found), held, runs.checking(found), None)
      case None =>
        def sources = for
          day <- run.orElse(kept.graphs(wiki).headOption)
          file <- statements.orElse(
            kept.statements(wiki).headOption.map(kept.statementsFile(wiki, _))
          )
        yield KeptSelections.Sources(kept.graphFile(wiki, day), file)
        val (read, selections) = KeptSelections.beside(kept.folder, wiki, sources) {
          AtOnce.both(facts(), graph(wiki, run, kept))
        }
        val (held, found) = read
        Prepared(found, held, kept.checking(wiki, found.date), selections)

  /** The kept graph of `wiki` alone, of the run of the day `run`, else of the newest one: for a
    * wiki without statements or a rulebook. [[Kept.checking]] tells what is known of its run's
    * files.
    */
  def graph(wiki: String, run: Option[LocalDate], kept: Kept): CategoryGraph =
    val day = run.orElse(kept.graphs(wiki).headOption)
    val file = day.map(kept.graphFile(wiki, _)).filter(Files.isRegularFile(_))
    file match
      case None        => throw PrepareError.NoGraph(wiki, run, false)
      case Some(found) =>
        CategoryGraph.load(found).getOrElse(throw PrepareError.NoGraph(wiki, day, true))

  /** The ratings of the articles of `graph`, by `names`, the rulebook's: those that are kept, or
    * with a `folder` those of its run.
    */
  def ratings(
      graph: CategoryGraph,
      names: Option[RatingNames],
      folder: Option[Path],
      kept: Kept
  ): Either[NoRatings, ArticleRatings] =
    names.toRight(NoRatings.NotForWiki).flatMap { wanted =>
      folder match
        case None       => keptRatings(kept.ratingsFile(graph.wiki, graph.date), wanted)
        case Some(runs) =>
          ratingsOf(Runs.in(runs), graph, wanted).left.map(_ => NoRatings.NotKept)
    }

  private[topics] def keptRatings(
      file: Path,
      names: RatingNames
  ): Either[NoRatings, ArticleRatings] =
    Option
      .when(Files.isRegularFile(file))(file)
      .flatMap(ArticleRatings.load)
      .toRight(NoRatings.NotKept)
      .filterOrElse(_.names == names, NoRatings.OtherNames)

  /** The ratings that the run of `graph` gives, or why it gives none. */
  private[topics] def ratingsOf(
      runs: Runs,
      graph: CategoryGraph,
      names: RatingNames
  ): Either[String, ArticleRatings] =
    try
      runs
        .open(graph.wiki, graph.date)
        .map(ArticleRatings.read(_, graph, names))
        .toRight("it is not there")
    catch
      case error: DumpError => Left(error.getMessage)
      case error: (IOException | UncheckedIOException | SttpClientException) =>
        Left(SafeError.describe(error))

  /** What a run is found to be when a table of it is missing or cannot be read. */
  private object Broken:
    def unapply(error: DumpError): Option[String] = error match
      case _: (DumpError.NoTable | DumpError.NoFile | DumpError.NoColumn | DumpError.Damaged |
            DumpError.Mismatch) =>
        Some(error.getMessage)
      case _ => None

  private def asked(wiki: String, file: Path): Statements =
    val statements =
      StatementsCopy.read(file).fold(error => throw PrepareError.Unreadable(error.text), identity)
    if statements.wiki != wiki then throw PrepareError.OtherWiki(file, statements.wiki, wiki)
    statements

  /** The statements that are kept of the day `at`. */
  private def keptOf(wiki: String, at: LocalDate, kept: Kept): Statements =
    StatementsCopy.read(kept.statementsFile(wiki, at)) match
      case Right(statements) =>
        if statements.wiki != wiki then
          val why =
            s"the kept statements of ${Kept.stamp(at)} are for ${statements.wiki}, not for $wiki"
          throw PrepareError.NoStatements(wiki, Some(why))
        statements
      case Left(error) =>
        val why = s"the kept statements of ${Kept.stamp(at)} cannot be read: ${error.message}"
        throw PrepareError.NoStatements(wiki, Some(why))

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
    catch case Broken(why) => throw unusable(runs, run.wiki, run.date, why)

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
