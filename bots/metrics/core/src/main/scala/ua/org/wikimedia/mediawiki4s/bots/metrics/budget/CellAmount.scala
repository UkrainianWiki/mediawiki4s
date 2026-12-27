package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{
  CellRef,
  PublishedText,
  Reason,
  SheetView
}

/** What a cell says of a sum of money. */
private[budget] enum CellAmount:

  /** It is empty, or says that there is none. */
  case Blank
  case Sum(amount: BigDecimal)
  case Unclear(reason: Reason)

  def sum: Option[BigDecimal] = this match
    case Sum(amount) => Some(amount)
    case _           => None

  /** Whether it says that there is something, though perhaps not what. */
  def isSomething: Boolean = this match
    case Blank       => false
    case Sum(amount) => amount.signum != 0
    case Unclear(_)  => true

/** Reads sums from the texts of cells, never by way of a `Double`. A number that has three digits
  * after its only comma could be read in two ways, so it is not read; one with a point is what the
  * file has for a number of its own, and not read either where the cell is a text.
  */
private[budget] object CellAmount:

  private val Plain = """-?[0-9]+(?:\.[0-9]+)?""".r
  private val Thousands = """-?[1-9][0-9]{0,2}\.[0-9]{3}""".r
  private val DecimalComma = """-?[0-9]+,(?:[0-9]{1,2}|[0-9]{4,})|-?0,[0-9]+""".r
  private val Commas = """-?[0-9]{1,3}(?:(?:,[0-9]{3})+\.[0-9]+|(?:,[0-9]{3}){2,})""".r
  private val Points = """-?[0-9]{1,3}(?:(?:\.[0-9]{3})+,[0-9]+|(?:\.[0-9]{3}){2,})""".r
  private val Spaces = """-?[0-9]{1,3}(?: [0-9]{3})+(?:[.,][0-9]+)?""".r

  private val Sign: Regex = """^[$€£₴] ?| ?[$€£₴]$""".r

  /** The sum of the cell `at`, in a column of this `currency`. */
  def of(sheet: SheetView, at: CellRef, currency: Option[String]): CellAmount =
    if sheet.lacksValue(at) then Unclear(Reason.NoValue)
    else if sheet.isBlank(at) then Blank
    else if sheet.cell(at).exists(_.date.isDefined) then Unclear(Reason.NotAmount)
    else if sheet.merge(at).exists(_.isTall) then Unclear(Reason.Merged)
    else if sheet.cell(at).exists(_.isNumberAsText) && Thousands.matches(sheet.text(at).trim) then
      Unclear(Reason.NotAmount)
    else read(sheet.text(at), currency).fold(Unclear(Reason.NotAmount))(Sum(_))

  /** The number that a text is, alone or beside a sign of money or the code of its `currency`. */
  def read(text: String, currency: Option[String]): Option[BigDecimal] =
    bare(text, currency) match
      case plain @ Plain()        => Some(BigDecimal(plain))
      case comma @ DecimalComma() => Some(BigDecimal(comma.replace(',', '.')))
      case commas @ Commas()      => Some(BigDecimal(commas.replace(",", "")))
      case points @ Points()      => Some(BigDecimal(points.replace(".", "").replace(',', '.')))
      case spaces @ Spaces()      => Some(BigDecimal(spaces.replace(" ", "").replace(',', '.')))
      case _                      => None

  /** A text on one line without the sign or the code of its money, its minus a hyphen. */
  def bare(text: String, currency: Option[String]): String =
    val line = PublishedText.line(text).replace('−', '-')
    Sign.replaceAllIn(
      currency.fold(line)(code => line.stripPrefix(code).stripSuffix(code).trim),
      ""
    )
