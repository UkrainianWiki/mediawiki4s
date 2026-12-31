package ua.org.wikimedia.mediawiki4s.bots.metrics.input

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.metrics.run.TargetsFile
import ua.org.wikimedia.mediawiki4s.tables.{ReadError, Record}

/** A programme of the affiliate, in one of its directions. `overlap` is the affiliate's coefficient
  * for the sum of the programme's editors, and `section` the part of the affiliate's own report
  * that it stands in, which changes no figure.
  */
final case class Programme(
    id: String,
    name: String,
    direction: String,
    overlap: BigDecimal,
    section: Option[String]
)

/** Where the activities of a programme stand in the affiliate's report: `direction` is the
  * direction's id, since two directions may have one name.
  */
final case class ProgrammePlace(
    id: String,
    name: String,
    direction: String,
    directionName: String,
    section: Option[String]
)

/** A direction, with the affiliate's coefficients for the sums of its programmes. Partnerships are
  * rounded to `partnershipsTo`.
  */
final case class Direction(
    id: String,
    name: String,
    people: BigDecimal,
    organisers: BigDecimal,
    partnerships: BigDecimal,
    partnershipsTo: Int
)

/** Which figure a target is compared with: the affiliate's own method, or the exact count. */
enum Basis:
  case Method, Exact

/** A target for `year`, of one programme or, without one, of the whole affiliate. */
final case class Target(
    year: Int,
    metric: TargetMetric,
    programme: Option[String],
    target: Long,
    basis: Basis
)

/** The affiliate's programmes, directions and targets: as read, those of every year, and for a
  * count those that it is compared with ([[comparedWith]]).
  */
final case class Affiliate(
    programmes: Vector[Programme],
    directions: Vector[Direction],
    targets: Vector[Target]
):

  /** Where each programme stands, by the order of the directions and then by its own. */
  def places: Vector[ProgrammePlace] =
    for
      direction <- directions
      programme <- programmes
      if programme.direction == direction.id
    yield ProgrammePlace(
      programme.id,
      programme.name,
      direction.id,
      direction.name,
      programme.section
    )

  /** The affiliate with the targets for `year` alone, maybe none, or with those for the year that
    * `targets` chooses, which must have some.
    */
  private[metrics] def comparedWith(year: Int, targets: TargetsFile): Checked[Affiliate] =
    val of = targets.of.getOrElse(year)
    val compared = copy(targets = this.targets.filter(_.year == of))
    Either.cond(
      targets.of.isEmpty || compared.targets.nonEmpty,
      compared,
      Vector(Affiliate.noTargets(targets.file, of, this.targets.map(_.year).distinct.sorted))
    )

/** The three files of an affiliate, TSV files that staff edit, the columns found by their header. A
  * header must have every column of its file, so that a misspelt one is not read as empty; a cell
  * may be empty where there is a default. Only the programmes' `section` may be missing. Other
  * columns are not read.
  */
object Affiliate:

  import InputFile.{FourDigits, cell, filled, problem}

  /** That of a project without its files. */
  val Nothing: Affiliate = Affiliate(Vector.empty, Vector.empty, Vector.empty)

  private val ProgrammeColumn = "programme"
  private val NameColumn = "name"
  private val DirectionColumn = "direction"
  private val OverlapColumn = "overlap"
  private val SectionColumn = "section"
  private val PeopleColumn = "people"
  private val OrganisersColumn = "organisers"
  private val PartnershipsColumn = "partnerships"
  private val PartnershipsToColumn = "partnerships_to"
  private val YearColumn = "year"
  private val MetricColumn = "metric"
  private val TargetColumn = "target"
  private val BasisColumn = "basis"

  private val MethodBasis = "method"
  private val ExactBasis = "exact"

  private val ProgrammeColumns =
    Vector(ProgrammeColumn, NameColumn, DirectionColumn, OverlapColumn)

  /** What the file of programmes may leave out. */
  private val OptionalProgrammeColumns = Vector(SectionColumn)

  private val DirectionColumns = Vector(
    DirectionColumn,
    NameColumn,
    PeopleColumn,
    OrganisersColumn,
    PartnershipsColumn,
    PartnershipsToColumn
  )

  /** The year is the first, so that a file made before there was one is told to add it. */
  private val TargetColumns =
    Vector(YearColumn, MetricColumn, ProgrammeColumn, TargetColumn, BasisColumn)

  /** For who made the file before it had years: all that there is to do. Its example has no tabs,
    * which a terminal is shown escaped.
    */
  private val WithoutYears =
    "there is no column year, the year that a target is for: put \"year\" first in the header " +
      "and the year first in every other line, as in \"2026 files contests 500 method\", with a " +
      "tab, not a space, between the parts"

  private val UnknownProgramme = "programme is not a programme of the programmes file"

  /** The coefficient where a file gives none: nothing is taken off. */
  private val Whole = BigDecimal(1)

  /** What partnerships are rounded to where a direction gives nothing. */
  private val RoundedTo = 10

  private val Decimal = "[0-9]+(\\.[0-9]+)?".r

  /** The programmes, directions and targets of the files, or every problem of all of them. A file
    * without targets sets none.
    */
  def read(programmes: Path, directions: Path, targets: Option[Path]): Checked[Affiliate] =
    val programmeRows =
      programmeRecords(programmes)
    val directionRows =
      InputFile.records(directions, DirectionColumns, Vector.empty, "the directions cannot be read")
    val targetRows = targets.fold[Checked[Vector[Record]]](Right(Vector.empty))(targetRecords)
    val readProgrammes = programmeRows.flatMap(rows =>
      checked(
        rows,
        programme,
        givenAgain(rows, ProgrammeColumn, "the programme")(cell(_, ProgrammeColumn)) ++
          unknown(
            rows,
            DirectionColumn,
            directionRows,
            "direction is not a direction of the directions file"
          )
      )
    )
    val readDirections = directionRows.flatMap(rows =>
      checked(
        rows,
        direction,
        givenAgain(rows, DirectionColumn, "the direction")(cell(_, DirectionColumn))
      )
    )
    val readTargets = targetRows.flatMap(rows =>
      checked(
        rows,
        target,
        givenAgain(rows.filter(yearOf(_).nonEmpty), MetricColumn, "the target")(row =>
          (yearOf(row), cell(row, MetricColumn), cell(row, ProgrammeColumn))
        ) ++ unknown(rows, ProgrammeColumn, programmeRows, UnknownProgramme)
      )
    )
    (readProgrammes, readDirections, readTargets) match
      case (Right(of), Right(in), Right(set)) => Right(Affiliate(of, in, set))
      case _                                  =>
        Left(
          Vector(readProgrammes, readDirections, readTargets)
            .flatMap(_.left.getOrElse(Vector.empty))
        )

  /** The ids that the file of programmes gives, whatever is wrong with its other cells; `None` when
    * its rows cannot be read.
    */
  private[metrics] def programmeIds(programmes: Path): Option[Set[String]] =
    programmeRecords(programmes).toOption.map(_.map(cell(_, ProgrammeColumn)).toSet)

  /** The years for which the file has targets, ascending, whatever is wrong with its other cells;
    * none when its rows cannot be read.
    */
  def targetYears(targets: Path): Vector[Int] =
    targetRecords(targets).fold(_ => Vector.empty, _.flatMap(yearOf).distinct.sorted)

  /** The targets that the file has for `year`, whatever is wrong with those of other years. */
  private[metrics] def targetsFor(targets: Path, year: Int): Checked[Vector[Target]] =
    targetRecords(targets).flatMap(rows =>
      checked(rows.filter(yearOf(_).contains(year)), target, Vector.empty)
    )

  private def targetRecords(file: Path): Checked[Vector[Record]] =
    InputFile
      .records(file, TargetColumns, Vector.empty, "the targets cannot be read")
      .left
      .map(_.map { problem =>
        val lacksYears = problem.line.isEmpty && problem.column.contains(YearColumn)
        if lacksYears then problem.copy(message = WithoutYears) else problem
      })

  private def yearOf(record: Record): Option[Int] =
    Some(cell(record, YearColumn)).filter(FourDigits.matches).map(_.toInt)

  /** That `file` has no targets for `year`, but maybe for the `others`. */
  private def noTargets(file: Path, year: Int, others: Vector[Int]): ReadError =
    val there =
      if others.isEmpty then "the file has none"
      else s"the file has those for ${others.mkString(", ")}"
    val message = s"there are no targets for ${year.toString}: $there"
    ReadError(file.toString, None, Some(YearColumn), message)

  private def programmeRecords(file: Path): Checked[Vector[Record]] =
    val unread = "the programmes cannot be read"
    InputFile.records(file, ProgrammeColumns, OptionalProgrammeColumns, unread)

  /** The programme that `column` names, whose rows in a file of rules that begins with the scope
    * would be comments when it started with `#`: the rule would be lost without a word.
    */
  private[metrics] def programmeId(record: Record, column: String): Either[ReadError, String] =
    val message =
      "a programme's id cannot start with #: its row in the rules would be a comment"
    filled(record, column)
      .flatMap(id => Either.cond(!InputFile.isComment(id), id, problem(record, column, message)))

  /** The activities of the register `file` whose programme is not a `known` one, each by the line
    * of its first row.
    */
  def unknownProgrammes(
      known: Set[String],
      file: Path,
      activities: Vector[Activity]
  ): Vector[ReadError] =
    activities
      .filterNot(activity => known(activity.programme))
      .map(activity =>
        ReadError(
          file.toString,
          activity.sources.headOption.map(_.line),
          Some(ProgrammeColumn),
          UnknownProgramme
        )
      )

  /** What the rows of one file hold, or their problems and those found `across` rows, in line
    * order.
    */
  private def checked[A](
      rows: Vector[Record],
      one: Record => Checked[A],
      across: Vector[ReadError]
  ): Checked[Vector[A]] =
    val read = rows.map(one)
    val problems = read.flatMap(_.left.getOrElse(Vector.empty)) ++ across
    Either.cond(problems.isEmpty, read.flatMap(_.toOption), problems.sortBy(_.line))

  /** The rows whose `key` an earlier row has. A row with nothing in `column` is left to its own
    * problem.
    */
  private def givenAgain[K](rows: Vector[Record], column: String, what: String)(
      key: Record => K
  ): Vector[ReadError] =
    for
      same <- rows.filter(cell(_, column).nonEmpty).groupBy(key).values.toVector
      later <- same.tail
    yield problem(later, column, s"$what is given on line ${same.head.line.toString} too")

  /** The rows whose `column` names what the `other` file, which keeps its ids in a column of that
    * name, lacks; none when that file could not be read. An empty cell names nothing.
    */
  private def unknown(
      rows: Vector[Record],
      column: String,
      other: Checked[Vector[Record]],
      message: String
  ): Vector[ReadError] =
    other.toOption.toVector.flatMap { named =>
      val ids = named.map(cell(_, column)).toSet
      rows
        .filter(row => cell(row, column).nonEmpty && !ids(cell(row, column)))
        .map(problem(_, column, message))
    }

  private def programme(record: Record): Checked[Programme] =
    val id = programmeId(record, ProgrammeColumn)
    val name = filled(record, NameColumn)
    val in = filled(record, DirectionColumn)
    val overlap = coefficient(record, OverlapColumn)
    (id, name, in, overlap) match
      case (Right(of), Right(shown), Right(direction), Right(times)) =>
        val section = Some(cell(record, SectionColumn)).filter(_.nonEmpty)
        Right(Programme(of, shown, direction, times, section))
      case _ => Left(Vector(id, name, in, overlap).flatMap(_.left.toOption))

  private def direction(record: Record): Checked[Direction] =
    val id = filled(record, DirectionColumn)
    val name = filled(record, NameColumn)
    val people = coefficient(record, PeopleColumn)
    val organisers = coefficient(record, OrganisersColumn)
    val partnerships = coefficient(record, PartnershipsColumn)
    val to = roundedTo(record)
    (id, name, people, organisers, partnerships, to) match
      case (Right(of), Right(shown), Right(p), Right(o), Right(s), Right(rounded)) =>
        Right(Direction(of, shown, p, o, s, rounded))
      case _ =>
        val read = Vector(id, name, people, organisers, partnerships, to)
        Left(read.flatMap(_.left.toOption))

  /** A number from 0 to 1, written with a point; [[Whole]] for an empty cell. */
  private def coefficient(record: Record, column: String): Either[ReadError, BigDecimal] =
    cell(record, column) match
      case ""                         => Right(Whole)
      case text if text.contains(',') =>
        Left(problem(record, column, s"$column has a comma: use a point, as in 0.75"))
      case text =>
        Some(text)
          .filter(Decimal.matches)
          .map(BigDecimal.exact)
          .filter(_ <= Whole)
          .toRight(problem(record, column, s"$column is a number from 0 to 1, as in 0.75"))

  private def roundedTo(record: Record): Either[ReadError, Int] =
    cell(record, PartnershipsToColumn) match
      case ""   => Right(RoundedTo)
      case text =>
        text.toIntOption
          .filter(_ >= 1)
          .toRight(
            problem(
              record,
              PartnershipsToColumn,
              s"$PartnershipsToColumn is a whole number, at least 1"
            )
          )

  private def target(record: Record): Checked[Target] =
    val year = yearOf(record).toRight(
      problem(
        record,
        YearColumn,
        if cell(record, YearColumn).isEmpty then
          "no year: write the year that the target is for, as in 2026"
        else "year is a year of four digits, as in 2026"
      )
    )
    val metric = added(record)
    val count = cell(record, TargetColumn).toLongOption
      .filter(_ >= 0)
      .toRight(problem(record, TargetColumn, s"$TargetColumn is a whole number, at least 0"))
    val basis = cell(record, BasisColumn) match
      case "" | MethodBasis => Right(Basis.Method)
      case ExactBasis       => Right(Basis.Exact)
      case _                =>
        val words = s"$MethodBasis, $ExactBasis"
        Left(problem(record, BasisColumn, s"$BasisColumn is $words or empty"))
    (year, metric, count, basis) match
      case (Right(in), Right(of), Right(number), Right(on)) =>
        val programme = Some(cell(record, ProgrammeColumn)).filter(_.nonEmpty)
        Right(Target(in, of, programme, number, on))
      case _ => Left(Vector(year, metric, count, basis).flatMap(_.left.toOption))

  /** The target's metric, which must be one that a year adds up. */
  private def added(record: Record): Either[ReadError, TargetMetric] =
    def refused(message: String) = problem(record, MetricColumn, message)
    TargetMetric
      .of(cell(record, MetricColumn))
      .left
      .map(_ => refused("metric is not a metric's id, as in files or pages_created:wikipedia"))
      .flatMap {
        case TargetMetric.Counted(
              Metric.Other(_) | Metric.Edits | Metric.EditsWithSources | Metric.SourcesAdded |
              Metric.PagesValidated(_)
            ) =>
          Left(refused("a year does not add this metric up: it has no target"))
        case of => Right(of)
      }
