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
  * run's files were checked, `statements-{wiki}-{yyyyMMdd}.tsv.gz` as they were on that day, and
  * `vote-{wiki}-{yyyyMMdd}.bin`, what the reference wikis say of the articles of the wiki's graph
  * of that run, which is made again in place when what it is made of changes. Beside them lie the
  * [[KeptSelections]]. Of all these only selections are ever removed, by `prepare`.
  */
final class Kept(val folder: Path):
  import Kept.*

  def graphFile(wiki: String, run: LocalDate): Path =
    folder.resolve(s"$Graph-$wiki-${stamp(run)}$GraphEnding")

  def statementsFile(wiki: String, day: LocalDate): Path =
    folder.resolve(s"$OfStatements-$wiki-${stamp(day)}$StatementsEnding")

  def voteFile(wiki: String, run: LocalDate): Path =
    folder.resolve(s"$OfVote-$wiki-${stamp(run)}$VoteEnding")

  /** Keeps `graph` in its [[graphFile]], which it gives.
    *
    * @param checked
    *   whether the files of the graph's run were checked against the run's status; told by
    *   [[isChecked]] from then on
    */
  def keep(graph: CategoryGraph, checked: Boolean): Path =
    val file = graphFile(graph.wiki, graph.date)
    val mark = checkedFile(graph.wiki, graph.date)
    // Without its mark a graph is not checked, so whatever ends this between two steps is safe.
    Files.deleteIfExists(mark): Unit
    CategoryGraph.save(graph, file)
    if checked then Files.write(mark, Array.emptyByteArray): Unit
    file

  /** Whether the kept graph was made of files that were checked. */
  def isChecked(wiki: String, run: LocalDate): Boolean =
    Files.isRegularFile(checkedFile(wiki, run))

  private def checkedFile(wiki: String, run: LocalDate): Path =
    folder.resolve(s"$Graph-$wiki-${stamp(run)}$CheckedEnding")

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
  private val CheckedEnding = ".checked"
  private val OfStatements = "statements"
  private val StatementsEnding = ".tsv.gz"
  private val OfVote = "vote"
  private val VoteEnding = ".bin"

  /** `$XDG_CACHE_HOME/mediawiki4s/topics` of `env`, or `~/.cache/mediawiki4s/topics`. */
  def folder(env: Map[String, String]): Path = CacheFolder.of("topics", env)

  /** `day` as the dumps name a run: `20261201`. */
  def stamp(day: LocalDate): String = day.format(BASIC_ISO_DATE)

  /** The day `text` names, as [[stamp]] writes it. */
  def day(text: String): Option[LocalDate] =
    Try(LocalDate.parse(text, BASIC_ISO_DATE)).toOption
