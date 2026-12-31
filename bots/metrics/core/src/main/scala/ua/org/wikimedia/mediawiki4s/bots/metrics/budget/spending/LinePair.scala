package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.{Budget, KeptBudget, LineKey}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.InputFile.{filled, problem}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Checked, InputFile}
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, ReadError, Record, Tsv}

/** A person's word that the accounting means the line of this `key` by what is `written`, in one
  * fund and year.
  */
final case class LinePair(fund: String, year: Option[Int], written: String, key: LineKey)
    extends Unshown

/** The TSV file of the pairs, `expense-lines.tsv` in the budget's folder. A person may edit it. */
object LinePair:

  val FileName: String = "expense-lines.tsv"

  private val WrittenColumn = "written"

  private val Written = Columns[LinePair](
    KeptBudget.text(KeptBudget.FundColumn)(_.fund),
    Column.optionalInt(KeptBudget.YearColumn)(_.year),
    KeptBudget.text(WrittenColumn)(_.written),
    KeptBudget.text(KeptBudget.KeyColumn)(_.key.value)
  )

  /** The columns of the file. */
  val Header: Vector[String] = Written.headers

  /** The file's text. */
  def write(pairs: Vector[LinePair]): String = Tsv.text(Written, pairs)

  /** `all` with one pair in place of that of the same `written` in its fund and year, in whatever
    * case or spaces.
    */
  def having(all: Vector[LinePair], one: LinePair): Vector[LinePair] =
    val at = all.indexWhere(isOfSame(_, one.fund, one.year, one.written))
    if at < 0 then all :+ one else all.updated(at, one)

  /** `all` without the pair of what is `written`. */
  def without(
      all: Vector[LinePair],
      fund: String,
      year: Option[Int],
      written: String
  ): Vector[LinePair] = all.filterNot(isOfSame(_, fund, year, written))

  private def isOfSame(
      pair: LinePair,
      fund: String,
      year: Option[Int],
      written: String
  ): Boolean = pair.fund == fund && pair.year == year &&
    WrittenLine(pair.written).key == WrittenLine(written).key

  /** The pairs of the file's `bytes`, or every problem of it, which quotes no cell. A pair whose
    * line is not in the `budget` is none: [[PlacedExpenses.gone]] tells it.
    */
  def read(bytes: Array[Byte], budget: Budget): Checked[Vector[LinePair]] =
    InputFile
      .kept(Path.of(FileName), bytes, Header, Vector.empty)
      .flatMap(KeptBudget.checked(_, pair(_, budget), pairedAgain(_, budget)))

  private def pair(record: Record, budget: Budget): Checked[LinePair] =
    val fund = KeptBudget.fundOf(record, budget)
    val year = KeptBudget.yearOf(record, fund.toOption)
    val written = filled(record, WrittenColumn).filterOrElse(
      !WrittenLine(_).isNothing,
      problem(record, WrittenColumn, "written names no line")
    )
    val key = filled(record, KeptBudget.KeyColumn)
      .flatMap(KeptBudget.keyOf(record, KeptBudget.KeyColumn, _))
      .filterOrElse(
        _ != LineKey.Total,
        problem(record, KeptBudget.KeyColumn, "no expense is of the total")
      )
    (fund, year, written, key) match
      case (Right(of), Right(in), Right(text), Right(line)) =>
        Right(LinePair(of.id, in, text, line))
      case _ => Left(Vector(fund, year, written, key).flatMap(_.left.toOption))

  /** The rows that pair what another row has, in the same fund and year. */
  private def pairedAgain(kept: InputFile.Kept, budget: Budget): Vector[ReadError] =
    val pairs = kept.records.flatMap(record => pair(record, budget).toOption.map(record -> _))
    for
      same <- pairs
        .groupBy((_, of) => (of.fund, of.year, WrittenLine(of.written).key))
        .values
        .toVector
      records = same.map((record, _) => record)
      later <- records.drop(1)
    yield problem(
      later,
      WrittenColumn,
      s"line ${records.head.line.toString} pairs the same, in whatever case or spaces"
    )
