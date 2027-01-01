package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.nio.file.{Files, Path}
import java.time.LocalDate

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{
  Entered,
  Note,
  OwnProject,
  ResolvedTopic,
  Rulebook
}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{Decider, EntryCount, Lacking}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{
  DumpStatements,
  Property,
  StatementAnswers,
  Statements
}
import ua.org.wikimedia.mediawiki4s.bots.topics.list.{Comparison, Explain, Part, TopicList}
import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.*
import ua.org.wikimedia.mediawiki4s.bots.topics.project.{ProjectName, TheirProject}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.KeptSelections
import ua.org.wikimedia.mediawiki4s.bots.{BotConfig, Shown}
import ua.org.wikimedia.mediawiki4s.cli.{Suggest, UsageError}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleNode,
  ArticleRatings,
  CategoryGraph,
  CategoryNode
}
import ua.org.wikimedia.mediawiki4s.dumps.tables.{
  CategoryLinksTable,
  LinkTargetTable,
  PagePropsTable,
  PageTable
}
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.ItemLinks
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource}
import ua.org.wikimedia.mediawiki4s.replicas.Access
import ua.org.wikimedia.mediawiki4s.tables.{ReadError, Tsv}

/** Every error of a rulebook's files. */
private[cli] final case class BookErrors(errors: Vector[ReadError])
    extends RuntimeException("the rulebook has errors")

/** The project of another wiki beside a list, and the `file` to write it to. */
private[cli] final case class Compared(file: Path, project: TheirProject, comparison: Comparison)

/** The commands, on `wiring`. What stops one is thrown. */
private[cli] final class Commands(wiring: Main.Wiring):

  private val kept = Kept(Kept.folder(wiring.env))

  def run(invocation: Invocation): Unit = invocation match
    case asked: Invocation.Prepare             => prepare(asked)
    case Invocation.Status(common, statements) => status(opened(common, statements))
    case asked: Invocation.ListOf              => list(asked)
    case asked: Invocation.Explain             => explain(asked)

  // The rulebook

  private def rulesOf(common: Common): Path =
    common.rules.getOrElse(wiring.rules.resolve(common.wiki))

  private def rulebook(common: Common): Rulebook =
    val folder = rulesOf(common)
    if !Files.isDirectory(folder) then
      throw UsageError(s"no rulebook in ${folder.toString}: name its folder with --rules")
    val book = Rulebook.read(folder).fold(e => throw BookErrors(e.toList.toVector), identity)
    if book.wiki.wiki != common.wiki then
      throw UsageError(
        s"the rulebook in ${folder.toString} is of ${book.wiki.wiki}, not of ${common.wiki}"
      )
    book

  // prepare

  /** What `prepare` asks of the network: the dumps of `dumps`, and the replicas by `access`. */
  private final case class Asked(dumps: DumpSource, access: Option[Access])

  private def prepare(asked: Invocation.Prepare): Unit =
    val common = asked.common
    // A graph alone takes nothing from the replicas.
    def access = if asked.replicas && !asked.graphOnly then reached() else None
    // First of all, so that a wrong one is told whatever else is wrong.
    val online = common.folder.toLeft(Asked(chosen(), access))
    // None is read for a graph alone.
    val book = Option.when(!asked.graphOnly)(rulebook(common))
    Files.createDirectories(kept.folder): Unit
    Outputs.writable(kept.folder)
    val links = asked.wikidata.map(folder => DumpStatements(ItemLinks.open(existing(folder))))
    if links.exists(!_.isWhole) then wiring.tell(Warnings.CutLinks)
    val preparation = Preparation(kept, step => PrepareText(step).foreach(wiring.tell))
    online match
      case Left(folder) => prepareIn(common, book, existing(folder), links, preparation)
      case Right(from)  => prepareFrom(common, book, from, links, preparation)
    preparation.selections(common.wiki)

  /** Where the dumps are read from by the environment. */
  private def chosen(): DumpSource =
    try wiring.source(wiring.env)
    catch case e: IllegalArgumentException => throw UsageError(e.getMessage)

  /** How the environment reaches the replicas, if it does. */
  private def reached(): Option[Access] =
    wiring
      .replicas(wiring.env)
      .fold(
        why => throw UsageError(s"$why, or run with --no-replicas to ask the wikis' API instead"),
        identity
      )

  /** Makes the graph of the run in `--folder`, and takes what `book` needs beside it, the
    * statements from `links` when there are some.
    */
  private def prepareIn(
      common: Common,
      book: Option[Rulebook],
      folder: Path,
      links: Option[DumpStatements],
      preparation: Preparation
  ): Unit =
    val run =
      inFolder(common, book.isEmpty)(preparation.graph(common.wiki, common.run, Runs.in(folder)))
    book.foreach { wanted =>
      wanted.ratings.foreach(preparation.ratings(common.wiki, run, Runs.in(folder), _))
      links match
        case Some(from) => take(common, wanted, run, from, preparation)
        case None       => leave(common, run)
      if besides(wanted).nonEmpty then wiring.tell("projects of other wikis left as they are too")
    }

  /** Tells that the kept statements stay as they are. */
  private def leave(common: Common, run: LocalDate): Unit =
    val held = kept.statements(common.wiki).headOption
    val those = held.fold(s"none are kept, so run: ${command(common, None, false)}") { day =>
      s"those of ${Kept.stamp(day)}"
    }
    wiring.tell(s"statements left as they are, since --folder asks nothing of the network: $those")
    held.flatMap(Warnings.apart(run, _)).foreach(wiring.tell)

  /** Keeps the statements that the rulebook needs from `source`, and warns when they are far from
    * the `run`.
    */
  private def take(
      common: Common,
      book: Rulebook,
      run: LocalDate,
      source: StatementAnswers,
      preparation: Preparation
  ): Unit =
    val today = wiring.today()
    preparation.statements(common.wiki, named(book), source, today)
    Warnings.apart(run, source.day(today)).foreach(wiring.tell)

  /** Makes the graph of the run in the dumps of `from` and takes what `book` needs beside it, the
    * statements from `links` when there are some, else from the service.
    */
  private def prepareFrom(
      common: Common,
      book: Option[Rulebook],
      from: Asked,
      links: Option[DumpStatements],
      preparation: Preparation
  ): Unit =
    val userAgent = BotConfig.userAgent("topics", wiring.env)
    // As the other bots do for a Wikimedia host.
    if !userAgent.hasContact then
      throw UsageError("set MEDIAWIKI4S_USER_AGENT with an operator contact")
    Using.resource(wiring.network(userAgent, from.dumps, from.access)) { network =>
      wiring.tell(s"looking for the run; source: ${from.dumps.line}${downloads(from.dumps)}")
      val run = preparation.graph(common.wiki, common.run, network.runs)
      book.foreach { wanted =>
        wanted.ratings.foreach(preparation.ratings(common.wiki, run, network.runs, _))
        preparation.projects(besides(wanted), network.projects, wiring.today())
        take(common, wanted, run, links.getOrElse(network.statements), preparation)
      }
    }

  private def downloads(source: DumpSource): String = source match
    case _: DumpSource.Site   => "; a table that is not kept yet is downloaded"
    case _: DumpSource.Folder => ""

  /** The projects of other wikis that the topics' files name. */
  private def besides(book: Rulebook): Vector[ProjectName] = book.topics.flatMap(_.beside)

  /** The properties that the topics' files and the rules name. */
  private def named(book: Rulebook): Set[Property] =
    book.topics.flatMap(file => file.inside ++ file.outside).map(_.property).toSet ++
      book.rules.flatMap(_.properties).flatMap(Property.parse)

  private def existing(folder: Path): Path =
    if !Files.isDirectory(folder) then throw UsageError(s"no such folder: ${folder.toString}")
    folder

  /** What `read` gives; a folder without a run that it could use is told with the files it needs.
    */
  private def inFolder[A](common: Common, graphOnly: Boolean)(read: => A): A =
    def needs: String =
      val database = DatabaseDumps.database(common.wiki)
      val start = s"$database/{yyyymmdd}/$database-{yyyymmdd}-"
      val always = Vector(PageTable, CategoryLinksTable, PagePropsTable, LinkTargetTable)
      val files = always.map(table => s"$start${table.tableName}.sql.gz").mkString(", ")
      s"$files (the last one not for an older run, which --run names); without such a folder, run: " +
        command(common, common.run, graphOnly)
    try read
    catch
      case error: (PrepareError.NoRuns | PrepareError.NoRun) =>
        (common.folder, error) match
          case (Some(folder), _: PrepareError.NoRuns) =>
            throw UsageError(
              s"no run of ${common.wiki} in ${folder.toString} has the files a graph is made of: " +
                needs
            )
          case (Some(_), PrepareError.NoRun(_, _, _, None, None)) =>
            throw UsageError(
              s"${error.getMessage}; a graph is made of the files ${needs}"
            )
          case _ => throw error

  /** The command that prepares the graph of `run`, else of the newest one, and, but with
    * `graphOnly`, the statements, without a `--folder`.
    */
  private def command(common: Common, run: Option[LocalDate], graphOnly: Boolean): String =
    val options = Vector("--wiki", common.wiki) ++
      run.toVector.flatMap(day => Vector("--run", Kept.stamp(day))) ++
      common.rules.toVector.flatMap(rules => Vector("--rules", rules.toString)) ++
      Option.when(graphOnly)("--graph-only")
    s"${wiring.program} prepare ${options.map(Shell.quoted).mkString(" ")}"

  // What the other commands work on

  private def opened(common: Common, statements: Option[Path]): Work =
    Work(common, rulebook(common), statements)

  /** The rulebook, and the graph and the statements it is asked about. */
  private final class Work(common: Common, val book: Rulebook, file: Option[Path]):

    /** The run that `prepare` is to be asked for; none beside a folder, whose run the site may not
      * have.
      */
    private def runToPrepare: Option[LocalDate] = common.run.filter(_ => common.folder.isEmpty)

    val prepared: Prepared =
      common.folder.foreach(folder => wiring.tell(s"reading the run in ${folder.toString}"))
      try
        inFolder(common, false) {
          Prepared.open(common.wiki, common.run, common.folder.map(existing), file, kept)
        }
      catch
        case error: (PrepareError.NoGraph | PrepareError.NoStatements | PrepareError.Unreadable) =>
          throw UsageError(s"${error.getMessage}; run: ${command(common, runToPrepare, false)}")

    val graph: CategoryGraph = prepared.graph
    val statements: Statements = prepared.statements
    val decider: Decider = prepared.decider(book)

    def warn(warnings: Prepared => Vector[String]): Unit =
      warnings(prepared).foreach(wiring.tell)

    /** The category that `text` names. */
    def topic(text: String): CategoryNode =
      book.wiki.category(text).flatMap(graph.category).getOrElse {
        val titles = graph.allCategories.map(node => graph.name(node).value).toVector
        val typed = book.wiki.category(text).fold(text)(_.value)
        throw UsageError(s"no category $typed in the run", Suggest.nearest(typed, titles))
      }

    def file(topic: CategoryNode): Option[ResolvedTopic] = decider.book.topics.get(topic)

    /** The project of another wiki that the file of `topic` names, as it was kept last. */
    def theirs(topic: CategoryNode): TheirProject =
      def prepared(what: String) = UsageError(
        s"$what; run: ${command(common, runToPrepare, false)}"
      )
      val name = file(topic).flatMap(_.beside).getOrElse {
        throw UsageError(
          s"no project of another wiki to compare ${this.name(topic)} with: its file in topics/ " +
            "names it by a line of three cells, such as project, en.wikipedia, Chess, with tabs " +
            "between them"
        )
      }
      val day = kept
        .projects(name)
        .headOption
        .getOrElse(throw prepared(s"no project ${Words.project(name)} is kept"))
      val stored = kept.projectFile(name, day)
      TheirProject
        .load(stored)
        .filter(_.name == name)
        .getOrElse(throw prepared(s"cannot read the project in ${stored.toString}"))

    /** The ratings of the graph's articles; only `list` and `status` take the time to read them. */
    def ratings: Either[NoRatings, ArticleRatings] =
      Prepared.ratings(graph, book.ratings, common.folder, kept)

    /** Why columns of the ratings are empty in `list`, and what fills them. */
    def noticeOf(
        ratings: Either[NoRatings, ArticleRatings],
        list: TopicList
    ): Option[String] =
      ratings match
        case Left(none) =>
          RatingText
            .why(graph.date, none)
            .map(why => RatingText.warning(why, command(common, Some(graph.date), false)))
        case Right(_) => RatingText.noProject(list.project)

    /** That the project of `topic` has rated nothing. */
    def noteOfProject(
        topic: ResolvedTopic,
        ratings: Either[NoRatings, ArticleRatings]
    ): Option[Note] =
      for
        project <- topic.project.collect { case OwnProject.Named(name) => name }
        message <- RatingText.ofProject(project, ratings)
        place <- book.places.get(Entered.OfProject(graph.name(topic.topic)))
      yield Note(place.file, place.line, message)

    def name(topic: CategoryNode): String = Words.name(graph.name(topic))

    /** The notes of a list: the rulebook's, and what the statements lack for it. */
    def notes(list: TopicList): Vector[Note] =
      decider.notes ++ Lacking.rules(statements, book.rules) ++ list.notes

  // status

  private def status(work: Work): Unit =
    work.warn(Warnings.ofStatus)
    val decisions = work.decider.wiki
    val entries = EntryCount.all(work.graph, work.decider)
    wiring.stdout(
      StatusText(
        work.prepared,
        RatingText.counts(work.graph.date, work.ratings),
        work.book.version,
        // Those that this command has kept are among them.
        KeptSelections.size(kept.folder, work.graph.wiki),
        decisions,
        entries,
        work.decider.notes ++ Lacking.notes(work.statements, work.book)
      )
    )

  // list

  private def list(asked: Invocation.ListOf): Unit =
    // The rulebook first, so that a wrong folder is told as such.
    val book = rulebook(asked.common)
    val aboutFile = Outputs.about(asked.out)
    Outputs.check(
      Vector(asked.out, aboutFile) ++ asked.undecided ++ asked.beside,
      Inputs.of(
        rulesOf(asked.common),
        kept.folder,
        asked.common.folder.map(_.resolve(DatabaseDumps.database(asked.common.wiki))),
        asked.statements
      )
    )
    val work = Work(asked.common, book, asked.statements)
    val topic = work.topic(asked.topic)
    val decided = work.decider.topic(topic)
    val decisions = if asked.pastDiscussed then decided.pastDiscussed else decided
    val file = work.file(topic)
    // Before the ratings, which take time, so that a project that is not there is told at once.
    val theirs = asked.beside.map(at => at -> work.theirs(topic))
    val ratings = work.ratings
    val list =
      TopicList.of(work.graph, work.statements, decisions, topic, file, ratings.toOption)
    def followed = decided.discussed.keys.count(link => list.reaches(work.graph.parent(link)))
    val beside = theirs.map { (at, project) =>
      Compared(at, project, Comparison.of(work.graph, list, ratings.toOption, project))
    }
    val about = ListText(
      work.prepared,
      work.book.version,
      work.name(topic),
      list,
      Option.when(asked.pastDiscussed)(followed),
      beside,
      LinkText(work.graph, decisions).name,
      work.notes(list) ++ file.flatMap(work.noteOfProject(_, ratings)),
      work.noticeOf(ratings, list)
    )
    def rows(wanted: Part => Boolean) = list.rows.filter(row => wanted(row.part))
    def table(file: Path, wanted: Part => Boolean) =
      Output(file, out => Tsv.write(TopicList.columns, rows(wanted), out): Unit)
    Outputs.write(
      Output(aboutFile, _.write(Shown.lines(about.mkString("", "\n", "\n")))),
      table(asked.out, _ == Part.Certain),
      asked.undecided.toVector.map(table(_, _ != Part.Certain)) ++
        beside.map(found =>
          Output(
            found.file,
            out => Tsv.write(Comparison.columns, found.comparison.rows, out): Unit
          )
        )
    )
    about.foreach(wiring.tell)
    if asked.undecided.isEmpty && list.summary.undecided > 0 then
      wiring.tell(
        "the undecided articles are not written: --undecided FILE writes them, with their ways"
      )

  // explain

  private def explain(asked: Invocation.Explain): Unit =
    val work = opened(asked.common, asked.statements)
    val topic = work.topic(asked.topic)
    val article = found(work, asked.article)
    val decisions = work.decider.topic(topic)
    val list =
      TopicList.of(work.graph, work.statements, decisions, topic, work.file(topic), None)
    work.warn(Warnings.of)
    Words.notes(work.notes(list)).filter(_.nonEmpty).foreach(wiring.tell)
    val explained =
      Explain.article(work.graph, decisions, list, topic, article, asked.most)
    val lines = ExplainText(
      Words.title(work.graph.articleTitle(article)),
      work.name(topic),
      explained,
      LinkText(work.graph, decisions).decided
    )
    wiring.stdout(lines.mkString("", "\n", "\n"))

  private def found(work: Work, text: String): ArticleNode =
    val title = work.book.wiki.article(text)
    title
      .flatMap(name => work.graph.allArticles.find(work.graph.articleTitle(_) == name))
      .getOrElse {
        val typed = title.fold(text)(_.value)
        throw UsageError(
          s"no article $typed in the run (a redirect and a page of another namespace are none)"
        )
      }
