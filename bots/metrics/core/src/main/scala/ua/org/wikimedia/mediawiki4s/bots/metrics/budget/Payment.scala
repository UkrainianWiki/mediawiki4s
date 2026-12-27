package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** Where a payment, or a part of one, stands. */
enum PaymentPlace:
  case On(line: LineAt)
  case NotCounted(why: UnusedReason)

  /** A person said that it was not paid from a grant. */
  case OfNoGrant

/** A part of a payment, or all of it, with its `money` where that is known. */
final case class PlacedPart(place: PaymentPlace, money: Option[Money]) extends Unshown

/** A payment as a person sees it who puts it on a line: the row `at` this number of a `table`, with
  * its `words`. `paid` is how a choice names it, `None` where its day or its money is not known, so
  * that nobody can choose, and `document` the number of its document. `written` is how the table
  * names its line, and `suggested` are lines on which nothing counts until a person takes one: only
  * of a payment that is on none.
  */
final case class Payment(
    table: String,
    at: Int,
    day: Option[LocalDate],
    money: Option[Money],
    paid: Option[NumberedPayment],
    document: String,
    words: PaymentWords,
    written: String,
    parts: Vector[PlacedPart],
    choice: Option[PaymentChoice],
    suggested: Vector[LineAt]
) extends Unshown:

  /** Whether it is shown with a `year`: that of its day or of a line that it is on. One without a
    * day may be of any.
    */
  def isIn(year: Int): Boolean =
    val ofLines = parts.map(_.place).collect { case PaymentPlace.On(line) => line.year }.flatten
    day.forall(_.getYear == year) || ofLines.contains(year)

/** Suggests lines by the payments that a person put on one, each with its row. */
private[budget] final class PaymentSuggestions(chosen: Vector[(ExpenseRow, PaymentChoice)]):

  import PaymentSuggestions.*

  private val byPayee: Map[Payee, Vector[LineAt]] =
    val whole = for
      (row, choice) <- chosen
      payee <- payeeOf(row.words)
      if choice.parts.sizeIs == 1
      line <- choice.parts.headOption
    yield (payee, choice.payment.id.day, line.line)
    whole.groupBy((payee, _, _) => payee).map { (payee, same) =>
      payee -> same
        .sortBy((_, day, _) => day)
        .takeRight(Latest)
        .reverse
        .flatMap((_, _, line) => line)
        .distinct
    }

  /** The lines of the latest payments to the payee of the `row`, that of the last one first. */
  def of(row: ExpenseRow): Vector[LineAt] =
    payeeOf(row.words).flatMap(byPayee.get).getOrElse(Vector.empty)

private[budget] object PaymentSuggestions:

  /** How many of a payee's payments are looked at: where they are on two lines, both are offered.
    */
  private val Latest = 3

  /** By the tax number, or else by the name. */
  private enum Payee:
    case Numbered(tax: String)
    case Named(name: String)

  /** What a bank writes for somebody without a number: `0000000000`. */
  private val NoNumber = """([0-9])\1*""".r

  private def payeeOf(words: PaymentWords): Option[Payee] =
    val tax = words.taxNumber.trim
    val name = PublishedText.name(words.payee)
    if tax.nonEmpty && !NoNumber.matches(tax) then Some(Payee.Numbered(tax))
    else Option.when(name.nonEmpty)(Payee.Named(name))
