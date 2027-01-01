package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.nio.file.{Files, Path}
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{
  Entered,
  Note,
  OwnProject,
  ResolvedTopic,
  Rulebook
}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{Decider, Lacking}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Statements
import ua.org.wikimedia.mediawiki4s.bots.topics.list.TopicList
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.*
import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.{Kept, NoRatings, PrepareError, Prepared}
import ua.org.wikimedia.mediawiki4s.bots.topics.project.TheirProject
import ua.org.wikimedia.mediawiki4s.cli.{Suggest, UsageError}
import ua.org.wikimedia.mediawiki4s.dumps.DatabaseDumps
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
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** Every error of a rulebook's files. */
private[cli] final case class BookErrors(errors: Vector[ReadError])
    extends RuntimeException("the rulebook has errors")

/** The judges with what they lack. */
private final case class Judging(judges: Judges, notes: Vector[Note])

/** Opens what the commands work on: the rulebook, and the graph and the statements it is asked
  * about, none of them from the network. What is missing is told with the command that makes it.
  */
private[cli] final class Opening(wiring: Main.Wiring, kept: Kept):

  /** The rulebook's folder. */
  def rulesOf(common: Common): Path =
    common.rules.getOrElse(wiring.rules.resolve(common.wiki))

  /** The rulebook, whose mistakes are [[BookErrors]]. */
  def rulebook(common: Common): Rulebook =
    val folder = rulesOf(common)
    if !Files.isDirectory(folder) then
      throw UsageError(s"no rulebook in ${folder.toString}: name its folder with --rules")
    val book = Rulebook.read(folder).fold(e => throw BookErrors(e.toList.toVector), identity)
    if book.wiki.wiki != common.wiki then
      throw UsageError(
        s"the rulebook in ${folder.toString} is of ${book.wiki.wiki}, not of ${common.wiki}"
      )
    book

  /** `folder`, when it is there. */
  def existing(folder: Path): Path =
    if !Files.isDirectory(folder) then throw UsageError(s"no such folder: ${folder.toString}")
    folder

  /** What `read` gives; a folder without a run that it could use is told with the files it needs.
    */
  def inFolder[A](common: Common, graphOnly: Boolean)(read: => A): A =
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
  def command(common: Common, run: Option[LocalDate], graphOnly: Boolean): String =
    val options = Vector("--wiki", common.wiki) ++
      run.toVector.flatMap(day => Vector("--run", Kept.stamp(day))) ++
      common.rules.toVector.flatMap(rules => Vector("--rules", rules.toString)) ++
      Option.when(graphOnly)("--graph-only")
    s"${wiring.program} prepare ${options.map(Shell.quoted).mkString(" ")}"

  /** What `common` and `statements` name. */
  def opened(common: Common, statements: Option[Path]): Work =
    Work(common, rulebook(common), statements)

  /** The rulebook, and the graph and the statements it is asked about. */
  final class Work(common: Common, val book: Rulebook, file: Option[Path]):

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

    /** Tells what a person is warned of in every command. */
    def warn(): Unit = warn(Warnings.of)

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

    /** What only links to discuss keep out of the topic's list, or out of its certain part. */
    def behind(topic: CategoryNode): Behind =
      SubjectList.of(decider, Walks(graph), topic).behind

    /** The links to discuss that `article` is behind for the topic. */
    def asking(topic: CategoryNode, article: ArticleNode): Vector[BehindLink] =
      behind(topic).links.filter { of =>
        of.certain.contains(article) || of.undecided.contains(article)
      }

    /** The notes of a list: the rulebook's, and what the statements lack for it. */
    def notes(list: TopicList): Vector[Note] =
      decider.notes ++ Lacking.rules(statements, book.rules) ++ list.notes

    /** The judges of what belongs to the rulebook's subjects. */
    def judges: Judges = judging.judges

    /** What the judges lack, for a person. */
    def judgeNotes: Vector[String] = judging.notes.map(note => s"judges: ${note.text}")

    private lazy val judging: Judging =
      val resolved = decider.book
      val references = book.wiki.references
      val (vote, ofVote) =
        References.vote(graph, resolved.subjects, resolved.local, references, kept)
      val (typed, ofTyped) = Typed.of(decider.facts, resolved)
      Judging(Judges.of(vote, typed), ofVote ++ ofTyped)

    /** The place among the rulebook's subjects of the one that `text` names. */
    def subject(text: String): Int =
      val node = topic(text)
      val at = decider.book.subjects.indexOf(node)
      if at < 0 then
        val names = decider.book.subjects.map(name).mkString(", ")
        throw UsageError(
          s"${name(node)} is no subject of subjects.tsv, and the judges judge only these: $names"
        )
      at

    /** Whether the judges judge the topic at all. */
    def isJudged(topic: CategoryNode): Boolean =
      judges.of(Judge.Joined, decider.book.subjects.indexOf(topic)).isDefined
