package ua.org.wikimedia.mediawiki4s.wikitext.suites

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Using

import Verdict.Kind

/** A line of a suite's table: why the case `name` is not passed whole, and what `mediaWiki` does
  * where the parser and the suite differ.
  */
final case class Verdict(name: String, kind: Kind, reason: String, mediaWiki: String)

object Verdict:

  enum Kind:

    /** The suite expects what MediaWiki does not do. */
    case Exception

    /** The case has something that the parser reads from this stage on. All else in it passes, but
      * where the line tells what MediaWiki does: there the parser is wrong until that stage.
      */
    case Stage(number: Int)

/** The table of a suite, held against what its cases gave. */
object Verdicts:

  /** What a case gave: whether anything `differs` that the parser reads already, and the last
    * `stage` whose constructs the case has, `None` when it has nothing left to read.
    */
  final case class Result(name: String, differs: Boolean, stage: Option[Int])

  /** The lines of `suites/{file}` among the tests' resources. */
  def load(file: String): Vector[Verdict] =
    val path = s"/suites/$file"
    val stream = Option(getClass.getResourceAsStream(path)).getOrElse(sys.error(s"no $path"))
    read(String(Using.resource(stream)(_.readAllBytes()), UTF_8))

  def read(table: String): Vector[Verdict] =
    val lines = table.linesIterator.toVector
    require(lines.headOption.contains(Header), s"the first line has to be: $Header")
    lines.drop(1).map(line)

  private def line(text: String): Verdict = text.split("\t", -1) match
    case Array(name, "exception", reason, mediaWiki) =>
      Verdict(name, Kind.Exception, reason, mediaWiki)
    case Array(name, Stage(number), reason, mediaWiki) =>
      Verdict(name, Kind.Stage(number.toInt), reason, mediaWiki)
    case _ => throw IllegalArgumentException(s"not a line of the table: $text")

  /** What is wrong with `table`, each problem with the name of its case. A stage's line alone does
    * not excuse a case that differs in what is read already.
    */
  def check(table: Vector[Verdict], results: Vector[Result]): Vector[String] =
    val lines = table.groupBy(_.name)
    val cases = results.map(_.name)
    val names = cases.toSet
    repeated(cases).map(name => s"$name: more than one case of this name") ++
      repeated(table.map(_.name)).map(name => s"$name: more than one line") ++
      table
        .map(_.name)
        .distinct
        .filterNot(names)
        .map(name => s"$name: no such case in the suite") ++
      table.flatMap(incomplete) ++
      results.flatMap(result => problem(result, lines.get(result.name).map(_.head)))

  private def incomplete(line: Verdict): Option[String] =
    if line.reason.isEmpty then Some(s"${line.name}: a line without a reason")
    else if line.kind == Kind.Exception && line.mediaWiki.isEmpty then
      Some(s"${line.name}: an exception without MediaWiki's answer")
    else None

  private def problem(result: Result, line: Option[Verdict]): Option[String] =
    val isExcused = line.exists(_.mediaWiki.nonEmpty)
    val told = line.map(_.kind).collect { case Kind.Stage(number) => number }
    val said =
      if result.differs && !isExcused then Some("differs from the suite and is no exception")
      else if !result.differs && isExcused then Some("passes, but its line says that it differs")
      else if line.exists(_.kind == Kind.Exception) || told == result.stage then None
      else
        result.stage match
          case Some(needed) => Some(s"has what stage $needed reads and no line that says so")
          case None         => told.map(stage => s"a line for stage $stage, which it does not need")
    said.map(text => s"${result.name}: $text")

  private def repeated(names: Vector[String]): Vector[String] = names.diff(names.distinct).distinct

  private val Header = "case\tkind\treason\tmediawiki"
  private val Stage = "stage ([23])".r
