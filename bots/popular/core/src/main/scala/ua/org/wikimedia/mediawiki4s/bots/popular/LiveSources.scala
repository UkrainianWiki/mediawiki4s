package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

import sttp.client4.Backend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.*
import ua.org.wikimedia.mediawiki4s.bots.{BotConfig, ReadingSite, Site, Sites}
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.*
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.{UserAgent, Wiki}

/** A run's data: the dumps from where `source` says, the REST API and the wikis on `backend`, asked
  * with `userAgent`, the wiki read as the account of `credentials` when they give any. Both
  * functions are asked at each count, and the source given then serves its page views and its
  * redirect tables both. An `IllegalArgumentException` of `source`, which is a wrong setting, ends
  * the count as a [[UsageError]] before anything is asked.
  */
final class LiveSources(
    backend: Backend[Identity],
    userAgent: UserAgent,
    credentials: () => Option[Credentials],
    source: () => DumpSource
) extends Sources:
  import LiveSources.*

  def count(options: Options, tell: Event => Unit): Report =
    val line = (text: String) => tell(Event.Line(text))
    val dumps = chosen(source())
    line(s"page views and redirect tables: ${dumps.line}")
    val config = BotConfig.forSite(Site.wikimediaWiki(options.wiki), userAgent, line)
    // Logged in before anything is counted, so a wrong password costs no download.
    val reading = Sites.reader(credentials(), config, backend)
    try ranked(options, reading, dumps, tell)
    finally reading.close()

  private def ranked(
      options: Options,
      reading: ReadingSite,
      source: DumpSource,
      tell: Event => Unit
  ): Report =
    val line = (text: String) => tell(Event.Line(text))
    line(readingAs(reading))
    val http = Http(backend, userAgent, wait => Thread.sleep(wait.toMillis))
    val dumps = Dumps(http, SliceStore(options.cache), source, options.connections)
    val api = PageviewsApi(http)
    val views = new ViewSource:
      def allTraffic(title: PageTitle): Long =
        api.article(options.wiki, title, Agent.All, options.from, options.to)
      def wikiTotal: Long =
        api.total(options.wiki, Agent.User, options.from, options.to)
    def counts(files: Vector[DumpFile], use: SliceCounts => Unit): Unit =
      line(Spans.fetching(files.map(_.span)))
      tell(Event.Advanced(Progress(Phase.Views, 0, Some(files.size.toLong))))
      val done = AtomicInteger()
      dumps.counts(options.wiki, files) { slice =>
        tell(Event.Counted(slice.file.span, done.incrementAndGet(), files.size))
        use(slice)
      }
    val database = DatabaseDumps(http, tables(source))
    Run(options, counts, views, directory(options, reading.wiki, database, tell)).report()

  def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName] =
    val language = wiki.takeWhile(_ != '.')
    val source = WikidataNames(wikimedia(Wikidata, tell), SiteId(wiki), language)
    val names = DisplayNames.names(rows.map(_.article.title.value), source, language)
    rows.map(_.article.pageId).zip(names).toMap

  def cardAssets(cache: Path, tell: Event => Unit): CardAssets =
    val fetch = HttpFetch(backend, userAgent)
    val fonts = Fonts.load(cache.resolve(FontsFolder), fetch)
    val files = Look.All.flatMap(_.logoFiles).distinct
    val logos = Logos.load(wikimedia(Commons, tell), files, Cards.LogoWidth, fetch)
    files
      .filterNot(logos.contains)
      .foreach(file => tell(Event.Line(s"logo not found on Commons: $file")))
    CardAssets(fonts, logos)

  private def wikimedia(id: String, tell: Event => Unit): Wiki[Identity] =
    Wiki(
      BotConfig.forSite(
        Site.wikimediaWiki(id),
        userAgent,
        text => tell(Event.Line(text))
      ),
      backend
    )

object LiveSources:
  private val Commons = "commons.wikimedia"
  private val Wikidata = "www.wikidata"

  /** `source`; an `IllegalArgumentException` of it, which is a wrong setting, as a [[UsageError]].
    */
  private[popular] def chosen(source: => DumpSource): DumpSource =
    try source
    catch case e: IllegalArgumentException => throw UsageError(e.getMessage)

  /** Where the redirect tables are read: from `source`, those of the site as they stream, since
    * they are read once and a month's are large.
    */
  private[popular] def tables(source: DumpSource): DumpSource = source match
    case site: DumpSource.Site     => site.streaming
    case folder: DumpSource.Folder => folder

  /** The folder of the cache the cards' fonts are kept in. */
  val FontsFolder: String = "fonts"

  /** What a logged-in reader may ask in one request, said before the reads. */
  private def readingAs(reading: ReadingSite): String =
    val limits =
      if reading.highLimits then "500 titles and 5,000 rows a request"
      else "50 titles and 500 rows a request"
    reading.user.fold(s"reading anonymously: $limits")(user =>
      s"reading as ${user.user.wire}: $limits"
    )

  /** The wiki's pages; its redirects from the newest database dump and the recent changes since
    * (else the wiki's API), kept with their articles under the cache for a day.
    */
  private def directory(
      options: Options,
      wiki: Wiki[Identity],
      database: DatabaseDumps,
      tell: Event => Unit
  ): PageDirectory =
    val line = (text: String) => tell(Event.Line(text))
    val advanced = (progress: Progress) => tell(Event.Advanced(progress))
    val store = RedirectStore(options.cache.resolve(RedirectStore.Folder))
    val now = () => Instant.now()
    val read = new PageDirectory:
      private val directory = WikiPageDirectory(wiki, now, advanced)
      def lookup(ids: Vector[PageId]): Map[PageId, PageNow] = directory.lookup(ids)
      def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] =
        directory.redirectsOf(ids)
      def redirectTargets(): RedirectTargets =
        line("asking the wiki for its redirects")
        advanced(Progress(Phase.Redirects, 0, None))
        val redirects = directory.redirectTargets()
        line(s"${redirects.size.toString} redirects")
        redirects
      def redirectChangesSince(since: Instant): RedirectChanges =
        line(s"asking the wiki what has changed since ${Spans.text(since)}")
        directory.redirectChangesSince(since)
      def resolve(titles: Vector[PageTitle]): Map[PageTitle, Resolution] =
        line(s"asking the wiki where ${titles.size.toString} redirect targets lead")
        directory.resolve(titles)
    val tables = DumpTables(database, options.wiki)
    val mainPage = () => wiki.site.info.general.mainpage
    CachedDirectory(
      DumpedRedirects(read, tables, mainPage, now, step => line(told(step)), advanced),
      store,
      options.wiki,
      now
    )

  private def told(step: RedirectStep): String = step match
    case RedirectStep.FromDump(run, redirects, pages) =>
      s"read the wiki's dump of ${Spans.text(DumpSpan.Day(run))}: ${redirects.toString} redirects, " +
        s"${pages.toString} pages"
    case RedirectStep.ChangedSince(since, removed, redirects) =>
      s"since ${Spans.text(since)}: ${removed.toString} pages may no longer be redirects, " +
        s"${redirects.toString} are"
    case RedirectStep.HiddenChanges(since, entries) =>
      s"${entries.toString} log entries since ${Spans.text(since)} are hidden from this reader; " +
        "what they changed is left as it was"
    case RedirectStep.NoDump          => "no dump of the page and redirect tables"
    case RedirectStep.DumpTooOld(run) =>
      s"the newest dump of the page and redirect tables, of ${Spans.text(DumpSpan.Day(run))}, " +
        "is older than the recent changes"
    case RedirectStep.DumpUnreadable(why)     => s"the dump of the tables was not read: $why"
    case RedirectStep.Known(settled, targets) =>
      s"${settled.toString} of ${targets.toString} redirect targets resolved from the dump"
    case RedirectStep.ResolvedOffline(offline, asked) =>
      s"where redirects lead: ${offline.toString} targets known from the dump, " +
        s"${asked.toString} to ask the wiki about"
