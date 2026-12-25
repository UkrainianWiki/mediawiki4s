package ua.org.wikimedia.mediawiki4s.bots.topics

import java.nio.file.Path
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryGraph
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpError, DumpFolder, DumpRun, DumpTable}

/** Where the runs of the wikis' database dumps are: the site or a folder. */
trait Runs:

  /** The days of the runs of `wiki`, the newest first. */
  def dates(wiki: String): Vector[LocalDate]

  /** The run of `date`; `None` when it is not there. */
  def open(wiki: String, date: LocalDate): Option[DumpRun]

  /** The newest run that has the tables a graph is read from today. A run without one of them is
    * passed over, an older one that needs no `linktarget` too: that is opened by its date.
    */
  def newest(wiki: String): Option[DumpRun]

  /** Whether a graph is made again though one of the same day is kept: the files of a folder are
    * whatever a person put there.
    */
  def remade: Boolean

object Runs:

  /** The runs of the site that `dumps` reads. */
  def site(dumps: DatabaseDumps): Runs = new Runs:
    def dates(wiki: String): Vector[LocalDate] = dumps.runs(wiki)
    def open(wiki: String, date: LocalDate): Option[DumpRun] = opened(dumps.run(wiki, date))
    def newest(wiki: String): Option[DumpRun] = dumps.latest(wiki, CategoryGraph.Tables)
    val remade: Boolean = false

  /** The runs whose files are in `path`, laid out as at the dumps' site; nothing is asked of the
    * network. The SHA-1s are compared, so that a graph made of a run with its status is one of
    * checked files.
    */
  def in(path: Path): Runs = new Runs:
    private val folder = DumpFolder(path, true)
    val remade: Boolean = true
    def dates(wiki: String): Vector[LocalDate] = folder.runs(wiki)
    def open(wiki: String, date: LocalDate): Option[DumpRun] = opened(folder.run(wiki, date))
    def newest(wiki: String): Option[DumpRun] =
      dates(wiki).iterator.flatMap(open(wiki, _)).find(has(_, CategoryGraph.Tables))

  private def opened(run: => DumpRun): Option[DumpRun] =
    try Some(run)
    catch case _: DumpError.NoFile => None

  private[topics] def has(run: DumpRun, tables: Set[DumpTable]): Boolean =
    tables.forall(table => run.tables.contains(table.tableName))
