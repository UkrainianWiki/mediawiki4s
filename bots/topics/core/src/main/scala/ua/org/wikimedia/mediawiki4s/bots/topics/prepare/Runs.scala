package ua.org.wikimedia.mediawiki4s.bots.topics.prepare

import java.nio.file.Path
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.dumps.*
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryGraph

/** What is known of the files that a graph was made of. */
enum Checking:

  /** They were checked against their run's status. */
  case Checked

  /** They lay in a mounted copy of the site with their run's status, where nobody can make them
    * better and only their sizes are compared with it.
    */
  case Mounted

  /** Nothing is known: their run had no status, in a mounted copy too. */
  case Unchecked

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

  /** Whether the files are those of a mounted copy of the site. */
  def mounted: Boolean

  /** Whether a kept graph whose files are as `checking` says is as good as one made of these runs:
    * one of a mounted copy only where the runs are such a copy, one of which nothing is known
    * never.
    */
  final def matches(checking: Checking): Boolean = checking match
    case Checking.Checked   => true
    case Checking.Mounted   => mounted
    case Checking.Unchecked => false

  /** What a graph of `run`, one of these, is remembered as. */
  final def checking(run: DumpRun): Checking =
    if !run.described then Checking.Unchecked
    else if mounted then Checking.Mounted
    else Checking.Checked

object Runs:

  /** The runs of `source`: the site, asked with `http`, or a mounted copy of it. */
  def of(http: Http, source: DumpSource): Runs =
    val dumps = DatabaseDumps(http, source)
    source match
      case _: DumpSource.Site   => site(dumps)
      case _: DumpSource.Folder => Asked(dumps, true)

  /** The runs of the site that `dumps` reads. */
  def site(dumps: DatabaseDumps): Runs = Asked(dumps, false)

  private final class Asked(dumps: DatabaseDumps, val mounted: Boolean) extends Runs:
    def dates(wiki: String): Vector[LocalDate] = dumps.runs(wiki)
    def open(wiki: String, date: LocalDate): Option[DumpRun] = opened(dumps.run(wiki, date))
    def newest(wiki: String): Option[DumpRun] = dumps.latest(wiki, CategoryGraph.Tables)
    val remade: Boolean = false

  /** The runs whose files a person put in `path`, laid out as at the dumps' site; nothing is asked
    * of the network. The SHA-1s are compared, so that a graph made of a run with its status is one
    * of checked files.
    */
  def in(path: Path): Runs = new Runs:
    private val folder = DumpFolder(path, true)
    val remade: Boolean = true
    val mounted: Boolean = false
    def dates(wiki: String): Vector[LocalDate] = folder.runs(wiki)
    def open(wiki: String, date: LocalDate): Option[DumpRun] = opened(folder.run(wiki, date))
    def newest(wiki: String): Option[DumpRun] =
      dates(wiki).iterator.flatMap(open(wiki, _)).find(has(_, CategoryGraph.Tables))

  private def opened(run: => DumpRun): Option[DumpRun] =
    try Some(run)
    catch case _: DumpError.NoFile => None

  private[topics] def has(run: DumpRun, tables: Set[DumpTable]): Boolean =
    tables.forall(table => run.tables.contains(table.tableName))
