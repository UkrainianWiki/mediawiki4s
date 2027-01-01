package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{Files, Path}
import java.time.{Instant, LocalDate}

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import upickle.default.{ReadWriter, macroRW, readwriter}

/** What `prepare` read for the list of a year, kept so that the list is made without the network.
  * Nothing that the sources named is left out: what gives no row is named beside the people.
  *
  * @param year
  *   of the list
  * @param made
  *   when the reading started
  * @param withoutItem
  *   the named pages without an item
  * @param unconfirmed
  *   the pages of uk.wikisource that the search named and their text does not confirm
  * @param missing
  *   the named items that give no person
  * @param unread
  *   the deletion requests of Commons whose page could not be read
  */
final case class Prepared(
    year: Int,
    made: Instant,
    people: Vector[Person],
    withoutItem: Vector[PageTitle],
    unconfirmed: Vector[PageTitle],
    missing: Vector[EntityId],
    leads: Vector[Lead],
    unread: Vector[PageTitle]
)

object Prepared:

  private given ReadWriter[EntityId] = readwriter[String].bimap[EntityId](
    _.value,
    text =>
      EntityId.parse(text).getOrElse(throw IllegalArgumentException(s"$text is not an entity id"))
  )
  private given ReadWriter[PageTitle] = readwriter[String].bimap[PageTitle](_.value, PageTitle(_))
  private given ReadWriter[Instant] =
    readwriter[String].bimap[Instant](_.toString, Instant.parse(_))
  private given ReadWriter[Named] = macroRW
  private given ReadWriter[DeathDate] = macroRW
  private given ReadWriter[LocalDate] =
    readwriter[String].bimap[LocalDate](_.toString, LocalDate.parse(_))
  private given ReadWriter[Tie] = ReadWriter.derived
  private given ReadWriter[Source] = ReadWriter.derived
  private given ReadWriter[Person] = macroRW
  private given ReadWriter[LeadKind] = ReadWriter.derived
  private given ReadWriter[Lead] = macroRW
  private given ReadWriter[Prepared] = macroRW

  private val Folder = Path.of("mediawiki4s", "public-domain")
  private val FileName = "prepared.json"
  private val PartialSuffix = ".partial"

  /** The run of `year` under `cache`, the user's cache folder. */
  def file(cache: Path, year: Int): Path =
    cache.resolve(Folder).resolve(year.toString).resolve(FileName)

  /** Writes `prepared` through a partial file beside `file`, so that `file` is there whole or not
    * at all; an earlier run in it is replaced.
    */
  def save(prepared: Prepared, file: Path): Unit =
    val folder = file.toAbsolutePath.getParent
    Files.createDirectories(folder): Unit
    val partial = Files.createTempFile(folder, FileName, PartialSuffix)
    try
      Files.writeString(partial, upickle.default.write(prepared), UTF_8): Unit
      Files.move(partial, file, ATOMIC_MOVE, REPLACE_EXISTING): Unit
    finally Files.deleteIfExists(partial): Unit

  /** The run of `year` kept in `file`, or why there is none to use. */
  def load(file: Path, year: Int): Either[String, Prepared] =
    if !Files.exists(file) then Left(s"no prepared run at ${file.toString}")
    else
      try
        val prepared = upickle.default.read[Prepared](Files.readString(file, UTF_8))
        Either.cond(
          prepared.year == year,
          prepared,
          s"${file.toString} holds the run of ${prepared.year.toString}, not of ${year.toString}"
        )
      catch
        case error: IOException => Left(unreadable(file, error))
        case NonFatal(error)    => Left(unreadable(file, error))

  private def unreadable(file: Path, error: Throwable): String =
    s"${file.toString} cannot be read: ${error.getClass.getSimpleName}"
