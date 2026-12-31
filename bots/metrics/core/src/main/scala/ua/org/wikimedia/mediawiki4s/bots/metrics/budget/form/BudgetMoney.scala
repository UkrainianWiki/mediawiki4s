package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

import java.util.Currency

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.sheet.SheetView
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.CellRef

/** The currency that a cell of its own tells; `isLocal` where it is called the local one. */
private[budget] final case class BudgetMoney(code: String, isLocal: Boolean)

private[budget] object BudgetMoney:

  private val Label = """(?i)\bcurrency\b""".r
  private val Code = """(?<!\p{L})([A-Z]{3})(?!\p{L})""".r
  private val InTitle = """(?:\bin |[(\[])([A-Z]{3})(?!\p{L})""".r

  private lazy val Known: Set[String] =
    Currency.getAvailableCurrencies.asScala.map(_.getCurrencyCode).toSet

  /** The codes by their numbers of ISO 4217, such as 980, without those that two have. */
  private lazy val Numbered: Map[String, String] =
    Currency.getAvailableCurrencies.asScala.toVector
      .filter(_.getNumericCode > 0)
      .groupMap(_.getNumericCodeAsString)(_.getCurrencyCode)
      .collect { case (number, Vector(code)) => number -> code }

  def ofNumber(number: String): Option[String] = Numbered.get(number)

  def isKnown(code: String): Boolean = Known(code)

  /** The currency that a title tells, as in `Budget plan (in USD)`; other capitals are none. */
  def inTitle(text: String): Option[String] =
    InTitle.findAllMatchIn(text).map(_.group(1)).toVector.distinct.filter(Known) match
      case Vector(one) => Some(one)
      case _           => None

  /** What a cell above the `head` tells: `Local currency: XYZ`, or with the code beside it or
    * below.
    */
  def of(sheet: SheetView, head: BudgetHead): Option[BudgetMoney] =
    val found = for
      (row, columns) <- sheet.rows.takeWhile((row, _) => row < head.row)
      cells = columns.filter(_ <= head.edge).map(CellRef(_, row)).filterNot(sheet.isBlank)
      (at, beside) <- cells.zip(cells.drop(1).map(Some(_)) :+ None)
      text = sheet.text(at)
      if Label.findFirstIn(text).isDefined
      below = CellRef(at.column, row + 1)
      code <- codeIn(text)
        .orElse(beside.map(sheet.text).filter(isCode))
        .orElse(Some(below).filter(_.row < head.row).map(sheet.text).filter(isCode))
    yield BudgetMoney(code, BudgetHead.isLocal(text))
    found.headOption

  private def isCode(text: String): Boolean = Code.matches(text.trim)

  private def codeIn(text: String): Option[String] =
    Code.findAllIn(text).toVector.distinct match
      case Vector(one) => Some(one)
      case _           => None
