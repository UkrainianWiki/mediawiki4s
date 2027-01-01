package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.file.Path
import java.time.LocalDate
import java.time.format.DateTimeParseException

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Affiliate, Checked, InputFile, Register}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.KeptCell
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, ReadError, Record, Tsv}

/** The tables of the files of a [[Budget]]. */
private[budget] object KeptBudget:

  import InputFile.{FourDigits, cell, filled, problem}

  private val IdColumn = "id"
  private val NameColumn = "name"
  val CurrencyColumn: String = "currency"
  private val FirstColumn = "first_day"
  private val LastColumn = "last_day"
  private val ByYearColumn = "by_year"
  val FundColumn: String = "fund"
  val YearColumn: String = "year"
  val KeyColumn: String = "key"
  private val UnderColumn = "under"
  private val NumberColumn = "number"
  private val RequestedColumn = "requested"
  private val GrantedColumn = "granted"
  private val ReportedColumn = "reported"
  val ProgrammeColumn: String = "programme"
  private val ActivityColumn = "activity"
  private val NoteColumn = "note"
  private val NameFromColumn = "name_from"
  private val RequestedFromColumn = "requested_from"
  private val GrantedFromColumn = "granted_from"
  private val ReportedFromColumn = "reported_from"
  private val KindColumn = "kind"
  private val WhereColumn = "where"
  private val SheetColumn = "sheet"
  private val ReadOnColumn = "read_on"
  private val FillsColumn = "fills"

  private val OfDirection = "direction:"

  /** Between the programmes of a line. */
  private val Between = ";"

  private val AddressKind = "address"
  private val FileKind = "file"
  private val TypedKind = "typed"

  private val Sorts: Map[String, Fills] = Map(
    RequestedColumn -> Fills.Requested,
    GrantedColumn -> Fills.Granted,
    ReportedColumn -> Fills.Reported
  )

  private val Dollar = '$'

  /** The signs of one currency alone. */
  private val Signs = Map('€' -> "EUR", '£' -> "GBP", '₴' -> "UAH")

  private val WebAddress = """https?://\S+""".r

  def text[R](name: String)(of: R => String): Column[R] =
    Column.text(name)(row => KeptCell.written(of(row)))

  private def optional[R](name: String)(of: R => Option[String]): Column[R] =
    text(name)(of(_).getOrElse(""))

  private val OfFunds = Columns[Fund](
    text(IdColumn)(_.id),
    text(NameColumn)(_.name),
    text(CurrencyColumn)(_.currency),
    text(FirstColumn)(_.first.toString),
    text(LastColumn)(_.last.toString),
    text(ByYearColumn)(fund => if fund.byYear then InputFile.Yes else InputFile.No)
  )

  private val OfLines = Columns[Line](
    text(FundColumn)(_.fund),
    Column.optionalInt(YearColumn)(_.year),
    text(KeyColumn)(_.key.value),
    optional(UnderColumn)(_.under.map(_.value)),
    optional(NumberColumn)(_.number),
    text(NameColumn)(_.name),
    Column.optionalDecimal(RequestedColumn)(_.requested),
    Column.optionalDecimal(GrantedColumn)(_.granted),
    Column.optionalDecimal(ReportedColumn)(_.reported),
    text(ProgrammeColumn)(line => written(line.of)),
    optional(ActivityColumn)(_.activity),
    optional(NoteColumn)(_.note),
    text(NameFromColumn)(_.from.name.value),
    optional(RequestedFromColumn)(_.from.requested.map(_.value)),
    optional(GrantedFromColumn)(_.from.granted.map(_.value)),
    optional(ReportedFromColumn)(_.from.reported.map(_.value))
  )

  private val OfSources = Columns[Source](
    text(IdColumn)(_.id.value),
    text(KindColumn)(source => kind(source.of)),
    text(WhereColumn)(source => where(source.of)),
    optional(SheetColumn)(_.sheet),
    text(ReadOnColumn)(_.readOn.toString),
    optional(FillsColumn)(_.fills.map(sort))
  )

  val FundColumns: Vector[String] = OfFunds.headers
  val LineColumns: Vector[String] = OfLines.headers
  val SourceColumns: Vector[String] = OfSources.headers

  def write(lines: Vector[Line]): String = Tsv.text(OfLines, lines)
  def writeFunds(funds: Vector[Fund]): String = Tsv.text(OfFunds, funds)
  def writeSources(sources: Vector[Source]): String = Tsv.text(OfSources, sources)

  private def written(of: LineOf): String = of match
    case LineOf.Programmes(ids) => ids.mkString(s"$Between ")
    case LineOf.Direction(id)   => OfDirection + id
    case LineOf.Nothing         => ""

  private def sort(of: Fills): String = of match
    case Fills.Requested => RequestedColumn
    case Fills.Granted   => GrantedColumn
    case Fills.Reported  => ReportedColumn

  private def kind(of: SourceOf): String = of match
    case SourceOf.Address(_) => AddressKind
    case SourceOf.File(_)    => FileKind
    case SourceOf.Typed      => TypedKind

  private def where(of: SourceOf): String = of match
    case SourceOf.Address(url) => url
    case SourceOf.File(name)   => name
    case SourceOf.Typed        => ""

  /** What a file of the budget holds: its rows and the problems of those that are none, or nothing
    * where it is not there.
    */
  private type Rows = Checked[Option[InputFile.Kept]]

  /** As [[Budget.of]]. */
  def read(
      held: BudgetFile => Checked[Option[Array[Byte]]],
      affiliate: Affiliate,
      register: Register
  ): Checked[Budget] =
    def rows(file: BudgetFile): Rows = held(file).flatMap {
      case None        => Right(None)
      case Some(bytes) =>
        InputFile
          .kept(Path.of(file.fileName), bytes, file.columns, Vector.empty)
          .map(Some(_))
    }
    val lineRows = rows(BudgetFile.Lines)
    // Without lines, a budget may lack the other files too.
    val hasLines = lineRows.fold(_ => false, _.exists(_.records.nonEmpty))
    def needed(file: BudgetFile): Checked[InputFile.Kept] =
      val name = file.fileName
      rows(file).flatMap(
        _.fold(
          if hasLines then
            Left(
              Vector(
                ReadError(
                  name,
                  None,
                  None,
                  s"$name is not there, and ${BudgetFile.Lines.fileName} needs it"
                )
              )
            )
          else Right(NoRows)
        )(Right(_))
      )
    val fundRows = needed(BudgetFile.Funds)
    val sourceRows = needed(BudgetFile.Sources)
    val funds = fundRows.flatMap(checked(_, fund, givenAgain(IdColumn, "the fund")))
    val sources = sourceRows.flatMap(checked(_, source, givenAgain(IdColumn, "the source")))
    val known = Known(
      fundRows.toOption.map(kept => ids(kept.all)),
      // The years of a fund are looked at also where another row of its file does not read.
      fundRows.fold(_ => Map.empty, _.all.flatMap(fund(_).toOption).map(f => f.id -> f).toMap),
      sourceRows.toOption.map(kept => ids(kept.all)),
      affiliate.programmes.map(_.id).toSet,
      affiliate.directions.map(_.id).toSet,
      register.activities.map(_.id).toSet
    )
    val lines =
      lineRows.flatMap(kept => checked(kept.getOrElse(NoRows), line(_, known), acrossLines))
    (funds, lines, sources) match
      case (Right(of), Right(all), Right(from)) => Right(Budget(of, all, from))
      case _ => Left(Vector(funds, lines, sources).flatMap(_.left.getOrElse(Vector.empty)))

  private val NoRows = InputFile.Kept(Vector.empty, Vector.empty, Vector.empty)

  /** What the rows of `lines.tsv` may name; the funds and the sources are `None` where their file
    * does not read, and `byId` has the funds whose rows do.
    */
  private final case class Known(
      funds: Option[Set[String]],
      byId: Map[String, Fund],
      sources: Option[Set[String]],
      programmes: Set[String],
      directions: Set[String],
      activities: Set[String]
  )

  private def ids(records: Vector[Record]): Set[String] =
    records.map(cell(_, IdColumn)).toSet

  /** What the rows of a file hold, or their problems and those found `across` them, where it is
    * given the rows with too many cells too: others may name them.
    */
  def checked[A](
      kept: InputFile.Kept,
      one: Record => Checked[A],
      across: InputFile.Kept => Vector[ReadError]
  ): Checked[Vector[A]] =
    val read = kept.records.map(one)
    val problems = kept.problems ++ read.flatMap(_.left.getOrElse(Vector.empty)) ++
      across(kept)
    Either.cond(problems.isEmpty, read.flatMap(_.toOption), problems.sortBy(_.line))

  private def givenAgain(column: String, what: String)(kept: InputFile.Kept): Vector[ReadError] =
    againIn(column, what, kept.records)

  private def againIn(column: String, what: String, rows: Vector[Record]): Vector[ReadError] =
    for
      same <- rows.filter(cell(_, column).nonEmpty).groupBy(cell(_, column)).values.toVector
      later <- same.drop(1)
    yield problem(later, column, s"$what is given on line ${same.head.line.toString} too")

  private def fund(record: Record): Checked[Fund] =
    val id = filled(record, IdColumn)
    val name = filled(record, NameColumn)
    val currency = filled(record, CurrencyColumn).filterOrElse(
      Fund.Currency.matches,
      problem(record, CurrencyColumn, "currency is a code of three capital letters, as in USD")
    )
    val first = date(record, FirstColumn)
    val last = date(record, LastColumn).filterOrElse(
      day => first.forall(!day.isBefore(_)),
      problem(record, LastColumn, s"$LastColumn is before $FirstColumn")
    )
    val byYear = cell(record, ByYearColumn) match
      case InputFile.Yes     => Right(true)
      case "" | InputFile.No => Right(false)
      case _                 =>
        val words = s"${InputFile.Yes}, ${InputFile.No}"
        Left(problem(record, ByYearColumn, s"$ByYearColumn is $words or empty"))
    (id, name, currency, first, last, byYear) match
      case (Right(of), Right(shown), Right(code), Right(from), Right(to), Right(years)) =>
        Right(Fund(of, shown, code, from, to, years))
      case _ => Left(Vector(id, name, currency, first, last, byYear).flatMap(_.left.toOption))

  /** The problem of a row whose fund is not one of the budget's. */
  private def notFund(record: Record): ReadError =
    problem(record, FundColumn, s"fund is not a fund of ${BudgetFile.Funds.fileName}")

  /** The fund of `budget` that a row of another file names. */
  def fundOf(record: Record, budget: Budget): Either[ReadError, Fund] =
    filled(record, FundColumn).flatMap(id => budget.funds.find(_.id == id).toRight(notFund(record)))

  private def source(record: Record): Checked[Source] =
    val id = filled(record, IdColumn)
    val place = cell(record, WhereColumn)
    val of = cell(record, KindColumn) match
      case AddressKind =>
        Either.cond(
          WebAddress.matches(place),
          SourceOf.Address(place),
          problem(record, WhereColumn, "where is a web address for an address, as in https://…")
        )
      case FileKind  => filled(record, WhereColumn).map(SourceOf.File(_))
      case TypedKind =>
        Either.cond(
          place.isEmpty,
          SourceOf.Typed,
          problem(record, WhereColumn, "what is typed was read nowhere: leave where empty")
        )
      case _ =>
        val words = s"$AddressKind, $FileKind or $TypedKind"
        Left(problem(record, KindColumn, s"$KindColumn is $words"))
    val readOn = date(record, ReadOnColumn)
    val fills = sortOf(record)
    (id, of, readOn, fills) match
      case (Right(name), Right(what), Right(day), Right(sort)) =>
        Right(Source(SourceId(name), what, some(record, SheetColumn), day, sort))
      case _ => Left(Vector(id, of, readOn, fills).flatMap(_.left.toOption))

  /** The sums that a workbook fills; what was typed is of no workbook. */
  private def sortOf(record: Record): Either[ReadError, Option[Fills]] =
    val sort = Sorts.get(cell(record, FillsColumn))
    val isEmpty = cell(record, FillsColumn).isEmpty
    def refused(message: String) = Left(problem(record, FillsColumn, message))
    cell(record, KindColumn) match
      case TypedKind =>
        if isEmpty then Right(None) else refused("what is typed is no workbook: leave fills empty")
      case AddressKind | FileKind if sort.isEmpty =>
        refused(s"$FillsColumn is $RequestedColumn, $GrantedColumn or $ReportedColumn")
      case _ => Right(sort)

  private def line(record: Record, known: Known): Checked[Line] =
    val fund = filled(record, FundColumn).filterOrElse(
      id => known.funds.forall(_.contains(id)),
      notFund(record)
    )
    val ownFund = fund.toOption.flatMap(known.byId.get)
    val currency = ownFund.map(_.currency)
    val year = yearOf(record, ownFund)
    val key = filled(record, KeyColumn).flatMap(keyOf(record, KeyColumn, _))
    val under = some(record, UnderColumn) match
      case None       => Right(None)
      case Some(text) => keyOf(record, UnderColumn, text).map(Some(_))
    val name = filled(record, NameColumn)
    val requested = sum(record, RequestedColumn, RequestedFromColumn, currency, known)
    val granted = sum(record, GrantedColumn, GrantedFromColumn, currency, known)
    val reported = sum(record, ReportedColumn, ReportedFromColumn, currency, known)
    val of = paysFor(record, known)
    val activity = some(record, ActivityColumn) match
      case Some(id) if !known.activities(id) =>
        Left(problem(record, ActivityColumn, "activity is not an activity of the register"))
      case other => Right(other)
    val nameFrom = filled(record, NameFromColumn).flatMap(from(record, NameFromColumn, _, known))
    val read = for
      ofFund <- fund
      ofYear <- year
      ownKey <- key
      above <- under
      shown <- name
      asked <- requested
      allowed <- granted
      told <- reported
      what <- of
      act <- activity
      origin <- nameFrom
    yield Line(
      ofFund,
      ofYear,
      ownKey,
      above,
      some(record, NumberColumn),
      shown,
      asked.amount,
      allowed.amount,
      told.amount,
      what,
      act,
      some(record, NoteColumn),
      Origins(origin, asked.from, allowed.from, told.from)
    )
    read.left.map(_ =>
      Vector(
        fund,
        year,
        key,
        under,
        name,
        requested,
        granted,
        reported,
        of,
        activity,
        nameFrom
      ).flatMap(_.left.toOption)
    )

  /** The year of a line, which goes by its `fund` where that is known. */
  def yearOf(record: Record, fund: Option[Fund]): Either[ReadError, Option[Int]] =
    def refused(message: String) = Left(problem(record, YearColumn, message))
    (some(record, YearColumn), fund) match
      case (Some(text), _) if !FourDigits.matches(text) =>
        refused("year is a year of four digits, as in 2026")
      case (None, Some(of)) if of.byYear => refused("no year, and the fund is looked at by year")
      case (Some(_), Some(of)) if !of.byYear =>
        refused("the fund is not looked at by year: leave year empty")
      case (Some(text), Some(of)) if !of.hasDayIn(text.toInt) =>
        refused("the fund has no day in this year")
      case (text, _) => Right(text.map(_.toInt))

  def keyOf(record: Record, column: String, text: String): Either[ReadError, LineKey] =
    LineKey
      .read(text)
      .toRight(problem(record, column, s"$column is of letters, digits and -, as in prizes-2"))

  /** A sum with its source, neither where it is not known. */
  private final case class Amount(amount: Option[BigDecimal], from: Option[SourceId])

  /** A sum, whose decimals may stand after a comma, with no sign or code but of the fund's
    * `currency`. Its source must be told, since by it the sum is shown to anybody or not.
    */
  private def sum(
      record: Record,
      column: String,
      fromColumn: String,
      currency: Option[String],
      known: Known
  ): Either[ReadError, Amount] = some(record, column) match
    case None                                              => Right(Amount(None, None))
    case Some(text) if currency.exists(isInOther(text, _)) =>
      Left(problem(record, column, s"$column is in another currency than its fund"))
    case Some(text) =>
      for
        amount <- CellAmount
          .read(text, currency)
          .toRight(
            problem(
              record,
              column,
              s"$column is a sum, as in 1234.50; one with three digits after a comma could be " +
                "read in two ways"
            )
          )
        source <- filled(record, fromColumn).flatMap(from(record, fromColumn, _, known))
      yield Amount(Some(amount), Some(source))

  /** Whether a sum has a sign that is not of this `currency`; a dollar is of many. */
  def isInOther(text: String, currency: String): Boolean =
    Signs.exists((sign, of) => text.contains(sign) && of != currency) ||
      text.contains(Dollar) && Signs.values.exists(_ == currency)

  private def from(
      record: Record,
      column: String,
      id: String,
      known: Known
  ): Either[ReadError, SourceId] =
    Either.cond(
      known.sources.forall(_.contains(id)),
      SourceId(id),
      problem(record, column, s"$column is not a source of ${BudgetFile.Sources.fileName}")
    )

  private def paysFor(record: Record, known: Known): Either[ReadError, LineOf] =
    def refused(message: String) = Left(problem(record, ProgrammeColumn, message))
    val text = cell(record, ProgrammeColumn)
    val ids = text.split(Between).toVector.map(_.trim).filter(_.nonEmpty).distinct
    if text.startsWith(OfDirection) then
      val id = text.stripPrefix(OfDirection).trim
      if known.directions(id) then Right(LineOf.Direction(id))
      else refused("programme names a direction that is not one of the directions file")
    else if !ids.forall(known.programmes) then
      refused("programme is not a programme of the programmes file, or several with ; between them")
    else Right(if ids.isEmpty then LineOf.Nothing else LineOf.Programmes(ids))

  /** The lines of one fund and year that cannot stand as they do. */
  private def acrossLines(kept: InputFile.Kept): Vector[ReadError] =
    def place(row: Record) = (cell(row, FundColumn), cell(row, YearColumn))
    val all = kept.all.groupBy(place)
    kept.records
      .groupBy(place)
      .toVector
      .flatMap((of, same) => againIn(KeyColumn, "the key", same) ++ misplaced(same, all(of)))

  /** The problems of `rows`, which may stand under any of `all`. */
  private def misplaced(rows: Vector[Record], all: Vector[Record]): Vector[ReadError] =
    val under = all.map(row => cell(row, KeyColumn) -> cell(row, UnderColumn)).toMap
    @tailrec def isAbove(key: String, at: String, seen: Set[String]): Boolean =
      at == key || !seen(at) && under.contains(at) && isAbove(key, under(at), seen + at)
    def why(key: String, above: String): Option[String] =
      if key == LineKey.Total.value then Some("the total stands under no line")
      else if above == LineKey.Total.value then Some("no line stands under the total")
      else if !under.contains(above) then
        Some("under is not the key of a line of this fund and year")
      else Option.when(isAbove(key, above, Set.empty))("the line stands under itself")
    for
      row <- rows
      above <- some(row, UnderColumn)
      message <- why(cell(row, KeyColumn), above)
    yield problem(row, UnderColumn, message)

  private def some(record: Record, column: String): Option[String] =
    Some(cell(record, column)).filter(_.nonEmpty)

  def date(record: Record, column: String): Either[ReadError, LocalDate] =
    filled(record, column).flatMap(text =>
      try Right(LocalDate.parse(text))
      catch
        case _: DateTimeParseException =>
          Left(problem(record, column, s"$column is not a date, as in 2026-01-31"))
    )
