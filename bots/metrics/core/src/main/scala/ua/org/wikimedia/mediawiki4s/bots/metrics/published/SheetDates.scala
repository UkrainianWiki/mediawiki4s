package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.time.LocalDate

import scala.util.Try
import scala.util.matching.Regex

/** Which numbers of a workbook are dates: those of the cells with one of these `styles`, by their
  * order in the file; the days are counted from 1900, or from 1904.
  */
private[published] final case class SheetDates(styles: Set[Int], isFrom1904: Boolean):

  import SheetDates.*

  def ofNumber(value: String, style: Int): Option[LocalDate] = value match
    case Serial(days) if styles.contains(style) => day(days.toInt)
    case _                                      => None

  private def day(days: Int): Option[LocalDate] =
    val date =
      if isFrom1904 then Some(First1904.plusDays(days))
      // Spreadsheets have a 29 February 1900, which was none.
      else if days == 0 || days == NoDay then None
      else if days < NoDay then Some(Before1900.plusDays(days))
      else Some(Before1900.plusDays(days - 1L))
    date.filter(_.getYear <= LastYear)

private[published] object SheetDates:

  private val Serial = """([0-9]{1,7})(?:\.[0-9]+)?""".r

  private val First1904 = LocalDate.of(1904, 1, 1)
  private val Before1900 = LocalDate.of(1899, 12, 31)
  private val NoDay = 60
  private val LastYear = 9999

  private val DayLength = "2026-03-31".length

  /** Of a cell whose value is a date as a text, `2026-03-31T00:00:00`. */
  def ofText(value: String): Option[LocalDate] =
    Try(LocalDate.parse(value.trim.take(DayLength))).toOption

  /** The formats with a date that every program knows by their numbers. */
  private val Known: Set[Int] = Set(14, 15, 16, 17, 22) ++ (27 to 31) ++ Set(36) ++ (50 to 54) ++
    Set(57, 58)

  /** The styles of cells that show a date, of a workbook's `styleSheet`. */
  def styles(xml: PartXml): Set[Int] =
    val read = xml.children(Styles(Map.empty, Vector.empty)) {
      case (before, "numFmts") =>
        before.copy(formats = xml.children(before.formats) { (formats, _) =>
          val format = xml.attribute("numFmtId").flatMap(_.toIntOption)
          val code = xml.attribute("formatCode").getOrElse("")
          xml.skip()
          formats ++ format.map(_ -> isDate(code))
        })
      case (before, "cellXfs") =>
        before.copy(cells = xml.children(before.cells) { (cells, _) =>
          val format = xml.attribute("numFmtId").flatMap(_.toIntOption).getOrElse(0)
          xml.skip()
          cells :+ format
        })
      case (before, _) =>
        xml.skip()
        before
    }
    read.cells.zipWithIndex.collect {
      case (format, at) if read.formats.getOrElse(format, Known(format)) => at
    }.toSet

  /** Whether each format of the file's own is of a date, and the formats of the cells' styles. */
  private final case class Styles(formats: Map[Int, Boolean], cells: Vector[Int])

  /** What a format shows as it stands, colours and languages, and fractions of a second. */
  private val Literal = """"[^"]*"?|\\.|_.|\*.|\[[^\]]*\]?|(?<=[sS])\.0+""".r
  private val Digit = "[0#?]".r
  private val DayOrYear = "[dDyY]".r
  private val Month = "[mM]".r
  private val Time = "[hHsS]".r

  /** By the format of numbers above 0, the first of its parts. An `m` beside hours or seconds is of
    * minutes.
    */
  private def isDate(code: String): Boolean =
    val shown = Literal.replaceAllIn(code, "").takeWhile(_ != ';')
    def has(what: Regex): Boolean = what.findFirstIn(shown).isDefined
    !has(Digit) && (has(DayOrYear) || (has(Month) && !has(Time)))
