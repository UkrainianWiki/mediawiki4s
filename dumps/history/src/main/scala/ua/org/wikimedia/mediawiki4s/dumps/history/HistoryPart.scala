package ua.org.wikimedia.mediawiki4s.dumps.history

import java.nio.file.Path
import java.time.YearMonth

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

object PartSpan:

  private val AllTimeText = "all-time"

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

object PartName:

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
  *   the file's length in bytes, as the site lists it; `None` for a file of a folder, and when the
  *   site gives none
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
final class HistoryPart private[history] (val name: PartName, private[history] val path: Path)
