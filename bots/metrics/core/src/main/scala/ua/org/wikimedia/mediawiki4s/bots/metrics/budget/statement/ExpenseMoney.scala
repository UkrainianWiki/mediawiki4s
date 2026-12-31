package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

import java.util.Locale

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form.BudgetMoney
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.SheetCell

/** An amount's `text` without the `marks` of money that stood around it. */
private[budget] final case class MarkedText(text: String, marks: Vector[String])

/** The currencies that signs, codes and cells tell. */
private[budget] object ExpenseMoney:

  private val Dollar = "$"

  /** Those that can be asked for by the sign, of which `$` tells none alone. */
  private val Dollars = Set("USD", "CAD", "AUD", "NZD", "SGD", "HKD")

  private val OfMarks =
    Map("€" -> "EUR", "£" -> "GBP", "₴" -> "UAH", "грн" -> "UAH", "грн." -> "UAH")

  private val Mark = """[$€£₴]|грн\.?|[A-Z]{3}"""
  private val Before = s"""(-?) ?($Mark) ?(.*)""".r
  private val After = s"""(.*?) ?($Mark)""".r

  private val Code = "[A-Z]{3}".r

  def isMark(text: String): Boolean = text == Dollar || code(text).isDefined

  /** Takes the marks off a text on one line, before the amount, after its minus, or behind it. */
  def split(text: String): MarkedText =
    @tailrec
    def next(of: MarkedText): MarkedText = of.text match
      case Before(minus, mark, rest) if isMark(mark) =>
        next(MarkedText(minus + rest, of.marks :+ mark))
      case After(rest, mark) if isMark(mark) => next(MarkedText(rest, of.marks :+ mark))
      case _                                 => of
    next(MarkedText(text, Vector.empty))

  /** The currency of a row by the `cell` of its column, `None` where none was chosen, and by the
    * marks `beside` its amount, of which the local money says nothing against another.
    */
  def of(cell: Option[ExpenseCell], beside: Vector[String]): Told[String] =
    val own = cell.fold(Told.NotChosen)(ofCell)
    val certain = beside.filterNot(_ == SheetCell.LocalMoney)
    val marks = if certain.isEmpty && own.known.isEmpty then beside else certain
    own match
      case _ if marks.isEmpty                           => own
      case Told.Is(code) if marks.forall(fits(_, code)) => own
      case Told.Is(code)      => Told.Unknown((code +: marks).mkString(" "))
      case Told.Unknown(seen) =>
        Told.Unknown((seen +: marks).filter(_.nonEmpty).distinct.mkString(" "))
      case Told.NotChosen | Told.Empty =>
        marks
          .flatMap(code)
          .find(code => marks.forall(fits(_, code)))
          .fold(Told.Unknown(marks.mkString(" ")))(Told.Is(_))

  /** Whether the marks `seen`, which tell no currency for certain, may all be of this one: a dollar
    * sign of any dollar, and the local money of any.
    */
  def isPerhaps(seen: String, currency: String): Boolean =
    val marks = PublishedText.line(seen).split(' ').toVector
    marks.forall(mark => mark == SheetCell.LocalMoney || mark == Dollar && Dollars(currency))

  private def ofCell(cell: ExpenseCell): Told[String] =
    if cell.isUnclear then Told.Unknown("")
    else if cell.isBlank then Told.Empty
    else
      val text = cell.text.toUpperCase(Locale.ROOT)
      code(cell.text)
        .orElse(Some(text).filter(BudgetMoney.isKnown))
        .orElse(BudgetMoney.ofNumber(text))
        // Three capitals are meant as a code, also of a currency that is not known.
        .orElse(Some(cell.text).filter(Code.matches))
        .fold(Told.Unknown(cell.shown))(Told.Is(_))

  private def fits(mark: String, currency: String): Boolean =
    if mark == Dollar then Dollars(currency) else code(mark).contains(currency)

  private def code(mark: String): Option[String] =
    OfMarks.get(mark).orElse(Some(mark).filter(BudgetMoney.isKnown))
