package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.CellAmount
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.sheet.SheetView
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.CellRef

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

  /** Whether its sums are in the money of the country, whichever this is. */
  def isLocal: Boolean = currency.isEmpty && BudgetHead.isLocal(text)

/** A row that names the columns of a budget. `borrowedFrom` is the row of another head of the
  * sheet, whose heading of the sums this one lacks and has from there.
  */
private[budget] final case class BudgetHead(
    row: Int,
    headings: Vector[Heading],
    borrowedFrom: Option[Int]
):

  /** The last column that is known. */
  val last: Int = headings.filter(_.role.isDefined).map(_.at).maxOption.getOrElse(0)

  /** The last column of the table: that of the headings right beside the known ones. What stands
    * farther to the right, as a list to choose from, is nothing of the budget.
    */
  val edge: Int =
    headings.map(_.at).filter(_ > last).sorted.foldLeft(last) { (edge, at) =>
      if at == edge + 1 then at else edge
    }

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
        BudgetHead(
          row,
          withoutLists(
            columns.map(CellRef(_, row)).filterNot(sheet.isBlank).map(heading(sheet, _))
          ),
          None
        )
      )
      .filter(_.headings.nonEmpty)
    val whole = among(rows, Some(_).filter(isHead))
    lent(whole).fold(whole)(lender =>
      among(rows, head => Some(head).filter(isHead).orElse(borrowed(head, lender, whole)))
    )

  private def among(
      rows: Vector[BudgetHead],
      read: BudgetHead => Option[BudgetHead]
  ): Vector[BudgetHead] =
    rows
      .foldLeft(Found(Vector.empty, isRightBelow = false)) { (before, row) =>
        Option
          .unless(before.isRightBelow)(row)
          .flatMap(read)
          .fold(before.copy(isRightBelow = false))(head =>
            Found(before.heads :+ head, isRightBelow = true)
          )
      }
      .heads

  private final case class Found(heads: Vector[BudgetHead], isRightBelow: Boolean)

  private def isHead(head: BudgetHead): Boolean =
    val sums = head.of(Total, Budgeted)
    val isReport = head.of(Budgeted).nonEmpty && head.of(Spent).nonEmpty
    val isPlan = sums.nonEmpty && head.of(Number, Name, Type, Details, Units, Price).nonEmpty
    (isReport || isPlan) && !hasFigure(head)

  private def hasFigure(head: BudgetHead): Boolean = head.headings
    .filter(_.at <= head.edge)
    .exists(of => CellAmount.read(of.text, None).isDefined)

  /** The heading of the sums, for the heads that lack it: only where all others have one alone, in
    * one column and of one currency.
    */
  private def lent(heads: Vector[BudgetHead]): Option[Heading] =
    val sums = heads.map(_.of(Total, Budgeted, Spent))
    val all = sums.flatten
    val isOne = sums.forall(_.sizeIs == 1) && all.map(_.at).distinct.sizeIs == 1 &&
      all.flatMap(_.currency).distinct.sizeIs <= 1
    all.find(_.currency.isDefined).orElse(all.headOption).filter(_ => isOne)

  /** A row that has two headings or more, all in their places in another head, and nothing where
    * this one has its sums.
    */
  private def borrowed(
      head: BudgetHead,
      sums: Heading,
      whole: Vector[BudgetHead]
  ): Option[BudgetHead] =
    def isIn(other: BudgetHead): Boolean =
      val roles = other.headings.map(of => of.at -> of.role).toMap
      head.headings.forall(of => of.role.isDefined && roles.get(of.at).contains(of.role))
    Option
      .when(head.headings.sizeIs > 1 && !head.headings.exists(_.at == sums.at))(head)
      .filter(_.of(Name, Details, Type).nonEmpty)
      .flatMap(_ => whole.filter(isIn).minByOption(other => (other.row - head.row).abs))
      .map(lender => BudgetHead(head.row, (head.headings :+ sums).sortBy(_.at), Some(lender.row)))

  /** Without the lists to choose from that stand right of a table under a heading which the table
    * has too.
    */
  private def withoutLists(headings: Vector[Heading]): Vector[Heading] =
    val sums = headings.filter(_.role.exists(Sums)).map(_.at)
    val lists = headings.filter(of =>
      of.role.exists(Texts) && sums.nonEmpty && sums.forall(_ < of.at) &&
        headings.exists(other => other.at < of.at && other.role == of.role)
    )
    lists.map(_.at).minOption.fold(headings)(first => headings.filter(_.at < first))

  private val Sums: Set[ColumnRole] = Set(Total, Budgeted, Spent)

  private val Texts: Set[ColumnRole] = Set(Number, Name, Type, Details, Unit)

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

  private val Local = """(?i)\blocal\b""".r

  def isLocal(text: String): Boolean = Local.findFirstIn(text).isDefined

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
