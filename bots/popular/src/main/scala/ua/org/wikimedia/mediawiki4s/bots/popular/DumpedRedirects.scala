package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.{Duration, Instant, LocalDate, ZoneOffset}

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.{PageviewsError, RedirectDump, RedirectRow}
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** A wiki's `redirect` table in its newest database dump. */
trait RedirectTable:

  /** The day of the newest run that has the table; `None` when there is none. */
  def latestRun(): Option[LocalDate]

  /** Gives `use` every row of the table of the run of `run`, and gives their count. */
  def rows(run: LocalDate)(use: RedirectRow => Unit): Int

object RedirectTable:

  /** The table of `wiki` in Wikimedia's dumps, read through `dump`. */
  def apply(dump: RedirectDump, wiki: String): RedirectTable = new RedirectTable:
    def latestRun(): Option[LocalDate] = dump.latestRun(wiki)
    def rows(run: LocalDate)(use: RedirectRow => Unit): Int = dump.rows(wiki, run)(use)

/** How the redirects were read, for the operator. */
enum RedirectStep:

  /** The dump of `run` held `rows` rows. */
  case FromDump(run: LocalDate, rows: Int)

  /** The changes since `since`: `removed` pages may no longer be redirects, `redirects` are. */
  case ChangedSince(since: Instant, removed: Int, redirects: Int)

  /** `entries` log entries since `since` are hidden from the reader, so what they changed is not
    * known: the API is read.
    */
  case HiddenChanges(since: Instant, entries: Int)

  /** The wiki has no dump of its redirect table: the API is read. */
  case NoDump

  /** The newest dump, of `run`, is older than the recent changes reach: the API is read. */
  case DumpTooOld(run: LocalDate)

  /** The dump could not be read (`why`): the API is read. */
  case DumpUnreadable(why: String)

/** `directory` with its redirect list read from the wiki's newest database dump: every redirect
  * into the article namespace in the dump's `redirect` table, with the changes since the dump's day
  * applied ([[PageDirectory.redirectChangesSince]]: the pages no longer redirects taken out, then
  * every page that is a redirect now put in with its own title, which leads through it to its
  * target when it is resolved), so the list is the wiki's as it is today. One download and a few
  * dozen requests instead of one request per 500 redirects (5,000 with `apihighlimits`). Without a
  * dump, with one older than [[DumpedRedirects.Reach]] (the recent changes would not reach back to
  * it), one that cannot be read, or a change since that is hidden from the reader, `directory`'s
  * own list is read. Each step is told to `told`.
  */
final class DumpedRedirects(
    directory: PageDirectory,
    table: RedirectTable,
    now: () => Instant,
    told: RedirectStep => Unit
) extends PageDirectory:
  import DumpedRedirects.*

  def redirectTargets(): RedirectTargets =
    val read = now()
    table.latestRun() match
      case None =>
        told(RedirectStep.NoDump)
        directory.redirectTargets()
      case Some(run) if Duration.between(startOf(run), read).compareTo(Reach) > 0 =>
        told(RedirectStep.DumpTooOld(run))
        directory.redirectTargets()
      case Some(run) =>
        val builder = RedirectTargets.builder(read, RedirectSource.Dump(run))
        val dumped =
          try
            Right(table.rows(run) { row =>
              if row.namespace == Namespace.Main && row.interwiki.isEmpty then
                builder.add(row.from, row.title.replace('_', ' '))
            })
          catch case e: PageviewsError => Left(e.getMessage)
        dumped match
          case Left(why) =>
            told(RedirectStep.DumpUnreadable(why))
            directory.redirectTargets()
          case Right(rows) =>
            told(RedirectStep.FromDump(run, rows))
            val since = startOf(run)
            val changes = directory.redirectChangesSince(since)
            if changes.hidden > 0 then
              told(RedirectStep.HiddenChanges(since, changes.hidden))
              directory.redirectTargets()
            else
              told(RedirectStep.ChangedSince(since, changes.removed.size, changes.redirects.size))
              builder.result().updated(changes, read)

  def resolve(titles: Vector[String]): Map[String, Resolution] = directory.resolve(titles)

  def lookup(ids: Vector[PageId]): Map[PageId, PageNow] = directory.lookup(ids)

  def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] =
    directory.redirectsOf(ids)

  def redirectChangesSince(since: Instant): RedirectChanges =
    directory.redirectChangesSince(since)

object DumpedRedirects:

  /** How old a dump may be: a day less than the 30 days of recent changes Wikimedia's wikis keep
    * (`$wgRCMaxAge`), so the changes since the dump's day are all there.
    */
  val Reach: Duration = Duration.ofDays(29)

  /** A run's day as an instant: its table was read during the run, after this. */
  private def startOf(run: LocalDate): Instant = run.atStartOfDay().toInstant(ZoneOffset.UTC)
