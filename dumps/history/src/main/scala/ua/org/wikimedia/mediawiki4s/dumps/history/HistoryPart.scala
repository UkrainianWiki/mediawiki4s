package ua.org.wikimedia.mediawiki4s.dumps.history

import java.io.{FilterInputStream, InputStream}
import java.nio.file.{Files, NoSuchFileException, Path}
import java.time.{Instant, LocalDate, YearMonth, ZoneOffset}

import scala.annotation.tailrec
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, FolderFiles, SiteLayout}

/** The time whose events one file of a wiki holds. The site splits the largest wikis by month,
  * others by year, and gives the rest one file.
  */
enum PartSpan:
  case AllTime
  case OfYear(year: Int)
  case OfMonth(month: YearMonth)

  /** The span as a file's name has it: `all-time`, `2025` or `2025-03`. */
  def text: String = this match
    case AllTime        => PartSpan.AllTimeText
    case OfYear(year)   => year.toString
    case OfMonth(month) => month.toString

  /** Whether the span, in UTC, shares any instant with the time from `from` on and before `until`:
    * whether its file may hold edits of that time. [[AllTime]] shares one with every time; a time
    * that is empty or ends before it starts shares none.
    */
  def overlaps(from: Instant, until: Instant): Boolean =
    def shares(first: LocalDate, next: LocalDate): Boolean =
      from.isBefore(PartSpan.start(next)) && until.isAfter(PartSpan.start(first))
    from.isBefore(until) && (this match
      case AllTime        => true
      case OfYear(year)   => shares(LocalDate.of(year, 1, 1), LocalDate.of(year + 1, 1, 1))
      case OfMonth(month) => shares(month.atDay(1), month.plusMonths(1).atDay(1)))

object PartSpan:

  private val AllTimeText = "all-time"

  private def start(day: LocalDate): Instant = day.atStartOfDay(ZoneOffset.UTC).toInstant

  /** The span `text` names; `None` for anything but the three forms of [[PartSpan.text]]. */
  def parse(text: String): Option[PartSpan] =
    if text == AllTimeText then Some(AllTime)
    else if text.matches("[0-9]{4}") then text.toIntOption.map(OfYear(_))
    else HistoryVersion.monthOf(text).map(OfMonth(_))

/** Which file of the edit history: its version, the wiki by its database's name (`ukwiki`,
  * `DatabaseDumps.database`) and the span of time.
  */
final case class PartName(version: HistoryVersion, database: String, span: PartSpan):

  /** The file's name at the site: `2026-11.ukwiki.2025.tsv.bz2`. */
  def fileName: String = s"${version.text}.$database.${span.text}.tsv.bz2"

  /** Where the file lies under the root of the dumps; `None` for a name that no file of the site
    * has, which could lead out of the folder.
    */
  private[mediawiki4s] def place: Option[Vector[String]] =
    for
      _ <- PartName.parse(fileName).filter(_ == this)
      folder <- PartName.folder(version, database)
    yield folder :+ fileName

object PartName:

  /** The folder of the files of `database` in `version`, under the root of the dumps; `None` for a
    * database that names no folder, as that of a mistyped wiki may.
    */
  private[history] def folder(version: HistoryVersion, database: String): Option[Vector[String]] =
    Option.when(SiteLayout.isName(database))(SiteLayout.History ++ Vector(version.text, database))

  private val FileName = """([^.]+)\.([a-z0-9_]+)\.([^.]+)\.tsv\.bz2""".r

  /** The part whose [[PartName.fileName]] is exactly `text`; `None` for any other name, so for
    * every one that leads out of a folder.
    */
  private[history] def parse(text: String): Option[PartName] = text match
    case FileName(month, database, time) =>
      for
        version <- HistoryVersion.parse(month)
        span <- PartSpan.parse(time)
        name = PartName(version, database, span)
        if name.fileName == text
      yield name
    case _ => None

/** A part and what its listing says of it.
  *
  * @param size
  *   the file's length in bytes, as the site lists it or as the file in the folder has it; `None`
  *   when the site gives none
  */
final case class PartFile(name: PartName, size: Option[Long])

object PartFile:

  /** Those of `files` that are of `version` and `database`, each once, in the order of time. */
  private[history] def of(
      files: Vector[PartFile],
      version: HistoryVersion,
      database: String
  ): Vector[PartFile] =
    files
      .filter(file => file.name.version == version && file.name.database == database)
      .distinctBy(_.name)
      .sortBy(_.name.fileName)

/** One file of the edit history, whole, on this computer. */
final class HistoryPart private[history] (val name: PartName, private[history] val path: Path):

  /** The file's length in bytes as it is now; [[DumpError.NoFile]] when it is gone. */
  def size: Long =
    try Files.size(path)
    catch case _: NoSuchFileException => throw DumpError.NoFile(path.toString)

  /** Gives `use` the edits saved from `from` on and before `until`, in the order of time, on the
    * caller's thread, and tells how many there were. The file is streamed and read only up to the
    * first row at or after `until`; what follows is not looked at. Of a row outside the span only
    * the number of its columns, its wiki, its time and the order are checked.
    *
    * A deleted revision is counted and not given: [[edits]] gives those too. A file that is cut
    * short or corrupt, a row of another layout and one earlier than a row before it are
    * [[DumpError.Damaged]], naming the file's place; `use` may have been given rows from before the
    * damage, which are then not all there are. A file that is gone is [[DumpError.NoFile]]. A
    * failure to read the file and one of `use` stay what they are. `from` after `until` is an
    * `IllegalArgumentException`, before the file is opened.
    *
    * When the thread is interrupted the read ends with an `InterruptedException`, and the thread's
    * interrupt is then cleared. It looks for one each time it unpacks more of the file, so `use`
    * may still be given the rows unpacked before.
    */
  def revisions(from: Instant, until: Instant)(use: RevisionRow => Unit): HistoryRead =
    revisions(from, until, _ => ())(use)

  /** The same, telling `seen` how many bytes of the file, as it lies packed, are read so far: at
    * most once for each 64 KiB. It comes to [[size]] when the read goes to the file's end, and to
    * less when the span ends before. A failure of `seen` ends the read and stays what it is.
    */
  def revisions(from: Instant, until: Instant, seen: Long => Unit)(
      use: RevisionRow => Unit
  ): HistoryRead = read(from, until, seen, None)(use)

  /** The same in one pass with the deleted edits: `standing` is given what [[revisions]] gives, and
    * `deleted` those edits that it only counts, both in the one order of time. A value of a deleted
    * edit that does not read is then [[DumpError.Damaged]] too. A failure of either function stays
    * what it is.
    */
  def edits(from: Instant, until: Instant)(
      standing: RevisionRow => Unit,
      deleted: DeletedRow => Unit
  ): HistoryRead = edits(from, until, _ => ())(standing, deleted)

  /** The same, telling `seen` how much of the file is read, as [[revisions]] does. */
  def edits(from: Instant, until: Instant, seen: Long => Unit)(
      standing: RevisionRow => Unit,
      deleted: DeletedRow => Unit
  ): HistoryRead = read(from, until, seen, Some(deleted))(standing)

  private def read(
      from: Instant,
      until: Instant,
      seen: Long => Unit,
      deleted: Option[DeletedRow => Unit]
  )(standing: RevisionRow => Unit): HistoryRead =
    if from.isAfter(until) then
      throw IllegalArgumentException(
        s"a span from ${from.toString} to ${until.toString} ends before it starts"
      )
    val file =
      try FolderFiles.open(path)
      catch case _: NoSuchFileException => throw DumpError.NoFile(path.toString)
    HistoryPart.read(this, HistoryPart.Counted(file, seen), from, until, deleted)(standing)

private[history] object HistoryPart:

  /** `file`, telling `seen` how many bytes were read of it so far, at each read of many. */
  final class Counted(file: InputStream, seen: Long => Unit) extends FilterInputStream(file):
    // The state of a stream.
    // scalafix:off DisableSyntax.var
    private var total = 0L
    // scalafix:on DisableSyntax.var

    override def read(into: Array[Byte], from: Int, length: Int): Int =
      val read = super.read(into, from, length)
      if read > 0 then
        total += read
        seen(total)
      read

  /** [[HistoryPart.revisions]] of `part`, whose file is open as `file`, which is closed, and
    * [[HistoryPart.edits]] when there is a function for the `deleted` ones.
    */
  def read(
      part: HistoryPart,
      file: InputStream,
      from: Instant,
      until: Instant,
      deleted: Option[DeletedRow => Unit] = None
  )(standing: RevisionRow => Unit): HistoryRead =
    Using.resource(file) { in =>
      val rows = PackedRows(in, part)

      def inside(at: Instant): Boolean = !at.isBefore(from) && at.isBefore(until)

      @tailrec
      def loop(last: Instant, read: HistoryRead): HistoryRead =
        if !rows.next() then read
        else
          val line = RowReader.read(rows.bytes, rows.start, rows.end, rows.number, part)(inside)
          line.time match
            case None                           => loop(last, read)
            case Some(at) if at.isBefore(last)  => throw RowReader.early(part, rows.number)
            case Some(at) if at.isBefore(from)  => loop(at, read)
            case Some(at) if at.isBefore(until) => loop(at, counted(line, read))
            case Some(_)                        => read

      def counted(line: RowReader.Line, read: HistoryRead): HistoryRead = line match
        case RowReader.Line.Revision(row) =>
          standing(row)
          read.copy(revisions = read.revisions + 1)
        case RowReader.Line.Deleted(_, row) =>
          deleted.foreach(_(row()))
          read.copy(deleted = read.deleted + 1)
        case RowReader.Line.Other(_) | RowReader.Line.Outside(_) => read

      loop(Instant.MIN, HistoryRead(0, 0))
    }

/** How many edits a read gave.
  *
  * @param revisions
  *   the edits given that stand
  * @param deleted
  *   the deleted edits of the same time, which [[HistoryPart.revisions]] leaves out and
  *   [[HistoryPart.edits]] gives
  */
final case class HistoryRead(revisions: Long, deleted: Long)
