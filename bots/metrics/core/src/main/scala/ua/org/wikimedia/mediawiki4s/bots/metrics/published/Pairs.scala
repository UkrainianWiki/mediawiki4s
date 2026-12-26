package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.metrics.{Affiliate, Checked, InputFile}
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, ReadError, Record, Tsv}

/** What a published name is of the project's: programmes or a direction, by their ids, or none. */
enum PairedWith:
  case Programmes(ids: Vector[String])
  case Direction(id: String)
  case NoneOfOurs

/** The published names that a person paired. Names are compared in any case and with any spaces. */
final case class Pairs(byName: Map[String, PairedWith]):

  private lazy val byKey: Map[String, PairedWith] =
    byName.map((name, paired) => PublishedText.name(name) -> paired)

  /** What the published `name` of a figure of this `level` is, `direction` the published name of
    * the direction that it stands in: what a person said, else what has an equal name. `None` when
    * neither tells, for the year, and when a person paired it with what the project has no more.
    *
    * An equal name alone pairs with one programme, and not with one of another direction than the
    * published one, where that is paired too. A pair with a direction says nothing of a programme
    * of the same name, nor the reverse.
    */
  def of(
      name: String,
      level: Level,
      direction: Option[String],
      affiliate: Affiliate
  ): Option[PairedWith] = level match
    case Level.Year                   => None
    case Level.Programme              => programmes(name, direction, affiliate)
    case Level.Direction | Level.Rows => directionOf(name, affiliate)

  /** The names of `figures` that pair with nothing, each once, in their order. */
  def unpaired(figures: Vector[PublishedFigure], affiliate: Affiliate): Vector[String] =
    figures
      .filter(figure =>
        figure.level != Level.Year &&
          of(figure.name, figure.level, figure.direction, affiliate).isEmpty
      )
      .map(_.name)
      .distinctBy(PublishedText.name)

  private def programmes(
      name: String,
      direction: Option[String],
      affiliate: Affiliate
  ): Option[PairedWith] =
    byKey.get(PublishedText.name(name)) match
      case Some(PairedWith.NoneOfOurs)             => Some(PairedWith.NoneOfOurs)
      case Some(said @ PairedWith.Programmes(ids)) =>
        Option.when(ids.forall(id => affiliate.programmes.exists(_.id == id)))(said)
      case _ =>
        val in = direction.flatMap(directionOf(_, affiliate)).collect {
          case PairedWith.Direction(id) => id
        }
        val equal =
          affiliate.programmes.filter(of => isEqual(of.name, name) && in.forall(_ == of.direction))
        Option(equal).collect { case Vector(one) => PairedWith.Programmes(Vector(one.id)) }

  private def directionOf(name: String, affiliate: Affiliate): Option[PairedWith] =
    byKey.get(PublishedText.name(name)) match
      case Some(PairedWith.NoneOfOurs)           => Some(PairedWith.NoneOfOurs)
      case Some(said @ PairedWith.Direction(id)) =>
        Option.when(affiliate.directions.exists(_.id == id))(said)
      case _ =>
        Option(affiliate.directions.filter(of => isEqual(of.name, name))).collect {
          case Vector(one) => PairedWith.Direction(one.id)
        }

  private def isEqual(name: String, other: String): Boolean =
    PublishedText.name(name) == PublishedText.name(other)

/** The TSV file of the pairs, `published-names.tsv`: a row for each name, or one for each programme
  * where a name has several. A direction is written `direction:{id}`, and none of ours `-`.
  */
object Pairs:

  private val NameColumn = "name"
  private val ProgrammeColumn = "programme"

  private val OfDirection = "direction:"
  private val OfNone = "-"

  private final case class Row(name: String, programme: String)

  private val Written = Columns[Row](
    Column.text(NameColumn)(row => KeptCell.written(row.name)),
    Column.text(ProgrammeColumn)(row => KeptCell.written(row.programme))
  )

  /** The file's text, by the names in their order. */
  def write(pairs: Pairs): String =
    val rows = pairs.byName.toVector.sortBy((name, _) => name).flatMap { (name, paired) =>
      val cells = paired match
        case PairedWith.Programmes(ids) => ids
        case PairedWith.Direction(id)   => Vector(OfDirection + id)
        case PairedWith.NoneOfOurs      => Vector(OfNone)
      cells.map(Row(name, _))
    }
    Tsv.text(Written, rows)

  /** A row that reads. */
  private final case class Pair(record: Record, name: String, paired: PairedWith)

  /** The pairs of `file`, or every problem of it. The messages quote no cell. An id that the
    * project has not is no problem here: its name pairs with nothing.
    */
  def read(file: Path): Checked[Pairs] =
    InputFile
      .records(file, Written.headers, Vector.empty, "the published names cannot be read")
      .flatMap { records =>
        val rows = records.map(pair)
        val byName = rows.flatMap(_.toOption).groupBy(row => PublishedText.name(row.name))
        val problems = rows.flatMap(_.left.getOrElse(Vector.empty)) ++
          byName.values.flatMap(against)
        Either.cond(
          problems.isEmpty,
          Pairs(byName.values.flatMap(joined).toMap),
          problems.sortBy(_.line)
        )
      }

  private def pair(record: Record): Checked[Pair] =
    val name = KeptCell.filled(record, NameColumn)
    val paired = KeptCell.filled(record, ProgrammeColumn).flatMap {
      case OfNone                           => Right(PairedWith.NoneOfOurs)
      case id if id.startsWith(OfDirection) =>
        Some(id.stripPrefix(OfDirection).trim)
          .filter(_.nonEmpty)
          .map(PairedWith.Direction(_))
          .toRight(
            InputFile.problem(record, ProgrammeColumn, "direction: without the direction's id")
          )
      case id => Right(PairedWith.Programmes(Vector(id)))
    }
    (name, paired) match
      case (Right(of), Right(said)) => Right(Pair(record, of, said))
      case _                        => Left(Vector(name, paired).flatMap(_.left.toOption))

  /** The rows of one name that cannot stand beside an earlier one. */
  private def against(rows: Vector[Pair]): Vector[ReadError] =
    rows.zipWithIndex.flatMap { (row, at) =>
      val before = rows.take(at)
      def told(first: Pair, what: String): ReadError = InputFile.problem(
        row.record,
        ProgrammeColumn,
        s"line ${first.record.line.toString} pairs this name with $what"
      )
      val same = before.find(_.paired == row.paired).map(told(_, "the same"))
      same.orElse(
        before
          .find(first => !(isOfProgrammes(first) && isOfProgrammes(row)))
          .map(
            told(_, "something else: only programmes can be several for one name")
          )
      )
    }

  private def isOfProgrammes(row: Pair): Boolean = row.paired match
    case PairedWith.Programmes(_) => true
    case _                        => false

  /** The rows of one name as one pair, by the name of the first. */
  private def joined(rows: Vector[Pair]): Option[(String, PairedWith)] =
    val ids = rows.map(_.paired).collect { case PairedWith.Programmes(ids) => ids }.flatten
    rows.headOption.map(first =>
      first.name -> (if ids.isEmpty then first.paired else PairedWith.Programmes(ids))
    )
