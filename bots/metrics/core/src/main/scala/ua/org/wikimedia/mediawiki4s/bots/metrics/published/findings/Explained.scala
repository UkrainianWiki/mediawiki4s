package ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Checked, InputFile}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{CellFigure, KeptCell, PublishedText}
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, ReadError, Record, Tsv}

/** What a person said of a finding of a `year`, by its [[Finding.key]] and its two figures: with
  * another figure it is not explained.
  */
final case class Explained(
    year: Int,
    finding: String,
    published: Option[Long],
    counted: Option[Long],
    reason: String
):

  /** Whether both are said of the same finding with the same figures. */
  private def isOf(other: Explained): Boolean = copy(reason = other.reason) == other

/** The TSV file of the explained findings of every year, `published-explained.tsv`. A person may
  * edit it.
  */
object Explained:

  private val YearColumn = "year"
  private val FindingColumn = "finding"
  private val PublishedColumn = "published"
  private val CountedColumn = "counted"
  private val ReasonColumn = "reason"

  private def text(name: String)(of: Explained => String): Column[Explained] =
    Column.text(name)(row => KeptCell.written(of(row)))

  private val Written = Columns[Explained](
    text(YearColumn)(_.year.toString),
    text(FindingColumn)(_.finding),
    text(PublishedColumn)(_.published.fold("")(_.toString)),
    text(CountedColumn)(_.counted.fold("")(_.toString)),
    text(ReasonColumn)(_.reason)
  )

  /** The columns of the file. */
  val Header: Vector[String] = Written.headers

  /** The file's text; a reason stands on one line. */
  def write(all: Vector[Explained]): String = Tsv.text(Written, all)

  /** `all` with `one` in place of what was said of the same finding with the same figures; a reason
    * with no text, as one of control characters alone, takes that back.
    */
  def having(all: Vector[Explained], one: Explained): Vector[Explained] =
    val at = all.indexWhere(_.isOf(one))
    if KeptCell.line(one.reason).isBlank then all.filterNot(_.isOf(one))
    else if at < 0 then all :+ one
    else all.updated(at, one)

  /** The rows of `file` in its order, or every problem of it. The messages quote no cell. */
  def read(file: Path): Checked[Vector[Explained]] =
    of(InputFile.kept(file, Header, Vector.empty, "the explained findings cannot be read"))

  /** As the other, of the `bytes` that `file` held when they were read. */
  def read(file: Path, bytes: Array[Byte]): Checked[Vector[Explained]] =
    of(InputFile.kept(file, bytes, Header, Vector.empty))

  private def of(kept: Checked[InputFile.Kept]): Checked[Vector[Explained]] = kept.flatMap { kept =>
    val rows = kept.records.map(record => record -> explained(record))
    val read = rows.flatMap((record, row) => row.toOption.map(record -> _))
    val problems = kept.problems ++ rows.flatMap((_, row) => row.left.getOrElse(Vector.empty)) ++
      saidAgain(read)
    Either.cond(problems.isEmpty, read.map((_, row) => row), problems.sortBy(_.line))
  }

  private def explained(record: Record): Checked[Explained] =
    val year = Some(InputFile.cell(record, YearColumn))
      .filter(InputFile.FourDigits.matches)
      .map(_.toInt)
      .toRight(InputFile.problem(record, YearColumn, "year is a year of four digits, as in 2025"))
    val finding = InputFile.filled(record, FindingColumn)
    val published = figure(record, PublishedColumn)
    val counted = figure(record, CountedColumn)
    val reason = InputFile.filled(record, ReasonColumn)
    (year, finding, published, counted, reason) match
      case (Right(of), Right(key), Right(one), Right(other), Right(why)) =>
        Right(Explained(of, key, one, other, why))
      case _ =>
        Left(Vector(year, finding, published, counted, reason).flatMap(_.left.toOption))

  /** A whole number, which may be less than 0 where rows are taken away; `None` for no figure. */
  private def figure(record: Record, column: String): Either[ReadError, Option[Long]] =
    InputFile.cell(record, column) match
      case ""   => Right(None)
      case text =>
        val read = PublishedText.figure(text) match
          case CellFigure.Whole(figure) => Some(figure)
          case _                        => text.toLongOption
        read
          .map(Some(_))
          .toRight(InputFile.problem(record, column, s"$column is a whole number or empty"))

  private def saidAgain(rows: Vector[(Record, Explained)]): Vector[ReadError] =
    for
      same <- rows
        .groupMap((_, row) => row.copy(reason = ""))((record, _) => record)
        .values
        .toVector
      later <- same.drop(1)
    yield InputFile.problem(
      later,
      FindingColumn,
      s"line ${same.head.line.toString} explains this finding too"
    )
