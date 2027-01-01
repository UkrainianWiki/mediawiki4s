package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.{LineAt, LinePair, PaymentChoice}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Affiliate, Checked, Register}
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** A grant, or the affiliate's own money. `byYear` is of one that is looked at by calendar year,
  * whose lines each have a year; the lines of another have none.
  */
final case class Fund(
    id: String,
    name: String,
    currency: String,
    first: LocalDate,
    last: LocalDate,
    byYear: Boolean
):

  /** Whether one of its days is in the `year`. */
  def hasDayIn(year: Int): Boolean = first.getYear <= year && year <= last.getYear

object Fund:

  /** The code of a currency. */
  private[metrics] val Currency: Regex = "[A-Z]{3}".r

/** What a line pays for: programmes, all of a direction, or nothing that is said. The programmes
  * and the direction are by their ids.
  */
enum LineOf:
  case Programmes(ids: Vector[String])
  case Direction(id: String)
  case Nothing

/** Where a line's name and each of its known sums came from. */
final case class Origins(
    name: SourceId,
    requested: Option[SourceId],
    granted: Option[SourceId],
    reported: Option[SourceId]
)

/** A line of a fund's budget, a heading too, or the workbook's own total by [[LineKey.Total]]. It
  * stands `under` another of the same fund and year. The sums are in the fund's currency; one that
  * is not known is `None`, and one of nothing `0`.
  */
final case class Line(
    fund: String,
    year: Option[Int],
    key: LineKey,
    under: Option[LineKey],
    number: Option[String],
    name: String,
    requested: Option[BigDecimal],
    granted: Option[BigDecimal],
    reported: Option[BigDecimal],
    of: LineOf,
    activity: Option[String],
    note: Option[String],
    from: Origins
):

  def isTotal: Boolean = key == LineKey.Total

  /** The sum that a workbook `of` this sort gives, `None` where it is not known. */
  def sum(of: Fills): Option[BigDecimal] = of match
    case Fills.Requested => requested
    case Fills.Granted   => granted
    case Fills.Reported  => reported

  /** Where that sum came from. */
  def source(of: Fills): Option[SourceId] = of match
    case Fills.Requested => from.requested
    case Fills.Granted   => from.granted
    case Fills.Reported  => from.reported

/** A line with those that stand under it, in the order of the file. */
final case class LineNode(line: Line, under: Vector[LineNode])

/** What a source is: a public `Address`, a `File` of the project's folder, or a person's typing. */
enum SourceOf:
  case Address(url: String)
  case File(name: String)
  case Typed

/** Where names and sums were read, and on which day. `fills` is the sums that a workbook gives, and
  * `None` for what was typed.
  */
final case class Source(
    id: SourceId,
    of: SourceOf,
    sheet: Option[String],
    readOn: LocalDate,
    fills: Option[Fills]
):

  /** Whether anybody may see what was read there: at a public address, and nowhere else. */
  def isPublished: Boolean = of match
    case SourceOf.Address(_)               => true
    case SourceOf.File(_) | SourceOf.Typed => false

/** The project's budget: the lines of all funds and years, in the order of the file. */
final case class Budget(funds: Vector[Fund], lines: Vector[Line], sources: Vector[Source]):

  /** The lines of a fund and year as they stand under each other, without its [[total]]. */
  def tree(fund: String, year: Option[Int]): Vector[LineNode] =
    val under = linesOf(fund, year).filterNot(_.isTotal).groupBy(_.under)
    def nodes(above: Option[LineKey]): Vector[LineNode] =
      under.getOrElse(above, Vector.empty).map(line => LineNode(line, nodes(Some(line.key))))
    nodes(None)

  /** The total that the workbooks of a fund and year have themselves. */
  def total(fund: String, year: Option[Int]): Option[Line] = linesOf(fund, year).find(_.isTotal)

  /** The lines of all funds and years, without the totals. */
  private[budget] lazy val linesAt: Set[LineAt] =
    lines.filterNot(_.isTotal).map(line => LineAt(line.fund, line.year, line.key)).toSet

  /** Whether a sum made of parts `from` these sources is published: when each of them is. */
  def isPublished(from: Vector[SourceId]): Boolean = from.nonEmpty && from.forall(published)

  private lazy val published: Set[SourceId] = sources.filter(_.isPublished).map(_.id).toSet

  private def linesOf(fund: String, year: Option[Int]): Vector[Line] =
    lines.filter(line => line.fund == fund && line.year == year)

/** A file of a budget by its name, `columns` those that its header has. */
enum BudgetFile(val fileName: String, val columns: Vector[String]):
  case Funds extends BudgetFile("funds.tsv", KeptBudget.FundColumns)
  case Lines extends BudgetFile("lines.tsv", KeptBudget.LineColumns)
  case Sources extends BudgetFile("sources.tsv", KeptBudget.SourceColumns)

  /** The [[Rates]]. */
  case LocalRates extends BudgetFile(Rates.FileName, Rates.Header)

  /** The [[LinePair]]s. */
  case LinePairs extends BudgetFile(LinePair.FileName, LinePair.Header)

  /** The [[Move]]s. */
  case Moves extends BudgetFile(Move.FileName, Move.Header)

  /** The [[PaymentChoice]]s. */
  case Payments extends BudgetFile(PaymentChoice.FileName, PaymentChoice.Header)

  /** The [[Category]] list. */
  case Categories extends BudgetFile(Category.FileName, Category.Header)

  /** The problem of one that is there and cannot be read. */
  def notRead: Vector[ReadError] =
    Vector(ReadError(fileName, None, None, s"$fileName cannot be read"))

/** The three files of a budget's lines in the project's folder: `funds.tsv`, `lines.tsv` and
  * `sources.tsv`, TSV files that staff may edit; [[SpendingFiles]] has the others. The header of
  * each must have every column, so that a misspelt one is not read as empty; other columns are not
  * read.
  */
object Budget:

  val Empty: Budget = Budget(Vector.empty, Vector.empty, Vector.empty)

  /** The budget of the bytes that `held` gives of each file, `None` for one that is not there:
    * [[Empty]] where there is none of them, or every problem of all. A problem names its file
    * without the folder, and quotes no cell.
    */
  def of(
      held: BudgetFile => Checked[Option[Array[Byte]]],
      affiliate: Affiliate,
      register: Register
  ): Checked[Budget] = KeptBudget.read(held, affiliate, register)

  /** Whether `sources.tsv` gives the place of a workbook back as it is: the name of a file may have
    * what no cell keeps.
    */
  def keeps(of: SourceOf): Boolean =
    val source = Source(SourceId("source"), of, None, LocalDate.EPOCH, Some(Fills.Granted))
    val text = writeSources(Vector(source)).getBytes(UTF_8)
    def held(file: BudgetFile) = Right(Option.when(file == BudgetFile.Sources)(text))
    Budget
      .of(held, Affiliate.Nothing, Register(Vector.empty))
      .exists(_.sources == Vector(source))

  /** Whether a problem is of what a line pays for. */
  def isOfPair(problem: ReadError): Boolean =
    problem.file == BudgetFile.Lines.fileName &&
      problem.column.contains(KeptBudget.ProgrammeColumn)

  /** The text of `lines.tsv`. */
  def write(lines: Vector[Line]): String = KeptBudget.write(lines)

  /** The text of `funds.tsv`. */
  def writeFunds(funds: Vector[Fund]): String = KeptBudget.writeFunds(funds)

  /** The text of `sources.tsv`. */
  def writeSources(sources: Vector[Source]): String = KeptBudget.writeSources(sources)
