package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.{Money, Tally}
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.ProblemView
import upickle.default.ReadWriter

import BudgetJson.given

/** A line of a fund by its key; the `year` is `None` for a fund that is not looked at by year. */
final case class LineAtView(fund: String, year: Option[Int], key: String) derives ReadWriter

object LineAtView:
  private[ui] def of(line: LineAt): LineAtView =
    LineAtView(line.fund, line.year, line.key.value)

/** What a person chose for a payment, or for a `part` of it, as [[PaymentsRequest]] has it: without
  * a `part` it is the whole payment. It has a line, or `noGrant`, or neither: then it is where its
  * table has it.
  */
final case class ChosenPartView(
    fund: Option[String],
    year: Option[Int],
    key: Option[String],
    noGrant: Boolean,
    category: Option[String],
    part: Option[BigDecimal]
) derives ReadWriter

object ChosenPartView:
  private[ui] def of(choice: PaymentChoice): Vector[ChosenPartView] =
    choice.parts.map(part =>
      ChosenPartView(
        part.line.map(_.fund),
        part.line.flatMap(_.year),
        part.line.map(_.key.value),
        part.on == PutOn.NoGrant,
        part.category.map(_.value),
        Option.when(choice.parts.sizeIs > 1)(part.amount)
      )
    )

/** Where a payment, or a part of one, with its `category`, stands now: on a `line`, or not from a
  * grant, or not counted for a `reason`, the id of an [[UnusedReason]], of which `needsLine` tells
  * whether a line is what is wanting. `named` is the line that a person or the table names, also
  * where the payment is not counted there.
  */
final case class PlacedPartView(
    amount: Option[BigDecimal],
    category: Option[String],
    line: Option[LineAtView],
    named: Option[LineAtView],
    noGrant: Boolean,
    reason: Option[String],
    needsLine: Boolean
) derives ReadWriter

object PlacedPartView:
  private[ui] def of(part: PlacedPart): PlacedPartView =
    val none = PlacedPartView(
      part.money.map(_.amount),
      part.category.map(_.value),
      None,
      part.named.map(LineAtView.of),
      noGrant = false,
      None,
      needsLine = false
    )
    part.place match
      case PaymentPlace.On(line)        => none.copy(line = Some(LineAtView.of(line)))
      case PaymentPlace.OfNoGrant       => none.copy(noGrant = true)
      case PaymentPlace.NotCounted(why) =>
        none.copy(reason = Some(why.id), needsLine = why.needsLine)

/** A row of another table that is the same payment. */
final case class PaymentRowView(table: String, row: Int, written: String) derives ReadWriter

/** A payment with whom it was paid to and for what: the `row` of a `table`. The `day`, the
  * `amount`, the `currency`, the `document` and which it is, the `nth` `of` the equal ones, name it
  * in a [[PaymentsRequest]]; `nth` and `of` are `None` where its day or its money is not known, so
  * that nobody can choose. `written` is how the table names its line, and `others` are the rows of
  * other tables that are the same payment, which is counted once; `maybeIn` are tables that may
  * have it too, where it is counted again. `choice` is what a person chose. `suggested` lines and
  * `suggestedCategories` count nothing until a person takes one. Where nobody can choose, it
  * `lacks` what has to be told first, by the ids of [[PaymentLack]].
  */
final case class PaymentView(
    table: String,
    row: Int,
    day: Option[LocalDate],
    amount: Option[BigDecimal],
    currency: Option[String],
    document: String,
    nth: Option[Int],
    of: Option[Int],
    payee: String,
    purpose: String,
    written: String,
    others: Vector[PaymentRowView],
    maybeIn: Vector[String],
    parts: Vector[PlacedPartView],
    choice: Option[Vector[ChosenPartView]],
    suggested: Vector[LineAtView],
    suggestedCategories: Vector[String],
    lacks: Vector[String]
) derives ReadWriter

object PaymentView:
  private[ui] def of(payment: Payment): PaymentView = PaymentView(
    payment.table,
    payment.at,
    payment.day,
    payment.money.map(_.amount),
    payment.money.map(_.currency),
    payment.document,
    payment.paid.map(_.nth.at),
    payment.paid.map(_.nth.of),
    payment.words.payee,
    payment.words.purpose,
    payment.written,
    payment.others.map(of => PaymentRowView(of.table, of.at, of.written)),
    payment.maybeIn,
    payment.parts.map(PlacedPartView.of),
    payment.choice.map(ChosenPartView.of),
    payment.suggested.map(LineAtView.of),
    payment.suggestedCategories.map(_.value),
    payment.lacks.map(_.id)
  )

/** A choice that counts nowhere, since its payment is in no table or has another number of equal
  * ones now. It can be taken back.
  */
final case class UnusedChoiceView(
    day: LocalDate,
    amount: BigDecimal,
    currency: String,
    document: String,
    nth: Int,
    of: Int,
    choice: Vector[ChosenPartView]
) derives ReadWriter

object UnusedChoiceView:
  private[ui] def of(choice: PaymentChoice): UnusedChoiceView =
    val id = choice.payment.id
    val nth = choice.payment.nth
    UnusedChoiceView(
      id.day,
      id.amount,
      id.currency,
      id.document,
      nth.at,
      nth.of,
      ChosenPartView.of(choice)
    )

/** A table of which the payments are, and the `problem` for which it gave none, or for which they
  * are told without whom they were paid to.
  */
final case class PaymentTableView(name: String, problem: Option[ExpenseProblemView])
    derives ReadWriter

/** The single payments with a day in a year, on a line of it, or among those that its numbers tell
  * as not counted, the newest first and those without a day last. This is the one answer that tells
  * whom somebody paid, and for what.
  *
  * @param version
  *   that of the file of the choices, empty without one, which a save gives back
  * @param canSave
  *   as in the [[BudgetAnswer]]
  * @param problems
  *   those of the budget's files; without them no payment is told
  * @param unused
  *   the choices of the year that count nowhere
  */
final case class PaymentsAnswer(
    year: Int,
    version: String,
    canSave: Boolean,
    problems: Vector[ProblemView],
    tables: Vector[PaymentTableView],
    payments: Vector[PaymentView],
    unused: Vector[UnusedChoiceView]
) derives ReadWriter

/** What payments that a person looks at come to, each currency by itself, apart from what was
  * `received`.
  */
final case class PaidSumsView(paid: TallyView, received: TallyView) derives ReadWriter

object PaidSumsView:
  private[ui] def of(payments: Vector[NumberedPayment]): PaidSumsView =
    val (received, paid) =
      payments.map(of => Money(of.id.amount, of.id.currency)).partition(_.amount.signum < 0)
    PaidSumsView(
      TallyView.of(Tally.of(paid.map(Some(_)))),
      TallyView.of(Tally.of(received.map(of => Some(of.copy(amount = -of.amount)))))
    )

/** Money of a year that a person said was not paid from a grant, apart from what was `received`. */
final case class NoGrantView(paid: TallyView, received: TallyView) derives ReadWriter

/** What the budget tells of the choices for payments, by sums and numbers alone: the `version` of
  * their file, what was not from a grant in the year, and how many choices of all years count
  * nowhere: those `withoutPayment` in any table, those of which an `otherNumber` of equal payments
  * is there now, and those whose line is `gone`.
  */
final case class PaymentSumsView(
    version: String,
    noGrant: Option[NoGrantView],
    withoutPayment: Int,
    otherNumber: Int,
    gone: Int
) derives ReadWriter

object PaymentSumsView:
  private[ui] def of(version: String, year: Int, placed: PlacedExpenses): PaymentSumsView =
    PaymentSumsView(
      version,
      placed.ofNoGrant
        .find(_.year == year)
        .map(of => NoGrantView(TallyView.of(of.paid), TallyView.of(of.received))),
      placed.choices.withoutPayment,
      placed.choices.otherNumber,
      placed.choices.gone
    )
