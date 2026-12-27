package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFile
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.{Fills, LineOf}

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
        BudgetFindingRef(one("key").str, BigDecimal(one("sum").str), BigDecimal(one("other").str))
      ),
      json("reason").str
    )
  ).filter(_.findings.nonEmpty)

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
