package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.{BufferedReader, IOException, UncheckedIOException}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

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

/** The ids of the objects that a campaign's photos show. `first` are those that no earlier year's
  * photos do, or why that cannot be told, and `missing` the years without a file since the oldest
  * one: what was pictured in them is among the `first` too.
  */
final case class Objects(
    pictured: Set[String],
    first: Either[ReadError, Set[String]],
    missing: Vector[Int]
)

/** Reads what wlx keeps of its campaigns: a CSV file of the photos for each year. Each file is read
  * once, so that all that is asked of one cache is told of the same files. They name accounts, and
  * no error quotes anything of them. It is for one thread.
  */
final class WlxCache:
  import WlxCache.*

  private val read = mutable.Map.empty[Path, Either[ReadError, Set[String]]]

  /** The ids in the file of the campaign's year; it opens no other file. */
  def pictured(campaign: Campaign): Either[ReadError, Set[String]] = ids(campaign, campaign.year)

  /** The objects of the campaign, by the files of its year and of all years before. */
  def objects(campaign: Campaign): Either[ReadError, Objects] =
    pictured(campaign).map { own =>
      val earlier = yearsBefore(campaign)
      val before = earlier.flatMap { years =>
        val (unread, found) = years.map(ids(campaign, _)).partitionMap(identity)
        unread.headOption.toLeft(found.flatten.toSet)
      }
      val years = earlier.getOrElse(Vector.empty)
      val missing = years.headOption.fold(Vector.empty)(oldest =>
        (oldest until campaign.year).filterNot(years.contains).toVector
      )
      Objects(own, before.map(own -- _), missing)
    }

  private def ids(campaign: Campaign, year: Int): Either[ReadError, Set[String]] =
    val file = fileOf(campaign, year)
    read.getOrElseUpdate(file.toAbsolutePath.normalize, idsIn(file))

private[metrics] object WlxCache:

  private val IdColumn = "monument_id"
  private val IdSeparator = ';'

  /** A title may start with any character, so nothing is a comment. */
  private val Options = ReadOptions(None, true)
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

  /** The years before the campaign's that have a file, at least one. */
  private def yearsBefore(campaign: Campaign): Either[ReadError, Vector[Int]] =
    listed(campaign)
      .map(_.filter(_ < campaign.year))
      .filterOrElse(
        _.nonEmpty,
        problem(
          campaign.folder,
          s"no file of ${campaign.name} for a year before ${campaign.year.toString}"
        )
      )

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

  private def idsIn(file: Path): Either[ReadError, Set[String]] =
    try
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
    catch
      case _: (IOException | UncheckedIOException) =>
        Left(problem(file, "wlx's file of the contest's photos cannot be read"))

  private def isEmpty(in: BufferedReader): Boolean =
    in.mark(1)
    val first = in.read()
    in.reset()
    first < 0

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
