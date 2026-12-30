package ua.org.wikimedia.mediawiki4s.examples

/** The snippet of `dumps/pageviews/README.md`. Compiled, never run. */
object PageViews:

  def year(): Unit =
    import java.time.{LocalDate, YearMonth}
    import sttp.client4.DefaultSyncBackend
    import ua.org.wikimedia.mediawiki4s.dumps.{DumpSource, Http}
    import ua.org.wikimedia.mediawiki4s.pageviews.*

    val http = Http(DefaultSyncBackend())
    val (from, to) = (LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31))
    println(PageviewsApi(http).total("uk.wikipedia", Agent.User, from, to))
    val dumps = Dumps(http, SliceStore(SliceStore.defaultFolder(sys.env)), DumpSource.fromEnv())
    val december = DumpFile(DumpSpan.Month(YearMonth.of(2025, 12)), Agent.User)
    dumps.counts("uk.wikipedia", december).pages.top(10).foreach(page => println(page.title))
