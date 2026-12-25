package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.{BufferedReader, IOException, UncheckedIOException}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, NoSuchFileException, Path}
import java.time.Instant

import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.util.Using
import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.tables.csv.Csv
import ua.org.wikimedia.mediawiki4s.tables.{Field, ReadError, ReadOptions}

/** A photo contest that the scalawiki tool wlx keeps in `folder`, in the year `year`. */
final case class Campaign(folder: Path, name: String, year: Int)

/** An object of a contest, a monument or a natural site: its id is one of its campaign's alone. */
final case class ObjectKey(campaign: String, id: String)

/** The ids of the objects that a campaign's photos show, by a file last changed at `written`.
  * `first` are those that no earlier year's photos do, or why that cannot be told. `missing` are
  * then the years since the oldest file that have none, or one without any id: what was pictured in
  * them alone is among the `first` too.
  */
final case class Objects(
    pictured: Set[String],
    written: Instant,
    first: Either[ReadError, Set[String]],
    missing: Vector[Int]
)

/** Reads what wlx keeps of its campaigns: a CSV file of the photos for each year. Each file is read
  * once, so that all that is asked of one cache is told of the same files. They name accounts, and
  * no error quotes anything of them. It is for one thread.
  */
final class WlxCache:
  import WlxCache.*

  private val read = mutable.Map.empty[Path, Either[ReadError, Option[Photos]]]

  /** Why the objects of the campaign cannot be counted; no file of its year is a reason only when
    * the contest `isOver`. It opens no other file.
    */
  def refusal(campaign: Campaign, isOver: Boolean): Option[ReadError] =
    photos(campaign, campaign.year) match
      case Left(error)           => Some(error)
      case Right(None) if isOver => Some(unreadable(fileOf(campaign, campaign.year)))
      case Right(_)              => None

  /** The objects of the campaign, by the files of its year and of all years before; `None` without
    * a file of its year.
    */
  def objects(campaign: Campaign): Either[ReadError, Option[Objects]] =
    photos(campaign, campaign.year).map(_.map { own =>
      val earlier = before(campaign)
      Objects(
        own.ids,
        own.written,
        earlier.map(own.ids -- _.ids),
        earlier.fold(_ => Vector.empty, _.missing)
      )
    })

  /** What the years before the campaign's tell, when some file of theirs has an id. */
  private def before(campaign: Campaign): Either[ReadError, Earlier] =
    listed(campaign).map(_.filter(_ < campaign.year)).flatMap { years =>
      val (unread, found) = years
        .map(year => photos(campaign, year).map(of => year -> of.fold(Set.empty)(_.ids)))
        .partitionMap(identity)
      val withIds = found.filter((_, ids) => ids.nonEmpty).toMap
      val none =
        s"no file with objects of ${campaign.name} for a year before ${campaign.year.toString}"
      unread.headOption
        .orElse(Option.when(withIds.isEmpty)(problem(campaign.folder, none)))
        .toLeft(
          Earlier(
            withIds.values.flatten.toSet,
            (years.min until campaign.year).filterNot(withIds.contains).toVector
          )
        )
    }

  /** What the file of a year has; `None` when there is none. */
  private def photos(campaign: Campaign, year: Int): Either[ReadError, Option[Photos]] =
    val file = fileOf(campaign, year)
    read.getOrElseUpdate(file.toAbsolutePath.normalize, photosIn(file))

private[metrics] object WlxCache:

  private val IdColumn = "monument_id"
  private val IdSeparator = ';'
  private val ByteOrderMark = '\uFEFF'

  /** How many characters tell whether a file has something after the mark. */
  private val MarkAndNext = 2

  /** The ids in a file, and when it was last changed. */
  private final case class Photos(ids: Set[String], written: Instant)

  /** The ids of the years before, and those of these years that tell none. */
  private final case class Earlier(ids: Set[String], missing: Vector[Int])

  /** A title may start with any character, so nothing is a comment. A blank line is not skipped, so
    * that a file of nothing else has a header, without the column.
    */
  private val Options = ReadOptions(None, false)
  private val Columns = Vector(Field.optionalText(IdColumn).requireColumn)

  /** The files that tell of the campaign, as they are now: those of its year and before. */
  def files(campaign: Campaign): Vector[Path] =
    listed(campaign)
      .getOrElse(Vector.empty)
      .filter(_ <= campaign.year)
      .map(fileOf(campaign, _))

  /** `error` with its file by the name alone, for a report. */
  def byName(error: ReadError): ReadError =
    error.copy(file = Option(Path.of(error.file).getFileName).fold("")(_.toString))

  private def fileOf(campaign: Campaign, year: Int): Path =
    campaign.folder.resolve(s"${campaign.name}-${year.toString}-images.csv")

  /** The years that have a file, ascending. */
  private def listed(campaign: Campaign): Either[ReadError, Vector[Int]] =
    val OfYear = s"${Regex.quote(campaign.name)}-(\\d{4})-images\\.csv".r
    try
      val names = Using.resource(Files.list(campaign.folder))(
        _.iterator.asScala.map(_.getFileName.toString).toVector
      )
      Right(names.collect { case OfYear(year) => year.toInt }.sorted)
    catch
      case _: (IOException | UncheckedIOException) =>
        Left(problem(campaign.folder, "wlx's folder cannot be listed"))

  private def photosIn(file: Path): Either[ReadError, Option[Photos]] =
    try
      // Before it is read, so that a change meanwhile makes it no newer than it is.
      val written = Files.getLastModifiedTime(file).toInstant
      idsIn(file).map(ids => Some(Photos(ids, written)))
    catch
      case _: NoSuchFileException                  => Right(None)
      case _: (IOException | UncheckedIOException) => Left(unreadable(file))

  private def idsIn(file: Path): Either[ReadError, Set[String]] =
    Using.resource(Files.newBufferedReader(file, UTF_8)) { in =>
      // `Csv` asks no header of an empty file.
      if isEmpty(in) then Left(noColumn(file))
      else
        Csv
          .records(in, file.toString, Columns, Options)(
            _.flatMap(_.cells.getOrElse(IdColumn, "").split(IdSeparator))
              .map(_.trim)
              .filter(_.nonEmpty)
              .toSet
          )
          .left
          .map(withoutQuoting)
    }

  private def unreadable(file: Path): ReadError =
    problem(file, "wlx's file of the contest's photos cannot be read")

  /** Whether nothing is in the file but, perhaps, a byte-order mark. */
  private def isEmpty(in: BufferedReader): Boolean =
    in.mark(MarkAndNext)
    val first = in.read()
    val start = if first == ByteOrderMark then in.read() else first
    in.reset()
    start < 0

  /** Of a file without a header the first row is read as one, so a name in it may be an account's.
    */
  private def withoutQuoting(error: ReadError): ReadError = error.column match
    case Some(IdColumn) => error
    case Some(_) => error.copy(column = None, message = "the header has two columns of one name")
    case None    => error.copy(message = "not a CSV file")

  private def noColumn(file: Path): ReadError =
    ReadError(file.toString, None, Some(IdColumn), s"the header has no $IdColumn column")

  private def problem(file: Path, message: String): ReadError =
    ReadError(file.toString, None, None, message)
