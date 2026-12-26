package ua.org.wikimedia.mediawiki4s.bots.topics

import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE
import java.util.regex.Pattern

import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

import ua.org.wikimedia.mediawiki4s.dumps.CacheFolder
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryGraph

/** The graphs and the statements kept in `folder`, by their names: `graph-{wiki}-{yyyyMMdd}.bin` of
  * the wiki's run of that day, with an empty `graph-{wiki}-{yyyyMMdd}.checked` beside it when the
  * run's files were checked, or `graph-{wiki}-{yyyyMMdd}.mounted` when they lay in a mounted copy
  * of the site with their run's status, and `statements-{wiki}-{yyyyMMdd}.tsv.gz` as they were on
  * that day. Nothing is ever removed.
  */
final class Kept(val folder: Path):
  import Kept.*

  def graphFile(wiki: String, run: LocalDate): Path =
    folder.resolve(s"$Graph-$wiki-${stamp(run)}$GraphEnding")

  def statementsFile(wiki: String, day: LocalDate): Path =
    folder.resolve(s"$OfStatements-$wiki-${stamp(day)}$StatementsEnding")

  /** Keeps `graph` in its [[graphFile]], which it gives.
    *
    * @param checking
    *   what is known of the files of the graph's run; told by [[checking]] from then on
    */
  def keep(graph: CategoryGraph, checking: Checking): Path =
    val file = graphFile(graph.wiki, graph.date)
    // Without a mark nothing is known of a graph, so whatever ends this between two steps is safe.
    Marks.values.foreach(mark => Files.deleteIfExists(markFile(graph.wiki, graph.date, mark)))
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

  /** `$XDG_CACHE_HOME/mediawiki4s/topics` of `env`, or `~/.cache/mediawiki4s/topics`. */
  def folder(env: Map[String, String]): Path = CacheFolder.of("topics", env)

  /** `day` as the dumps name a run: `20261201`. */
  def stamp(day: LocalDate): String = day.format(BASIC_ISO_DATE)

  /** The day `text` names, as [[stamp]] writes it. */
  def day(text: String): Option[LocalDate] =
    Try(LocalDate.parse(text, BASIC_ISO_DATE)).toOption
