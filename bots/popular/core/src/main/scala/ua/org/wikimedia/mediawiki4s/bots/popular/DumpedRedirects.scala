package ua.org.wikimedia.mediawiki4s.bots.popular

import java.io.IOException
import java.nio.file.FileSystemException
import java.time.{Duration, Instant, LocalDate, ZoneOffset}
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}

import sttp.client4.SttpClientException
import ua.org.wikimedia.mediawiki4s.dumps.*
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** A wiki's `page` and `redirect` tables in its database dumps. */
trait DumpTables:

  /** The day of the newest run that has both tables; `None` when there is none. A newer run that
    * does not list one of them at all fails as [[DumpError.NoTable]].
    */
  def latestRun(): Option[LocalDate]

  /** Gives `use` every row of the `redirect` table of the run of `run`, and gives their count. */
  def redirects(run: LocalDate)(use: RedirectRow => Unit): Long

  /** Gives `use` every row of the `page` table of the run of `run`, and gives their count. */
  def pages(run: LocalDate)(use: PageRow => Unit): Long

object DumpTables:

  /** The tables of `wiki` in Wikimedia's dumps, read through `dumps`. The run `latestRun` found is
    * kept, so that its tables are read without asking for its status again.
    */
  def apply(dumps: DatabaseDumps, wiki: String): DumpTables = new DumpTables:
    private val found = AtomicReference(Option.empty[DumpRun])

    def latestRun(): Option[LocalDate] =
      val latest = PageIndex.latest(dumps, wiki)
      found.set(latest)
      latest.map(_.date)

    def redirects(run: LocalDate)(use: RedirectRow => Unit): Long =
      PageIndex.redirects(of(run))(use)

    def pages(run: LocalDate)(use: PageRow => Unit): Long = PageIndex.pages(of(run))(use)

    private def of(date: LocalDate): DumpRun =
      found.get.filter(_.date == date).getOrElse(dumps.run(wiki, date))

/** How the redirects were read, for the operator. */
enum RedirectStep:

  /** The run of `run` held `redirects` rows of its redirect table and `pages` of its page table. */
  case FromDump(run: LocalDate, redirects: Long, pages: Long)

  /** The changes since `since`: `removed` pages may no longer be redirects, `redirects` are. */
  case ChangedSince(since: Instant, removed: Int, redirects: Int)

  /** `entries` log entries since `since` are hidden from the reader: what they changed is not read
    * (in practice removed vandalism, a page whose title or text was suppressed).
    */
  case HiddenChanges(since: Instant, entries: Int)

  /** The wiki has no dump of its tables: the API is read. */
  case NoDump

  /** The newest dump, of `run`, is older than the recent changes reach: the API is read. */
  case DumpTooOld(run: LocalDate)

  /** The dump could not be read (`why`): the API is read. */
  case DumpUnreadable(why: String)

  /** Of the `targets` that the wiki's redirects name, the dump's tables tell where `settled` lead.
    */
  case Known(settled: Int, targets: Int)

  /** Of the titles to resolve, `offline` were resolved from the dump's tables, `asked` asked. */
  case ResolvedOffline(offline: Int, asked: Int)

/** `directory` with its redirect list read from the wiki's newest database dump: every redirect
  * into the article namespace in the dump's `redirect` table, with the changes since a day before
  * the run began applied ([[PageDirectory.redirectChangesSince]]: the pages no longer redirects
  * taken out, then every page that is a redirect now put in with its own title, which leads through
  * it to its target when it is resolved), so the list is the wiki's as it is today. One download
  * and a few dozen requests instead of one request per 500 redirects (5,000 with `apihighlimits`).
  * The run's `page` table, of the article namespace, with its `redirect` table resolves offline the
  * titles whose way the tables finish and no change since touched ([[DumpedTitles]]); the others
  * are asked of `directory`.
  *
  * Without a dump, with one older than [[DumpedRedirects.Reach]] (the recent changes would not
  * reach back to it), when the newest run does not list one of the two tables (no older run is
  * taken in its place), or with a dump that cannot be read (its site failing or out of reach, or a
  * folder's file or listing that may not be read, included), `directory`'s own list is read, with
  * the changes since [[RedirectChanges.Overlap]] before its read began, and every title is asked. A
  * change hidden from the reader is not read and is counted. Each step is told to `told`, and how
  * far the dump's tables are read to `advanced`;
  * `mainPage` is the wiki's main page, as it names it.
  */
final class DumpedRedirects(
    directory: PageDirectory,
    tables: DumpTables,
    mainPage: () => PageTitle,
    now: () => Instant,
    told: RedirectStep => Unit,
    advanced: Progress => Unit
) extends PageDirectory:
  import DumpedRedirects.*

  /** The dump's titles, once the list has come from the dump. */
  private val offline = AtomicReference(Option.empty[DumpedTitles])

  def redirectTargets(): RedirectTargets =
    val read = now()
    dumped(read) match
      case Right(fromDump) => fromDump
      case Left(step)      =>
        told(step)
        val listed = directory.redirectTargets()
        listed.updated(changesSince(listed.readAt.minus(RedirectChanges.Overlap)), now())

  /** Those of `titles` that the tables of the dump the list came from settle, none before the list
    * has been read or when it came from the wiki.
    */
  override def known(titles: Vector[PageTitle]): Map[PageTitle, Resolution] =
    val settled = offline.get.fold(Map.empty)(resolvedBy(_, titles))
    if settled.nonEmpty then told(RedirectStep.Known(settled.size, titles.size))
    settled

  private def resolvedBy(
      dump: DumpedTitles,
      titles: Vector[PageTitle]
  ): Map[PageTitle, Resolution] =
    titles.flatMap(title => dump.resolve(title).map(title -> _)).toMap

  def resolve(titles: Vector[PageTitle]): Map[PageTitle, Resolution] =
    offline.get.fold(directory.resolve(titles)) { dump =>
      val known = resolvedBy(dump, titles)
      val asked = titles.filterNot(known.contains)
      if known.nonEmpty then told(RedirectStep.ResolvedOffline(known.size, asked.size))
      if asked.isEmpty then known else known ++ directory.resolve(asked)
    }

  def lookup(ids: Vector[PageId]): Map[PageId, PageNow] = directory.lookup(ids)

  def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] =
    directory.redirectsOf(ids)

  def redirectChangesSince(since: Instant): RedirectChanges = changesSince(since)

  /** The list from the dump with the changes since, or why the API's is read. */
  private def dumped(readAt: Instant): Either[RedirectStep, RedirectTargets] =
    try
      tables.latestRun() match
        case None => Left(RedirectStep.NoDump)
        case Some(run) if Duration.between(startOf(run), readAt).compareTo(Reach) > 0 =>
          Left(RedirectStep.DumpTooOld(run))
        case Some(run) =>
          val builder = RedirectTargets.builder(readAt, RedirectSource.Dump(run))
          val index = PageIndex.builder()
          advanced(Progress(Phase.Redirects, 0, None))
          val last = AtomicLong(0)
          val redirects = tables.redirects(run) { row =>
            index.addRedirect(row)
            last.set(math.max(last.get, row.from.value))
            if row.namespace == Namespace.Main && row.interwiki.isEmpty then
              builder.add(row.from, row.title.inMain)
          }
          // The page table comes in the order of its ids, and redirects are made all the time, so
          // the last redirect's id is close to the last page's.
          val read = Progress.meter(Phase.Redirects, last.get, advanced)
          val pages = tables.pages(run) { row =>
            read(row.id.value)
            if row.namespace == Namespace.Main then index.addPage(row)
          }
          told(RedirectStep.FromDump(run, redirects, pages))
          val changes = changesSince(startOf(run).minus(Margin))
          offline.set(Some(DumpedTitles(index.result(), changes, mainPage())))
          Right(builder.result().updated(changes, readAt))
    catch
      case e: DumpError => Left(RedirectStep.DumpUnreadable(e.getMessage))
      case e: SttpClientException if !Http.interrupted(e) =>
        Left(
          RedirectStep.DumpUnreadable(
            s"the dumps' site was not reached (${e.getClass.getSimpleName})"
          )
        )
      // Of a folder of dumps.
      case e: IOException if !Http.interrupted(e) => Left(RedirectStep.DumpUnreadable(unread(e)))

  /** The changes since `since`, told, a hidden part counted. */
  private def changesSince(since: Instant): RedirectChanges =
    val changes = directory.redirectChangesSince(since)
    if changes.hidden > 0 then told(RedirectStep.HiddenChanges(since, changes.hidden))
    told(RedirectStep.ChangedSince(since, changes.removed.size, changes.redirects.size))
    changes

object DumpedRedirects:

  /** Which file or folder could not be read, where the system names it, and the class of what made
    * the read fail.
    */
  private def unread(error: IOException): String = error match
    case named: FileSystemException if Option(named.getFile).isDefined =>
      val reason = Option(named.getCause).getOrElse(named)
      s"${named.getFile} cannot be read (${reason.getClass.getSimpleName})"
    case other => s"a file cannot be read (${other.getClass.getSimpleName})"

  /** How long before its run's day the changes are read: a page's row is read during the run, which
    * may take more than its day, and a change read twice does no harm.
    */
  private val Margin = Duration.ofDays(1)

  /** How old a dump's run may be: two days less than the 30 days of recent changes Wikimedia's
    * wikis keep (`$wgRCMaxAge`), so the changes since a day before the run are all there.
    */
  val Reach: Duration = Duration.ofDays(28)

  /** A run's day as an instant: its tables were read during the run, after this. */
  private def startOf(run: LocalDate): Instant = run.atStartOfDay().toInstant(ZoneOffset.UTC)
