package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.sheet.SheetView
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.Sheet
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{
  FormProblem,
  NotRead,
  PublishedText,
  Reason
}

/** A line of a budget as a workbook has it. `at` is its row, from 1, and `under` the place of the
  * line that it is a part of, among the fund's `lines` or its `revenues`, from 0. A sum that is not
  * known is `None`, and one of nothing is `0`.
  *
  * Two lines can have one row: a template names an expense type beside the first line of this type.
  * The type is then a line of its own, right before the other, which stands `under` it.
  */
final case class ReadLine(
    at: Int,
    under: Option[Int],
    number: Option[String],
    name: String,
    budgeted: Option[BigDecimal],
    spent: Option[BigDecimal],
    note: Option[String]
)

/** A grant, or an affiliate's own money, as a workbook has it: all sums are in its `currency`, of
  * which one is `rate` of the `local` money. `budgeted` and `spent` are the workbook's own totals.
  */
final case class ReadFund(
    name: String,
    currency: Option[String],
    local: Option[String],
    rate: Option[BigDecimal],
    revenues: Vector[ReadLine],
    lines: Vector[ReadLine],
    budgeted: Option[BigDecimal],
    spent: Option[BigDecimal]
):

  /** Whether it has no sum of what was spent: a report then tells it as its budgeted sums. */
  def hasOneColumn: Boolean = spent.isEmpty && (lines ++ revenues).forall(_.spent.isEmpty)

/** What a workbook gives as a budget: the name of the `sheet` that was read, `notRead` what gave no
  * sum or no line, and `notes` what else is to be known, in English.
  */
final case class BudgetRead(
    sheet: String,
    form: BudgetForm,
    funds: Vector[ReadFund],
    notRead: Vector[NotRead],
    notes: Vector[String]
)

/** A form of a budget, `text` as a person is told of it. */
enum BudgetForm(val text: String):

  /** What is to be spent, by units and prices, or by sums alone. */
  case Plan extends BudgetForm("budget's plan")

  /** What was budgeted beside what was spent. */
  case ExpenseReport extends BudgetForm("report of expenses")

  /** The template of the Wikimedia funds for conferences and small grants, by expense types. */
  case FundTemplate extends BudgetForm("budget by the template of a Wikimedia fund")

/** Reads a budget's workbook. The columns are found by their headings, never by where they stand;
  * what is not certain is told, and never guessed.
  */
object BudgetForms:

  /** The budget of the one sheet that has one. A sheet that another year is named for is left out
    * beside one of the `year`, and one that only repeats the sums of a plan with prices beside that
    * plan; where several are left they are the problem, and a person says which.
    */
  def read(sheets: Vector[Sheet], year: Int): Either[FormProblem, BudgetRead] =
    val views = sheets.map(sheet => Viewed(PublishedText.tab(sheet.name), SheetView.of(sheet)))
    val large = views.filter(_.view.isEmpty).map(of => NotRead(of.name, Reason.LargeSheet))
    val budgets = views.flatMap(_.view).flatMap(BudgetSheet.read(_, year))
    val (others, own) = budgets.partition(sheet => isOfOtherYear(sheet.name, year))
    val ofYear = if own.isEmpty then others else own
    val repeating =
      ofYear.flatMap(sheet => ofYear.find(sheet.repeats).map(whole => Repeating(sheet, whole.name)))
    ofYear.filterNot(sheet => repeating.exists(_.sheet == sheet)) match
      case Vector(one) =>
        val left = (if own.isEmpty then Vector.empty else others).map(sheet =>
          s"${sheet.name}: its name has another year, and it is not read"
        ) ++ repeating.map(of =>
          s"${of.sheet.name}: it repeats the sums of ${of.whole}, and is not read"
        )
        Right(BudgetRead(one.name, one.form, one.funds, large ++ one.notRead, left ++ one.notes))
      case Vector() if large.nonEmpty => Left(FormProblem.TooLarge(large.map(_.place)))
      case Vector() => Left(FormProblem.Unknown(BudgetForm.values.toVector.map(_.text)))
      case several  => Left(FormProblem.Several(several.map(_.name)))

  private final case class Viewed(name: String, view: Option[SheetView])

  private final case class Repeating(sheet: BudgetSheet, whole: String)

  private def isOfOtherYear(name: String, year: Int): Boolean =
    val years = PublishedText.years(name)
    years.nonEmpty && (years.min > year || years.max < year)
