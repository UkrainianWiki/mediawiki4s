package ua.org.wikimedia.mediawiki4s.bots.topics.prepare

import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{FileSystemException, Files, Path}
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE
import java.util.HexFormat
import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Replacement, StatementOrigin}
import ua.org.wikimedia.mediawiki4s.bots.topics.project.ProjectName
import ua.org.wikimedia.mediawiki4s.dumps.CacheFolder
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryGraph

/** The graphs and the statements kept in `folder`, by their names: `graph-{wiki}-{yyyyMMdd}.bin` of
  * the wiki's run of that day, with an empty `graph-{wiki}-{yyyyMMdd}.checked` beside it when the
  * run's files were checked, or `graph-{wiki}-{yyyyMMdd}.mounted` when they lay in a mounted copy
  * of the site with their run's status, and `statements-{wiki}-{yyyyMMdd}.tsv.gz` as they were on
  * that day, or `statements-{wiki}-{yyyyMMdd}.service.tsv.gz` and `….dump.tsv.gz` when those of the
  * other origin took their place (a second one of a day is `.service-2.tsv.gz`). Beside a graph are
  * the ratings of its articles, `ratings-{wiki}-{yyyyMMdd}.tsv.gz`, when the rulebook names their
  * categories, and `vote-{wiki}-{yyyyMMdd}.bin`, what the reference wikis say of its articles,
  * which is made again in place when what it is made of changes. The projects of other wikis that
  * topics are compared with are `project-{wiki}-{name}-{yyyyMMdd}.tsv.gz`, their names
  * percent-encoded. Beside them lie the copies of statements ([[StatementsCopy]]) and the
  * [[KeptSelections]]. Nothing is ever removed but what belongs to a graph that is kept anew (its
  * mark and its ratings) and, by `prepare`, selections whose graph or statements are gone.
  */
final class Kept(val folder: Path):
  import Kept.*

  def graphFile(wiki: String, run: LocalDate): Path =
    folder.resolve(s"$Graph-$wiki-${stamp(run)}$GraphEnding")

  def statementsFile(wiki: String, day: LocalDate): Path =
    folder.resolve(s"$OfStatements-$wiki-${stamp(day)}$StatementsEnding")

  def voteFile(wiki: String, run: LocalDate): Path =
    folder.resolve(s"$OfVote-$wiki-${stamp(run)}$VoteEnding")

  /** Keeps the statements of `day`, which are of `origin`, under a name of their own too, before
    * those of the other origin take their place, and gives that file. No command takes it by
    * itself, but `--statements` does. What was put aside before stays: another file gets a number,
    * the same one is not kept twice.
    */
  def putAside(wiki: String, day: LocalDate, origin: StatementOrigin): Path =
    val file = statementsFile(wiki, day)
    val word = origin match
      case StatementOrigin.Service => "service"
      case StatementOrigin.Dump(_) => "dump"
    def place(number: Int): Path =
      val numbered = if number == 1 then word else s"$word-${number.toString}"
      folder.resolve(s"$OfStatements-$wiki-${stamp(day)}.$numbered$StatementsEnding")
    @tailrec
    def put(number: Int): Path =
      val found = place(number)
      if !Files.exists(found) then
        linked(file, found)
        found
      else if Files.mismatch(found, file) < 0 then found
      else put(number + 1)
    put(1)

  /** Gives `file` the second name `other`, or makes a copy where the file system has no links. */
  private def linked(file: Path, other: Path): Unit =
    try Files.createLink(other, file): Unit
    catch
      case _: (UnsupportedOperationException | FileSystemException) =>
        Replacement.whole(other)(part => Files.copy(file, part): Unit)

  /** The ratings of the articles of the graph of `run`. */
  def ratingsFile(wiki: String, run: LocalDate): Path =
    folder.resolve(s"$OfRatings-$wiki-${stamp(run)}$RatingsEnding")

  /** The project of another wiki as it was on `day`. */
  def projectFile(name: ProjectName, day: LocalDate): Path =
    folder.resolve(s"${projectStart(name)}${stamp(day)}$ProjectEnding")

  /** Keeps `graph` in its [[graphFile]], which it gives.
    *
    * @param checking
    *   what is known of the files of the graph's run; told by [[checking]] from then on
    */
  def keep(graph: CategoryGraph, checking: Checking): Path =
    val file = graphFile(graph.wiki, graph.date)
    // Without a mark nothing is known of a graph, so whatever ends this between two steps is safe.
    Marks.values.foreach(mark => Files.deleteIfExists(markFile(graph.wiki, graph.date, mark)))
    // The ratings were read for the graph that was there.
    Files.deleteIfExists(ratingsFile(graph.wiki, graph.date))
    CategoryGraph.save(graph, file)
    Marks
      .get(checking)
      .map(markFile(graph.wiki, graph.date, _))
      .foreach(Files.write(_, Array.emptyByteArray))
    file

  /** What is known of the files that the kept graph was made of. */
  def checking(wiki: String, run: LocalDate): Checking =
    Marks
      .collectFirst {
        case (checking, mark) if Files.isRegularFile(markFile(wiki, run, mark)) => checking
      }
      .getOrElse(Checking.Unchecked)

  private def markFile(wiki: String, run: LocalDate, mark: String): Path =
    folder.resolve(s"$Graph-$wiki-${stamp(run)}$mark")

  /** The days of the runs of `wiki` whose graphs are kept, the newest first. */
  def graphs(wiki: String): Vector[LocalDate] = days(s"$Graph-$wiki-", GraphEnding)

  /** The days of the kept statements for `wiki`, the newest first. */
  def statements(wiki: String): Vector[LocalDate] =
    days(s"$OfStatements-$wiki-", StatementsEnding)

  /** The days on which the project `name` was kept, the newest first. */
  def projects(name: ProjectName): Vector[LocalDate] = days(projectStart(name), ProjectEnding)

  private def days(start: String, ending: String): Vector[LocalDate] =
    val name = (Pattern.quote(start) + """(\d{8})""" + Pattern.quote(ending)).r
    if !Files.isDirectory(folder) then Vector.empty
    else
      Using
        .resource(Files.list(folder))(_.iterator.asScala.map(_.getFileName.toString).toVector)
        .collect { case name(day) => day }
        .flatMap(day)
        .sorted(using Ordering[LocalDate].reverse)

object Kept:

  private val Graph = "graph"
  private val GraphEnding = ".bin"

  /** The endings of the empty files that say what is known of a graph's files. */
  private val Marks = Map(Checking.Checked -> ".checked", Checking.Mounted -> ".mounted")

  private val OfStatements = "statements"
  private val StatementsEnding = ".tsv.gz"
  private val OfVote = "vote"
  private val VoteEnding = ".bin"

  private val OfRatings = "ratings"
  private val RatingsEnding = ".tsv.gz"

  private val OfProject = "project"
  private val ProjectEnding = ".tsv.gz"

  /** The most characters of a project's name in a file's; a file's name has at most 255. */
  private val LongestName = 150

  private def projectStart(name: ProjectName): String =
    s"$OfProject-${name.wiki}-${encoded(name.project)}-"

  /** `name` in letters that every file system takes, one form for each name; of a long one its
    * start and its SHA-1.
    */
  private def encoded(name: String): String =
    val whole = URLEncoder.encode(name, UTF_8).replace("*", "%2A")
    if whole.length <= LongestName then whole
    else
      val sum = MessageDigest.getInstance("SHA-1").digest(name.getBytes(UTF_8))
      val hash = HexFormat.of.formatHex(sum)
      s"${whole.take(LongestName - hash.length)}$hash"

  /** `$XDG_CACHE_HOME/mediawiki4s/topics` of `env`, or `~/.cache/mediawiki4s/topics`. */
  def folder(env: Map[String, String]): Path = CacheFolder.of("topics", env)

  /** `day` as the dumps name a run: `20261201`. */
  def stamp(day: LocalDate): String = day.format(BASIC_ISO_DATE)

  /** The day `text` names, as [[stamp]] writes it. */
  def day(text: String): Option[LocalDate] =
    Try(LocalDate.parse(text, BASIC_ISO_DATE)).toOption
