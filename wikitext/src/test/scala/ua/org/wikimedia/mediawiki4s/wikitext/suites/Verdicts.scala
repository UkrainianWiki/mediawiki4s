package ua.org.wikimedia.mediawiki4s.wikitext.suites

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Using

import Verdict.Kind

/** A line of a suite's table: why the case `name` is not passed whole. Where the parser and the
  * suite differ, `differs` tells in how many pieces of each kind, and `mediaWiki` what MediaWiki
  * does.
  */
final case class Verdict(
    name: String,
    kind: Kind,
    differs: Map[String, Int],
    reason: String,
    mediaWiki: String
)

object Verdict:

  enum Kind:

    /** The suite expects what MediaWiki does not do. */
    case Exception

    /** The case has something that the parser reads from this stage on. Where such a line tells a
      * difference, the parser is wrong until that stage.
      */
    case Stage(number: Int)

/** The table of a suite, held against what its cases gave. */
object Verdicts:

  /** What a case gave: in how many pieces of each kind it `differs`, of what the parser reads
    * already ([[Differences.of]]), and the last `stage` whose constructs the case has, `None` when
    * it has nothing left to read.
    */
  final case class Result(name: String, differs: Map[String, Int], stage: Option[Int])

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
    case Array(name, Written(kind), differs, reason, mediaWiki) =>
      Verdict(name, kind, differences(differs), reason, mediaWiki)
    case _ => throw IllegalArgumentException(s"not a line of the table: $text")

  private object Written:
    def unapply(kind: String): Option[Kind] = kind match
      case "exception"   => Some(Kind.Exception)
      case Stage(number) => Some(Kind.Stage(number.toInt))
      case _             => None

  private def differences(written: String): Map[String, Int] =
    written
      .split(' ')
      .filter(_.nonEmpty)
      .map:
        case Number(kind, number) => kind -> number.toInt
        case other => throw IllegalArgumentException(s"not a number of differences: $other")
      .toMap

  /** What is wrong with `table`, each problem with the name of its case. A case has to differ in as
    * many pieces of each kind as its line tells, so that no line hides another difference.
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
    else if line.kind == Kind.Exception && line.differs.isEmpty then
      Some(s"${line.name}: an exception that tells no difference")
    else if line.differs.nonEmpty != line.mediaWiki.nonEmpty then
      Some(s"${line.name}: a difference and MediaWiki's answer go together")
    else None

  private def problem(result: Result, line: Option[Verdict]): Option[String] =
    val expected = line.fold(Map.empty[String, Int])(_.differs)
    val told = line.map(_.kind).collect { case Kind.Stage(number) => number }
    val said =
      if result.differs != expected then
        Some(s"differs in ${shown(result.differs)}, and its line tells ${shown(expected)}")
      else if line.exists(_.kind == Kind.Exception) || told == result.stage then None
      else
        result.stage match
          case Some(needed) => Some(s"has what stage $needed reads and no line that says so")
          case None         => told.map(stage => s"a line for stage $stage, which it does not need")
    said.map(text => s"${result.name}: $text")

  private def shown(differences: Map[String, Int]): String =
    if differences.isEmpty then "nothing" else Differences.written(differences)

  private def repeated(names: Vector[String]): Vector[String] = names.diff(names.distinct).distinct

  private val Header = "case\tkind\tdiffers\treason\tmediawiki"
  private val Stage = "stage ([23])".r
  private val Number = """([a-z]+):([1-9]\d*)""".r
