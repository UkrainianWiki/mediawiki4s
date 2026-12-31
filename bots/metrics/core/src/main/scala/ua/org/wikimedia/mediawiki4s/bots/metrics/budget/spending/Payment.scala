package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.PaymentWords
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.{Budget, Category, CategoryKey, Money}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** Where a payment, or a part of one, stands. */
enum PaymentPlace:
  case On(line: LineAt)
  case NotCounted(why: UnusedReason)

  /** A person said that it was not paid from a grant. */
  case OfNoGrant

/** A part of a payment, or all of it, with its `money` where that is known. The `fund` and the
  * budget `year` are as those of an [[Unused]]. `named` is the line that a person or its table
  * names for it, also where it is not counted there for want of something else, as a rate.
  */
final case class PlacedPart(
    place: PaymentPlace,
    named: Option[LineAt],
    category: Option[CategoryKey],
    money: Option[Money],
    fund: Option[String],
    year: Option[Int]
) extends Unshown:

  def isNotCounted: Boolean = place match
    case PaymentPlace.NotCounted(_) => true
    case _                          => false

/** Where a payment stands again: `at` this number of another `table`, which names its line so. */
final case class PaymentRow(table: String, at: Int, written: String) extends Unshown

/** What a person cannot choose for a payment without. The `id` is what an answer has. */
enum PaymentLack(val id: String):
  case Day extends PaymentLack("day")
  case Amount extends PaymentLack("amount")
  case Currency extends PaymentLack("currency")

/** A payment as a person sees it who puts it on a line: the row `at` this number of a `table`, with
  * its `words`. `paid` is how a choice names it, `None` where its day or its money is not known, so
  * that nobody can choose, and `document` the number of its document. `written` is how the table
  * names its line, and `others` are the rows of other tables that are the same payment. On a
  * `suggested` line nothing counts until a person takes it, and there is one only for a payment
  * that is on none; so it is with the `suggestedCategories` of one that has none. It `lacks`
  * something exactly where it has no `paid`. `maybeIn` are the other tables that may have it too,
  * which is not known, so that it is counted in each.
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
    others: Vector[PaymentRow],
    maybeIn: Vector[String],
    parts: Vector[PlacedPart],
    choice: Option[PaymentChoice],
    suggested: Vector[LineAt],
    suggestedCategories: Vector[CategoryKey],
    lacks: Vector[PaymentLack]
) extends Unshown:

  /** Whether it is shown with a `year`: that of its day or of a line that a person put it on, or
    * one whose numbers tell that it is not counted. One without a day may be of any.
    */
  def isIn(year: Int, budget: Budget): Boolean =
    day.forall(_.getYear == year) || parts.exists(part =>
      part.year.contains(year) || part.isNotCounted &&
        Unused.isToldIn(year, budget, part.fund, part.year)
    )

/** Suggests lines, and `known` categories, by what a person chose for payments, each with its
  * words.
  */
private[budget] final class PaymentSuggestions(
    chosen: Vector[(PaymentWords, PaymentChoice)],
    known: Vector[Category]
):

  import PaymentSuggestions.*

  /** What the latest payments to each payee were put on, or not from a grant. */
  private val linesOf: Map[Payee, Vector[LineAt]] =
    latest(part => Option.when(part.on != PutOn.AsWritten)(part.line)).view
      .mapValues(_.flatten.distinct)
      .toMap

  private val categoriesOf: Map[Payee, Vector[CategoryKey]] =
    val keys = known.map(_.key).toSet
    latest(_.category).view.mapValues(_.distinct.filter(keys)).toMap

  /** What `of` gives of the latest whole payments to each payee, that of the last one first. */
  private def latest[A](of: PaymentPart => Option[A]): Map[Payee, Vector[A]] =
    val whole = for
      (words, choice) <- chosen
      payee <- payeeOf(words)
      if choice.parts.sizeIs == 1
      told <- choice.parts.headOption.flatMap(of)
    yield (payee, choice.payment, told)
    whole.groupBy((payee, _, _) => payee).map { (payee, same) =>
      payee -> same
        .distinctBy((_, payment, _) => payment)
        .sortBy((_, payment, _) => payment.id.day)
        .takeRight(Latest)
        .reverse
        .map((_, _, told) => told)
    }

  /** The lines of the latest payments to the payee, that of the last one first. */
  def lines(words: PaymentWords): Vector[LineAt] = of(words, linesOf)

  /** Their categories. */
  def categories(words: PaymentWords): Vector[CategoryKey] = of(words, categoriesOf)

  private def of[A](words: PaymentWords, all: Map[Payee, Vector[A]]): Vector[A] =
    payeeOf(words).flatMap(all.get).getOrElse(Vector.empty)

private[budget] object PaymentSuggestions:

  /** How many of a payee's payments are looked at, each once in however many tables: where they are
    * on two lines, both are offered.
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
