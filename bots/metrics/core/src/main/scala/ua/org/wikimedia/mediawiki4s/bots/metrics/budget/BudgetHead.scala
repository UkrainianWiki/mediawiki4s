package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{CellRef, PublishedText, SheetView}

/** What a column of a budget has. */
private[budget] enum ColumnRole:
  case Number, Name, Type, Details, Unit, Units, Price, Total, Budgeted, Spent, Notes

  /** Known, and not read: what is left, or a share. */
  case Computed

/** How much `local` money is one of `currency`. */
private[budget] final case class Rate(currency: String, local: String, rate: BigDecimal)

/** The heading of a column, `role` none where its words are not known. */
private[budget] final case class Heading(
    at: Int,
    text: String,
    role: Option[ColumnRole],
    currency: Option[String],
    rate: Option[Rate]
):

  /** Whether it tells a rate that could be read in two ways. */
  def isRateUnclear: Boolean = rate.isEmpty && BudgetHead.hasRate(text)

/** A row that names the columns of a budget. */
private[budget] final case class BudgetHead(row: Int, headings: Vector[Heading]):

  def of(roles: ColumnRole*): Vector[Heading] =
    headings.filter(_.role.exists(roles.contains))

  def form: BudgetForm =
    if of(ColumnRole.Type).nonEmpty then BudgetForm.FundTemplate
    else if of(ColumnRole.Spent).nonEmpty then BudgetForm.ExpenseReport
    else BudgetForm.Plan

  def hasPrices: Boolean = of(ColumnRole.Units, ColumnRole.Price).nonEmpty

  /** The heading of the lines' names where it is a name of its own, as a fund's. */
  def ownName: Option[String] =
    val figures = of(BudgetHead.Figures*).map(_.at)
    headings
      .filter(of => figures.forall(of.at < _) && of.role.isEmpty)
      .map(_.text) match
      case Vector(one) if of(ColumnRole.Name, ColumnRole.Details, ColumnRole.Type).isEmpty =>
        Some(one)
      case _ => None

private[budget] object BudgetHead:

  import ColumnRole.*

  /** The columns that stand right of the names. */
  val Figures: Vector[ColumnRole] = Vector(Unit, Units, Price, Total, Budgeted, Spent, Computed)

  /** Those of the sheet, from the top. The row right below one explains its columns, whatever words
    * it has.
    */
  def all(sheet: SheetView): Vector[BudgetHead] =
    val rows = sheet.rows
      .map((row, columns) =>
        row -> columns.map(CellRef(_, row)).filterNot(sheet.isBlank).map(heading(sheet, _))
      )
      .filter((_, headings) => headings.nonEmpty)
    rows
      .foldLeft(Found(Vector.empty, isRightBelow = false)) { case (before, (row, headings)) =>
        val head = BudgetHead(row, headings)
        if !before.isRightBelow && isHead(head) then
          Found(before.heads :+ head, isRightBelow = true)
        else before.copy(isRightBelow = false)
      }
      .heads

  private final case class Found(heads: Vector[BudgetHead], isRightBelow: Boolean)

  private def isHead(head: BudgetHead): Boolean =
    val sums = head.of(Total, Budgeted)
    val isReport = head.of(Budgeted).nonEmpty && head.of(Spent).nonEmpty
    val isPlan = sums.nonEmpty && head.of(Number, Name, Type, Details, Units, Price).nonEmpty
    (isReport || isPlan) && !head.headings.exists(of => CellAmount.read(of.text, None).isDefined)

  /** By the first that fits a heading without its parentheses. */
  private val Words: Vector[(Regex, ColumnRole)] = Vector(
    """%|\bper ?cent|\bbalance\b|\bremain|\bdifference\b|\bleft\b|\bunspent\b|\bnot spent\b""".r ->
      Computed,
    """\b(?:notes?|comments?|remarks?|explanations?|justification)\b""".r -> Notes,
    """^(?:(?:expense|cost|budget) )?types?$|\b(?:expense|cost) (?:type|category)\b|\btype of (?:expense|cost)s?\b""".r -> Type,
    """\b(?:budget (?:line|item)|line item)s?\b""".r -> Name,
    """\b(?:spent|actual|actually)\b""".r -> Spent,
    """\b(?:budgeted|planned|budget)\b""".r -> Budgeted,
    """^(?!.*\btotal\b).*(?:\bprice\b|\bper unit\b|\bunit cost\b)""".r -> Price,
    """\bunits\b|\bquantity\b|\bqty\b|\bnumber of\b""".r -> Units,
    """\btotal\b|\bamount\b|\bsum\b|^costs?$""".r -> Total,
    """\bunit\b""".r -> Unit,
    """^(?:#|№|no\.?|number)$""".r -> Number,
    """\b(?:details?|description)\b""".r -> Details
  )

  /** A heading of these words alone, in one of its languages, is that of the lines' names. */
  private val NameWords: Set[String] =
    ("item items expense expenses expenditure expenditures cost costs revenue revenues income name " +
      "names line lines programme programmes program programs activity activities category " +
      "categories article articles purpose and of the or").split(' ').toSet

  private val NoLetters = """[^\p{L}]+""".r

  private def isName(bare: String): Boolean = bare
    .split('/')
    .exists { part =>
      val words = NoLetters.split(part).filter(_.nonEmpty)
      words.nonEmpty && words.forall(NameWords)
    }

  private val Figure = """([0-9]+(?:[.,][0-9]+)?)"""
  private val Code = """([A-Z]{3})(?!\p{L})"""

  /** `12,5 XYZ per 1 USD`; the number must be a whole one, not the end of `1,234.5`. */
  private val PerOne =
    (s"""(?<![0-9]|[0-9][.,]|[0-9]\\s)$Figure\\s*$Code\\s*""" +
      s"""(?:per|for|/|=)\\s*(?:1\\s*)?$Code""").r.unanchored
  private val OneIs = s"""(?<![0-9.,])1\\s*$Code\\s*=\\s*$Figure\\s*$Code""".r.unanchored

  private val AnyCode = """(?<!\p{L})[A-Z]{3}(?!\p{L})""".r
  private val InParentheses = """\(([^()]*)\)""".r

  /** Words in capitals that look like codes. */
  private val NoCodes = Set("SUM", "QTY")

  private def heading(sheet: SheetView, at: CellRef): Heading =
    val text = PublishedText.line(sheet.text(at))
    val rate = rateIn(text)
    Heading(at.column, text, role(text), currencyIn(text).orElse(rate.map(_.currency)), rate)

  private def role(text: String): Option[ColumnRole] =
    // What is left of a rate outside parentheses says nothing of the column.
    val bare = BudgetWords.bare(withoutRate(text)).stripSuffix(",")
    Words
      .collectFirst { case (word, role) if word.findFirstIn(bare).isDefined => role }
      .orElse(Option.when(isName(bare))(Name))

  /** Whether a heading says what one of a currency is, readable or not. */
  def hasRate(text: String): Boolean = withoutRate(text) != text

  private def withoutRate(text: String): String =
    PerOne.replaceAllIn(OneIs.replaceAllIn(text, " "), " ")

  private def rateIn(text: String): Option[Rate] =
    val found = text match
      case OneIs(currency, number, local)  => Some((currency, number, local))
      case PerOne(number, local, currency) => Some((currency, number, local))
      case _                               => None
    for
      (currency, number, local) <- found
      rate <- CellAmount.read(number, None)
      if rate.signum > 0 && currency != local
    yield Rate(currency, local, rate)

  /** The one code that a heading has, in its parentheses if it has any there. */
  private def currencyIn(text: String): Option[String] =
    val rest = withoutRate(text)
    def codes(in: String): Vector[String] =
      AnyCode.findAllIn(in).toVector.distinct.filterNot(NoCodes)
    val within = codes(InParentheses.findAllMatchIn(rest).map(_.group(1)).mkString(" "))
    Option(if within.nonEmpty then within else codes(rest)).collect { case Vector(one) => one }
