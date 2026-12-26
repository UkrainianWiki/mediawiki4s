package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.metrics.{Affiliate, Checked, InputFile}
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, ReadError, Record, Tsv}

/** What a published name is of the project's: programmes or a direction, by their ids, or none. */
enum PairedWith:
  case Programmes(ids: Vector[String])
  case Direction(id: String)
  case NoneOfOurs

/** The published name of a programme, in the direction of this published name, or in any. */
final case class ProgrammeName(name: String, direction: Option[String])

/** Published names of programmes and of directions. */
final case class PublishedNames(programmes: Vector[ProgrammeName], directions: Vector[String])

/** The published names that a person paired: `programmes` with the ids of the project's, several
  * where one name is of several, and `directions` with the id of one. No id is none of the
  * project's. Names are compared as [[KeptCell.key]] writes them.
  */
final case class Pairs(
    programmes: Map[ProgrammeName, Vector[String]],
    directions: Map[String, Option[String]]
):

  /** What the names of a year's `figures` are, all of them, since a name may stand in two. */
  def pairing(figures: Vector[PublishedFigure], affiliate: Affiliate): Pairing =
    Pairing(this, figures, affiliate)

  /** The names paired with an id that the project has no more. Nothing pairs by them. */
  def gone(affiliate: Affiliate): PublishedNames = PublishedNames(
    programmes.toVector
      .collect {
        case (name, ids) if !ids.forall(id => affiliate.programmes.exists(_.id == id)) => name
      }
      .sortBy(name => (name.name, name.direction)),
    directions.toVector.collect {
      case (name, Some(id)) if !affiliate.directions.exists(_.id == id) => name
    }.sorted
  )

/** What each of a year's published figures is of: what a person said, else what has an equal name.
  */
final class Pairing private[published] (
    pairs: Pairs,
    figures: Vector[PublishedFigure],
    affiliate: Affiliate
):

  /** Where the project has the published direction of a programme. */
  private enum Within:
    /** The direction is not paired, so the programme may be in any. */
    case Any
    case Ours(id: String)

    /** None of the project's, or one that it has no more. */
    case NotOurs

  /** A row with figures of the programme `name`, as compared. */
  private final case class SheetRow(name: ProgrammeName, part: Part, tab: String, row: Int)

  private val ofProgrammes = pairs.programmes.map((name, ids) => key(name) -> ids)
  private val ofDirections = pairs.directions.map((name, id) => KeptCell.key(name) -> id)

  private val programmeFigures = figures.filter(_.level == Level.Programme)

  /** The names that several rows of one sheet have, as compared: in one direction they differ by
    * quotation marks alone.
    */
  private val onSeveralRows: Set[ProgrammeName] =
    val rows = for
      figure <- programmeFigures
      cell <- PublishedTable.cellOf(figure)
    yield SheetRow(key(nameOf(figure)), figure.part, cell.tab, cell.at.row)
    rows.distinct
      .groupBy(of => (of.name, of.part, of.tab))
      .collect { case ((name, _, _), several) if several.sizeIs > 1 => name }
      .toSet

  /** The names that stand in several published directions, as compared. */
  private val inSeveral: Set[String] =
    val byDirection = programmeFigures
      .map(nameOf)
      .map(key)
      .distinct
      .groupMapReduce(_.name)(_ => 1)(_ + _)
      .collect { case (name, times) if times > 1 => name }
    // Without a direction, two rows of a sheet with one name may be of two.
    (byDirection ++ onSeveralRows.filter(_.direction.isEmpty).map(_.name)).toSet

  /** What a figure is of; `None` for one of the year, and for a name that is not paired: with
    * nothing said and no equal name, or with what the project has no more.
    *
    * A person's row for the programme's direction comes before one for any. An equal name alone
    * pairs with one programme only: with that of the published direction where that is paired; with
    * none in a direction that is not the project's; with none where the name stands in several
    * published directions and its own is not paired; and with none where two rows of a sheet have
    * it in one direction.
    */
  def of(figure: PublishedFigure): Option[PairedWith] = figure.level match
    case Level.Year                   => None
    case Level.Programme              => programmes(nameOf(figure))
    case Level.Direction | Level.Rows => directionOf(figure.name)

  /** The names that pair with nothing, each once, a programme's once for each direction. */
  val unpaired: PublishedNames =
    val names = figures.filter(of(_).isEmpty)
    PublishedNames(
      names.filter(_.level == Level.Programme).map(nameOf).distinctBy(key),
      names
        .filter(figure => figure.level == Level.Direction || figure.level == Level.Rows)
        .map(_.name)
        .distinctBy(KeptCell.key)
    )

  /** The project's programmes that have a name, paired or their own, of which `rows` have no
    * figure.
    */
  def unseen(rows: Vector[PublishedFigure]): Set[String] =
    val seen = rows.map(of => key(nameOf(of))).distinct
    def isSeen(name: ProgrammeName) = seen.exists(of =>
      of.name == name.name && name.direction.forall(in => of.direction.forall(_ == in))
    )
    (ofProgrammes.keySet ++ affiliate.programmes.map(of => key(ProgrammeName(of.name, None))))
      .filterNot(isSeen)
      .flatMap(programmes)
      .collect { case PairedWith.Programmes(ids) => ids }
      .flatten

  private def nameOf(figure: PublishedFigure): ProgrammeName =
    ProgrammeName(figure.name, figure.direction)

  private def key(name: ProgrammeName): ProgrammeName =
    ProgrammeName(KeptCell.key(name.name), name.direction.map(KeptCell.key))

  private def programmes(name: ProgrammeName): Option[PairedWith] =
    val own = key(name)
    ofProgrammes.get(own).orElse(ofProgrammes.get(own.copy(direction = None))) match
      case Some(Vector()) => Some(PairedWith.NoneOfOurs)
      case Some(ids)      =>
        Option.when(ids.forall(id => affiliate.programmes.exists(_.id == id)))(
          PairedWith.Programmes(ids)
        )
      case None =>
        val equal = affiliate.programmes.filter(of => KeptCell.key(of.name) == own.name)
        val candidates = name.direction.fold(Within.Any)(within) match
          case _ if onSeveralRows(own) => Vector.empty
          case Within.Ours(id)         => equal.filter(_.direction == id)
          case Within.Any              => if inSeveral(own.name) then Vector.empty else equal
          case Within.NotOurs          => Vector.empty
        Option(candidates).collect { case Vector(one) => PairedWith.Programmes(Vector(one.id)) }

  private def within(direction: String): Within = directionOf(direction) match
    case Some(PairedWith.Direction(id))                          => Within.Ours(id)
    case None if !ofDirections.contains(KeptCell.key(direction)) => Within.Any
    case _                                                       => Within.NotOurs

  private def directionOf(name: String): Option[PairedWith] =
    ofDirections.get(KeptCell.key(name)) match
      case Some(None)     => Some(PairedWith.NoneOfOurs)
      case Some(Some(id)) =>
        Option.when(affiliate.directions.exists(_.id == id))(PairedWith.Direction(id))
      case None =>
        val equal = affiliate.directions.filter(of => KeptCell.key(of.name) == KeptCell.key(name))
        Option(equal).collect { case Vector(one) => PairedWith.Direction(one.id) }

/** The TSV file of the pairs, `published-names.tsv`: a row for each name, or one for each programme
  * where a name has several. The column `direction` is the published direction that a programme's
  * name stands in, empty for any. In the column `programme` is a programme's id, or `-` for none of
  * ours; for the name of a direction, `direction:{id}` or `direction:-`.
  */
object Pairs:

  private val NameColumn = "name"
  private val DirectionColumn = "direction"
  private val ProgrammeColumn = "programme"

  private val OfDirection = "direction:"
  private val OfNone = "-"

  private final case class Row(name: String, direction: Option[String], programme: String)

  private val Written = Columns[Row](
    Column.text(NameColumn)(row => KeptCell.written(row.name)),
    Column.text(DirectionColumn)(row => KeptCell.written(row.direction.getOrElse(""))),
    Column.text(ProgrammeColumn)(row => KeptCell.written(row.programme))
  )

  /** The file's text, the directions first, each kind by its names. */
  def write(pairs: Pairs): String =
    val directions = pairs.directions.toVector
      .sortBy((name, _) => name)
      .map((name, id) => Row(name, None, OfDirection + id.getOrElse(OfNone)))
    val programmes = pairs.programmes.toVector
      .sortBy((of, _) => (of.name, of.direction))
      .flatMap((of, ids) =>
        (if ids.isEmpty then Vector(OfNone) else ids).map(Row(of.name, of.direction, _))
      )
    Tsv.text(Written, directions ++ programmes)

  /** Whose name a row pairs. */
  private enum Subject:
    case Programme(of: ProgrammeName)
    case Direction(name: String)

    /** As rows are told apart by it. */
    def key: Subject = this match
      case Programme(of) =>
        Programme(ProgrammeName(KeptCell.key(of.name), of.direction.map(KeptCell.key)))
      case Direction(name) => Direction(KeptCell.key(name))

  /** A row that reads; without an `id` for none of ours. */
  private final case class Pair(record: Record, subject: Subject, id: Option[String])

  /** The pairs of `file`, or every problem of it. The messages quote no cell. An id that the
    * project has not is no problem here: [[Pairs.gone]] tells it.
    */
  def read(file: Path): Checked[Pairs] =
    InputFile
      .kept(
        file,
        Written.headers,
        Vector.empty,
        "the published names cannot be read"
      )
      .flatMap { kept =>
        val rows = kept.records.map(pair)
        val bySubject = rows.flatMap(_.toOption).groupBy(_.subject.key).values.toVector
        val problems = kept.problems ++ rows.flatMap(_.left.getOrElse(Vector.empty)) ++
          bySubject.flatMap(against)
        Either.cond(problems.isEmpty, joined(bySubject), problems.sortBy(_.line))
      }

  private def pair(record: Record): Checked[Pair] =
    val name = InputFile.filled(record, NameColumn)
    val direction = Some(InputFile.cell(record, DirectionColumn)).filter(_.nonEmpty)
    val programme = InputFile.filled(record, ProgrammeColumn)
    val isOfDirection = programme.exists(_.startsWith(OfDirection))
    val id = programme
      .map(_.stripPrefix(OfDirection).trim)
      .filterOrElse(
        _.nonEmpty,
        InputFile.problem(record, ProgrammeColumn, "direction: without the direction's id")
      )
    val within = Either.cond(
      !isOfDirection || direction.isEmpty,
      direction,
      InputFile.problem(record, DirectionColumn, "a direction is in no direction: leave it empty")
    )
    (name, id, within) match
      case (Right(of), Right(said), Right(in)) =>
        val subject =
          if isOfDirection then Subject.Direction(of) else Subject.Programme(ProgrammeName(of, in))
        Right(Pair(record, subject, Some(said).filter(_ != OfNone)))
      case _ => Left(Vector(name, id, within).flatMap(_.left.toOption))

  /** The rows of one name that cannot stand beside an earlier one. */
  private def against(rows: Vector[Pair]): Vector[ReadError] =
    rows.zipWithIndex.flatMap { (row, at) =>
      val before = rows.take(at)
      def told(first: Pair, what: String): ReadError = InputFile.problem(
        row.record,
        ProgrammeColumn,
        s"line ${first.record.line.toString} pairs this name with $what"
      )
      val same = before.find(_.id == row.id).map(told(_, "the same"))
      same.orElse(
        before
          .find(first => !(isOfProgramme(first) && isOfProgramme(row)))
          .map(told(_, "something else: only programmes can be several for one name"))
      )
    }

  private def isOfProgramme(row: Pair): Boolean = row.subject match
    case Subject.Programme(_) => row.id.isDefined
    case Subject.Direction(_) => false

  /** The rows of each name as one pair, by the name of the first. */
  private def joined(bySubject: Vector[Vector[Pair]]): Pairs =
    val each = bySubject.flatMap(rows => rows.headOption.map(_.subject -> rows.flatMap(_.id)))
    Pairs(
      each.collect { case (Subject.Programme(of), ids) => of -> ids }.toMap,
      each.collect { case (Subject.Direction(name), ids) => name -> ids.headOption }.toMap
    )
