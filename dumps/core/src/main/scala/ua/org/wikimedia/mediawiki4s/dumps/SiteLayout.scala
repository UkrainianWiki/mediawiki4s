package ua.org.wikimedia.mediawiki4s.dumps

import java.nio.file.Path
import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE

import sttp.model.Uri

/** Where each file of the dumps lies under a root, the same at the dumps' site
  * (https://dumps.wikimedia.org), in a copy of it and in a folder of downloads. A path is its
  * parts, which [[in]] puts under a folder and [[at]] under an address:
  * {{{
  * {db}/{yyyyMMdd}/dumpstatus.json
  * {db}/{yyyyMMdd}/{db}-{yyyyMMdd}-{table}.sql.gz
  * {db}/{yyyyMMdd}/{db}-{yyyyMMdd}-siteinfo-namespaces.json.gz
  * wikidatawiki/entities/{yyyyMMdd}/wikidata-{yyyyMMdd}-all.json.bz2
  * other/mediawiki_history/{version}/{db}/{file}
  * other/pageview_complete/{path of DumpFile}
  * other/mediawiki_content_current/{db}/{yyyy-MM-dd}/xml/bzip2/{file}
  * }}}
  */
private[mediawiki4s] object SiteLayout:

  /** The name of a run's status. */
  val StatusName: String = "dumpstatus.json"

  /** The end of the name of a table's file. */
  val TableSuffix: String = ".sql.gz"

  /** The folder of the edit history files. */
  val History: Vector[String] = Vector("other", "mediawiki_history")

  /** The folder of the page view files. */
  val Pageviews: Vector[String] = Vector("other", "pageview_complete")

  /** The folder of the content files, which have the text of every page. */
  val Content: Vector[String] = Vector("other", "mediawiki_content_current")

  /** The folder of the content files of the run of `date`. */
  def content(database: String, date: LocalDate): Vector[String] =
    Content ++ Vector(database, date.toString, "xml", "bzip2")

  /** The folder of the run of `date`. */
  def run(database: String, date: LocalDate): Vector[String] =
    Vector(database, date.format(BASIC_ISO_DATE))

  /** The status of the run of `date`. */
  def status(database: String, date: LocalDate): Vector[String] =
    run(database, date) :+ StatusName

  /** The file of the table `name` of the run of `date`. */
  def table(database: String, date: LocalDate, name: String): Vector[String] =
    val folder = run(database, date)
    folder :+ s"${filePrefix(folder)}$name$TableSuffix"

  /** The file of all items and properties of Wikidata of the day `date`. */
  def entities(date: LocalDate): Vector[String] =
    val day = date.format(BASIC_ISO_DATE)
    Vector("wikidatawiki", "entities", day, s"wikidata-$day-all.json.bz2")

  /** What the names of the files of the run in the folder `run` start with: `{db}-{yyyyMMdd}-`. */
  def filePrefix(run: Vector[String]): String = run.mkString("", "-", "-")

  /** The file or folder of `parts` under the folder `root`. A part that is not one name, and so
    * could lead out of `root`, is refused as [[DumpError.Damaged]].
    */
  def in(root: Path, parts: Vector[String]): Path = parts.map(plain).foldLeft(root)(_.resolve(_))

  /** The address of `parts` under `root`; a part is refused as [[in]] does. */
  def at(root: Uri, parts: Vector[String]): Uri = root.addPath(parts.map(plain))

  /** What separates the parts of a path on some system, and the character that no name can have. */
  private val Forbidden = Set('/', '\\', '\u0000')

  /** Whether `part` is the name of one file or folder, which leads nowhere else. */
  def isName(part: String): Boolean =
    part.nonEmpty && part != "." && part != ".." && !part.exists(Forbidden)

  private def plain(part: String): String =
    if !isName(part) then throw DumpError.Damaged(s"'$part' is not the name of a file or a folder")
    part
