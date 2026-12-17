package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.regex.Pattern

/** Reads a hand-kept tab-separated file: comment lines (`#`) and blank lines are skipped, each
  * entry is checked for its field count, its order and duplicates. Errors name the line number.
  */
private object TsvFile:

  def read(resource: String): String =
    val stream = Option(getClass.getResourceAsStream(resource))
      .getOrElse(throw IllegalArgumentException(s"resource $resource is missing"))
    try new String(stream.readAllBytes(), StandardCharsets.UTF_8)
    finally stream.close()

  /** An entry of a file: its line number, its text and its tab-separated fields. */
  final case class Entry(number: Int, line: String, fields: Vector[String])

  /** The entries of a file, each with `fields` fields; entries must be strictly sorted. */
  def entries(text: String, fields: Int): Vector[Entry] =
    val kept = text.split("\r?\n", -1).toVector.zipWithIndex.collect {
      case (line, index) if line.nonEmpty && !line.startsWith("#") && !line.isBlank =>
        Entry(index + 1, line, line.split("\t", -1).toVector)
    }
    // Checked line by line, so the first bad line is the one reported.
    kept.zip(None +: kept.map(e => Some(e.line))).foreach {
      case (Entry(number, line, parts), previous) =>
        if parts.size != fields then
          throw bad(number, s"expected $fields tab-separated fields, found ${parts.size}: $line")
        if parts.exists(_.isBlank) then throw bad(number, s"an empty field: $line")
        previous.foreach { p =>
          if p == line then throw bad(number, s"duplicate entry: $line")
          if p > line then throw bad(number, s"entries are not sorted: $line")
        }
    }
    kept

  def bad(number: Int, message: String): IllegalArgumentException =
    IllegalArgumentException(s"line $number: $message")

/** The class names of modules whose default (the capitalised words of the module name) is wrong. */
final class ModuleNames(byPath: Map[String, String]):

  def classNameOf(path: String, moduleName: String): String =
    byPath.getOrElse(path, Naming.className(moduleName))

object ModuleNames:

  /** A line of module-names.tsv: the module path and its class name. */
  private val Fields = 2

  def parse(text: String): ModuleNames =
    val entries = TsvFile.entries(text, Fields)
    val pairs = entries.map {
      case TsvFile.Entry(number, _, Vector(path, name)) => entry(number, path, name)
      // entries has checked the count; never reached.
      case TsvFile.Entry(number, line, _) =>
        throw TsvFile.bad(number, s"expected $Fields fields: $line")
    }
    ModuleNames(pairs.toMap)

  private def entry(number: Int, path: String, name: String): (String, String) =
    val segments = Words.pathSegments(path)
    def joined(parts: Vector[String]) =
      parts.flatMap(Words.split).mkString.toLowerCase(Locale.ROOT)
    val allowed = Set(joined(segments.takeRight(1)), joined(segments))
    if !Naming.isIdentifier(name) || !Character.isUpperCase(name.codePointAt(0)) then
      throw TsvFile.bad(number, s"'$name' is not an identifier that starts with a capital: $name")
    if !allowed(name.toLowerCase(Locale.ROOT)) || name.exists(c => !c.isLetterOrDigit) then
      throw TsvFile.bad(
        number,
        s"'$name' is not the name of module '$path' (its last segment, or all segments, " +
          "with the separators removed, in any case)"
      )
    path -> name

  def load(): ModuleNames = parse(TsvFile.read("/module-names.tsv"))

/** The parameters whose enumerations stay open strings, by glob on module path and name. */
final class OpenEnums(rules: Vector[OpenEnums.Rule]):

  private val compiled = rules.map(OpenEnums.Compiled(_))

  def matches(modulePath: String, parameterName: String): Boolean =
    compiled.exists(_.matches(modulePath, parameterName))

  /** The rules that match no parameter, templated ones included, of any module of the sets. */
  def unmatched(sets: Seq[SnapshotSet]): Vector[OpenEnums.Rule] =
    val seen = for
      set <- sets
      module <- set.modules
      param <- module.parameters ++ module.templated
    yield (module.path, param.name)
    compiled.filterNot(c => seen.exists((path, name) => c.matches(path, name))).map(_.rule)

object OpenEnums:

  /** A line of open-enums.tsv: the field, module and parameter patterns of a rule. */
  private val Fields = 3

  final case class Rule(family: String, module: String, parameter: String)

  /** A rule with its globs compiled. */
  private final case class Compiled(rule: Rule):
    private val module = glob(rule.module)
    private val parameter = glob(rule.parameter)

    def matches(modulePath: String, parameterName: String): Boolean =
      module.matcher(modulePath).matches && parameter.matcher(parameterName).matches

  private[codegen] def glob(text: String): Pattern =
    val regex = new java.lang.StringBuilder
    text.foreach {
      case '*' => regex.append(".*")
      case '?' => regex.append('.')
      case c   => regex.append(Pattern.quote(c.toString))
    }
    Pattern.compile(regex.toString, Pattern.DOTALL)

  def parse(text: String): OpenEnums =
    OpenEnums(TsvFile.entries(text, Fields).map {
      case TsvFile.Entry(_, _, Vector(f, m, p)) => Rule(f, m, p)
      // entries has checked the count; never reached.
      case TsvFile.Entry(number, line, _) =>
        throw TsvFile.bad(number, s"expected $Fields fields: $line")
    })

  def load(): OpenEnums = parse(TsvFile.read("/open-enums.tsv"))
