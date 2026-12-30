package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Using

/** By what rules MediaWiki 1.47 writes numbers, words and dates in each language: a table that
  * `scripts/wikitext-truth.sh save-language-rules` writes, whose columns `LanguageRules.php` tells.
  */
private[expand] object RulesTable:

  /** What is decided for the language `code`. */
  final class Row(val code: String, cells: Map[String, String]):

    def text(column: String): String = unescaped(cells(column))

    /** The texts of a list, none for an empty cell. */
    def texts(column: String): Vector[String] = cells(column) match
      case ""   => Vector.empty
      case cell => cell.split("\\|", -1).toVector.map(unescaped)

  /** The table as it lies in the jar, the names of its columns, and where the line of each code is:
    * a line is read only when it is asked for.
    */
  private lazy val (table: Array[Byte], columns: Vector[String], places: Map[String, Place]) =
    val bytes = Using.resource(getClass.getResourceAsStream("languages/rules.tsv"))(_.readAllBytes)
    val ends = bytes.indices.filter(bytes(_) == '\n')
    val lines = ends.zip(ends.drop(1)).map((before, end) => Place(before + 1, end))
    val names = cellsOf(bytes, lines.head)
    (bytes, names, lines.tail.map(place => codeAt(bytes, place) -> place).toMap)

  /** Where a line begins, and where it ends. */
  final private case class Place(from: Int, until: Int)

  private def codeAt(bytes: Array[Byte], place: Place): String =
    String(bytes, place.from, bytes.indexOf('\t'.toByte, place.from) - place.from, UTF_8)

  private def cellsOf(bytes: Array[Byte], place: Place): Vector[String] =
    String(bytes, place.from, place.until - place.from, UTF_8).split("\t", -1).toVector

  def codes: Vector[String] = places.keys.toVector.sorted

  /** Whether MediaWiki knows the language `code`. */
  def has(code: String): Boolean = places.contains(code)

  /** The rules of `code`, or of the code that took its place; `None` for one that is not known. */
  def of(code: String): Option[Row] =
    places
      .get(code)
      .map(cellsOf(table, _))
      .flatMap:
        case Vector(_, now) => of(now)
        case line           => Some(Row(code, columns.zip(line).toMap))

  private def unescaped(text: String): String =
    if text.indexOf('\\') < 0 then text
    else Escape.replaceAllIn(text, found => Signs(found.group(1)))

  private val Escape = "\\\\(.)".r

  /** What stands for each sign, as a replacement has it. */
  private val Signs = Map("t" -> "\t", "n" -> "\n", "p" -> "|", "\\" -> "\\\\")
