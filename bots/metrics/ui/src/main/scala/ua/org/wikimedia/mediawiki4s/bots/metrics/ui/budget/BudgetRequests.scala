package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.{Nth, NumberedPayment, PaymentId}
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.{HeadRow, Separator}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.InputFile
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PlainNumber
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Labels
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.Api

/** Where a workbook is to be read. */
enum BudgetFrom:

  /** A file of the project's folder by its name. */
  case File(name: String)

  /** A public spreadsheet. */
  case Address(url: String)

/** Asks to read a workbook as the sums that it `fills` of a `fund`, by its id, or of a new one for
  * `None`. `sheet` names one of its sheets, and `fundInSheet` one of that sheet's funds.
  */
final case class BudgetReadRequest(
    from: BudgetFrom,
    sheet: Option[String],
    year: Int,
    fund: Option[String],
    fundInSheet: Option[String],
    fills: Fills
)

/** A fund as a person gives it. */
final case class FundAsked(
    name: String,
    currency: String,
    first: LocalDate,
    last: LocalDate,
    byYear: Boolean
)

/** Asks to keep the reading of an id, in the new `fund` where it is of one. */
final case class BudgetKeepRequest(read: String, fund: Option[FundAsked])

/** Says what a line pays for and which activity it is of, and gives it a note. `year` is the one
  * that is shown, also for a fund that is not looked at by year.
  */
final case class BudgetLineRequest(
    version: String,
    year: Int,
    of: LineOf,
    activity: Option[String],
    note: Option[String]
)

/** Puts `funds` in place of the project's, each with its id, or without one when it is new. */
final case class BudgetFundsRequest(
    version: String,
    year: Int,
    funds: Vector[(Option[String], FundAsked)]
)

/** A finding of a budget as the page names it: by its key and its two sums. */
final case class BudgetFindingRef(key: String, sum: BigDecimal, other: BigDecimal)

/** Asks to explain `findings`, all with one reason; an empty reason takes that back. */
final case class BudgetExplainRequest(
    version: String,
    year: Int,
    findings: Vector[BudgetFindingRef],
    reason: String
)

/** Asks for the columns of a table: of a `file` of the folder, and of a workbook's `sheet`. `head`
  * and `separator` are what a person says of it.
  */
final case class ExpenseHeadingsRequest(
    file: String,
    sheet: Option[String],
    head: Option[HeadRow],
    separator: Option[Separator]
)

/** Puts `tables` in place of those chosen, whose own `version` it is. */
final case class ExpenseTablesRequest(
    version: String,
    year: Int,
    tables: Vector[ExpenseTableAsked]
)

/** Pairs what the accounting writes with lines of a `fund` by their keys, `None` to take a pair
  * back. The other pairs stay.
  */
final case class LinePairsRequest(
    version: String,
    year: Int,
    fund: String,
    pairs: Vector[(String, Option[String])]
)

/** Puts `rates` in place of all of the project's. */
final case class RatesRequest(version: String, year: Int, rates: Vector[Rates.Typed])

/** A move as a person gives it; the `amount` is read by the budget's `Move.amount`. */
final case class MoveAsked(
    fund: String,
    date: LocalDate,
    from: String,
    to: String,
    amount: String,
    reason: String
)

/** Adds a move of money, in the budget of the `year` that is shown. */
final case class MoveRequest(version: String, year: Int, move: MoveAsked)

/** Takes back the `move` that is `at` this place of the file, the first being 0. */
final case class MoveRemoval(version: String, year: Int, at: Int, move: MoveAsked)

/** A line of the budget as a person names it. */
final case class LineAsked(fund: String, year: Option[Int], key: String)

/** Puts a `part` of a payment on a `line`, or says that it is not from a grant (`isOfNoGrant`), or
  * leaves it where its table has it, and says its `category`. Without a `part` it is the whole
  * payment.
  */
final case class PaymentPartAsked(
    line: Option[LineAsked],
    isOfNoGrant: Boolean,
    category: Option[CategoryKey],
    part: Option[BigDecimal]
)

/** What a person chose for each of these payments, in place of what was chosen before; no part
  * takes that back. The other choices stay. `version` is that of the file of the choices. Where the
  * project has no categories and one is chosen, the list offered in the language `offered` becomes
  * the project's.
  */
final case class PaymentsRequest(
    version: String,
    year: Int,
    offered: Option[String],
    payments: Vector[(NumberedPayment, Vector[PaymentPartAsked])]
)

/** Puts `categories` in place of the project's, each with its key, or without one when it is new.
  * One that goes stands among those `removed` with the number of its payments, where it has any.
  * `version` is that of the file of the categories.
  */
final case class CategoriesRequest(
    version: String,
    year: Int,
    categories: Vector[(Option[CategoryKey], String)],
    removed: Vector[(CategoryKey, Int)]
)

/** The bodies of the budget's requests; `None` for one that is not what is asked. */
private[ui] object BudgetRequests:
  import Api.{parsed, unlessNull}

  private val YearKey = "year"
  private val VersionKey = "version"
  private val FileKey = "file"
  private val AddressKey = "address"
  private val FundKey = "fund"
  private val ProgrammesKey = "programmes"
  private val DirectionKey = "direction"
  private val KeyKey = "key"
  private val PaymentsKey = "payments"

  /** By what a payment is named. */
  private val NameKeys = Vector("day", "amount", "currency", "document", "nth", "of")

  def read(body: Vector[Byte]): Option[BudgetReadRequest] = parsed(body) { json =>
    val from = (text(json, FileKey), text(json, AddressKey)) match
      case (Some(name), None) => BudgetFrom.File(name)
      case (None, Some(url))  => BudgetFrom.Address(url)
      case _                  => refused("a workbook is a file or an address")
    BudgetReadRequest(
      from,
      text(json, "sheet"),
      year(json),
      unlessNull(json(FundKey))(_.str),
      text(json, "fundInSheet"),
      FillsView.read(json("fills").str).getOrElse(refused("a workbook fills one sort of sums"))
    )
  }

  def yearAsked(body: Vector[Byte]): Option[Int] = parsed(body)(year)

  def keep(body: Vector[Byte]): Option[BudgetKeepRequest] =
    parsed(body)(json => BudgetKeepRequest(json("read").str, under(json, FundKey).map(fund)))

  /** One of `programmes`, which may be empty, and `direction`. */
  def line(body: Vector[Byte]): Option[BudgetLineRequest] = parsed(body) { json =>
    val of = (under(json, ProgrammesKey), under(json, DirectionKey)) match
      case (Some(ids), None) =>
        val all = ids.arr.map(_.str).toVector.distinct
        if all.isEmpty then LineOf.Nothing else LineOf.Programmes(all)
      case (None, Some(id)) => LineOf.Direction(id.str)
      case _                => refused("a line is of programmes or of a direction")
    BudgetLineRequest(
      json(VersionKey).str,
      year(json),
      of,
      unlessNull(json("activity"))(_.str),
      unlessNull(json("note"))(_.str)
    )
  }

  def funds(body: Vector[Byte]): Option[BudgetFundsRequest] = parsed(body)(json =>
    BudgetFundsRequest(
      json(VersionKey).str,
      year(json),
      json("funds").arr.toVector.map(one => unlessNull(one("id"))(_.str) -> fund(one))
    )
  )

  /** None that names no finding. */
  def explain(body: Vector[Byte]): Option[BudgetExplainRequest] = parsed(body)(json =>
    BudgetExplainRequest(
      json(VersionKey).str,
      year(json),
      json("findings").arr.toVector.map(one =>
        BudgetFindingRef(one("key").str, sum(one("sum")), sum(one("other")))
      ),
      json("reason").str
    )
  ).filter(_.findings.nonEmpty)

  def headings(body: Vector[Byte]): Option[ExpenseHeadingsRequest] = parsed(body)(json =>
    ExpenseHeadingsRequest(
      json(FileKey).str,
      text(json, "sheet"),
      ColumnsView.headOf(under(json, "head").map(rowOf)),
      ColumnsView
        .separatorOf(text(json, "separator"))
        .getOrElse(refused("no such separator"))
    )
  )

  def tables(body: Vector[Byte]): Option[ExpenseTablesRequest] = parsed(body) { json =>
    val tables = upickle.default.read[Vector[ExpenseTableAsked]](json("tables"))
    if tables.exists(_.columns.columns.isEmpty) then refused("a word is not known")
    ExpenseTablesRequest(json(VersionKey).str, year(json), tables)
  }

  def pairs(body: Vector[Byte]): Option[LinePairsRequest] = parsed(body)(json =>
    LinePairsRequest(
      json(VersionKey).str,
      year(json),
      json(FundKey).str,
      json("pairs").arr.toVector.map(one => one("written").str -> unlessNull(one("key"))(_.str))
    )
  ).filter(_.pairs.nonEmpty)

  def rates(body: Vector[Byte]): Option[RatesRequest] = parsed(body)(json =>
    RatesRequest(
      json(VersionKey).str,
      year(json),
      json("rates").arr.toVector.map(one =>
        Rates.Typed(one("currency").str, one("local").str, one("period").str, one("rate").str)
      )
    )
  )

  def move(body: Vector[Byte]): Option[MoveRequest] =
    parsed(body)(json => MoveRequest(json(VersionKey).str, year(json), moveOf(json)))

  def removal(body: Vector[Byte]): Option[MoveRemoval] = parsed(body)(json =>
    MoveRemoval(json(VersionKey).str, year(json), whole(json("at")), moveOf(json))
  )

  /** It has no place for whom somebody paid, and is none with a field more than it has: so nothing
    * of a person comes here from a page that reads the statement by itself.
    */
  def payments(body: Vector[Byte]): Option[PaymentsRequest] = parsed(body) { json =>
    exactly(json, VersionKey, YearKey, "offered", PaymentsKey)
    PaymentsRequest(
      json(VersionKey).str,
      year(json),
      unlessNull(json("offered"))(languageOf),
      json(PaymentsKey).arr.toVector.map(paymentOf)
    )
  }.filter(_.payments.nonEmpty)

  /** Payments whose sum is asked for; none that has another field. */
  def paymentsToSum(body: Vector[Byte]): Option[Vector[NumberedPayment]] = parsed(body) { json =>
    exactly(json, PaymentsKey)
    json(PaymentsKey).arr.toVector.map { one =>
      exactly(one, NameKeys*)
      nameOf(one)
    }
  }.filter(_.nonEmpty)

  def categories(body: Vector[Byte]): Option[CategoriesRequest] = parsed(body) { json =>
    exactly(json, VersionKey, YearKey, "categories", "removed")
    CategoriesRequest(
      json(VersionKey).str,
      year(json),
      json("categories").arr.toVector.map { one =>
        exactly(one, KeyKey, "name")
        unlessNull(one(KeyKey))(categoryOf) -> one("name").str
      },
      json("removed").arr.toVector.map { one =>
        exactly(one, KeyKey, PaymentsKey)
        categoryOf(one(KeyKey)) -> whole(one(PaymentsKey))
      }
    )
  }

  private def languageOf(json: ujson.Value): String =
    Some(json.str).filter(Labels.Languages.contains).getOrElse(refused("no such language"))

  private def categoryOf(json: ujson.Value): CategoryKey =
    CategoryKey.read(json.str).getOrElse(refused("a category is a key"))

  private def paymentOf(json: ujson.Value): (NumberedPayment, Vector[PaymentPartAsked]) =
    exactly(json, NameKeys :+ "parts"*)
    nameOf(json) -> json("parts").arr.toVector.map(partOf)

  private def nameOf(json: ujson.Value): NumberedPayment =
    val currency = json("currency").str
    val nth = Nth(whole(json("nth")), whole(json("of")))
    if !Fund.Currency.matches(currency) then refused("a currency is a code")
    if nth.at < 1 || nth.at > nth.of then refused("a payment is one of the equal ones")
    val id = PaymentId.of(
      LocalDate.parse(json("day").str),
      Money(sum(json("amount")), currency),
      json("document").str
    )
    NumberedPayment(id, nth)

  private def partOf(json: ujson.Value): PaymentPartAsked =
    exactly(json, FundKey, YearKey, KeyKey, "noGrant", "category", "part")
    val year = unlessNull(json(YearKey))(_ => this.year(json))
    val line = (unlessNull(json(FundKey))(_.str), year, unlessNull(json(KeyKey))(_.str)) match
      case (Some(fund), _, Some(key)) => Some(LineAsked(fund, year, key))
      case (None, None, None)         => None
      case _                          => refused("a line has a fund and a key")
    val isOfNoGrant = json("noGrant").bool
    if isOfNoGrant && line.isDefined then refused("a payment not from a grant has no line")
    PaymentPartAsked(
      line,
      isOfNoGrant,
      unlessNull(json("category"))(categoryOf),
      unlessNull(json("part"))(sum)
    )

  /** Refuses an object with other fields than `keys`. */
  private def exactly(json: ujson.Value, keys: String*): Unit =
    if json.obj.keySet != keys.toSet then refused("it has other fields")

  private def moveOf(json: ujson.Value): MoveAsked = MoveAsked(
    json(FundKey).str,
    LocalDate.parse(json("date").str),
    json("from").str,
    json("to").str,
    json("amount").str,
    json("reason").str
  )

  /** A sum as the bot gave it. */
  private def sum(json: ujson.Value): BigDecimal =
    PlainNumber.read(json.str).getOrElse(refused("it is a sum"))

  private def rowOf(json: ujson.Value): Int =
    val row = whole(json)
    if row < ColumnsView.NoHead then refused("a row has a number") else row

  private def whole(json: ujson.Value): Int =
    val number = json.num
    if number.isValidInt then number.toInt else refused("it is a whole number")

  private def fund(json: ujson.Value): FundAsked = FundAsked(
    json("name").str,
    json("currency").str,
    LocalDate.parse(json("first").str),
    LocalDate.parse(json("last").str),
    json("byYear").bool
  )

  /** One of four digits, as in an address. */
  private def year(json: ujson.Value): Int =
    val year = Api.year(json, YearKey)
    if InputFile.FourDigits.matches(year.toString) then year else refused("a year has four digits")

  /** What stands under a key that may be left out. */
  private def under(json: ujson.Value, key: String): Option[ujson.Value] =
    json.obj.get(key).filterNot(_.isNull)

  private def text(json: ujson.Value, key: String): Option[String] = under(json, key).map(_.str)

  private def refused(why: String): Nothing = throw IllegalArgumentException(why)
