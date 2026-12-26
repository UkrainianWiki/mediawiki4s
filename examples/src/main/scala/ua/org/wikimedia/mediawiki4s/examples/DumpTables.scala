package ua.org.wikimedia.mediawiki4s.examples

/** The README's database dumps snippets. Compiled, never run. */
object DumpTables:

  def largest(): Unit =
    import sttp.client4.DefaultSyncBackend
    import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource, Http}
    import ua.org.wikimedia.mediawiki4s.dumps.tables.PageTable
    import ua.org.wikimedia.mediawiki4s.title.Namespace

    val dumps = DatabaseDumps(Http(DefaultSyncBackend()), DumpSource.site(sys.env))
    val fields = PageTable.namespace ++ PageTable.title ++ PageTable.length
    dumps.latest("uk.wikipedia", Set(PageTable)).foreach { run =>
      // every row in the file's order, on this thread
      val large = Vector.newBuilder[fields.Row]
      val pages = run.foreach(PageTable)(fields) { page =>
        if page.namespace == Namespace.Main && page.length > 300_000 then large += page
      }
      println(s"$pages pages on ${run.date}, the largest articles:")
      large.result().sortBy(-_.length).foreach(page => println(s"${page.title}: ${page.length}"))

      // a sum over all rows, on several threads
      val bytes = run.fold(PageTable)(PageTable.length)(0L)((sum, page) => sum + page.length, _ + _)
      println(s"$bytes bytes of text")
    }

  def sources(): Unit =
    import java.time.LocalDate
    import sttp.client4.DefaultSyncBackend
    import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource, Http}
    import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryFiles
    import ua.org.wikimedia.mediawiki4s.pageviews.*

    val source = DumpSource.fromEnv()
    println(s"reading ${source.line}")
    val http = Http(DefaultSyncBackend())
    val tables = DatabaseDumps(http, source)
    val edits = HistoryFiles(http, source)
    val views = Dumps(http, SliceStore(SliceStore.defaultFolder(sys.env)), source)
    println(tables.runs("uk.wikipedia").take(3))
    println(edits.versions)
    val day = DumpFile(DumpSpan.Day(LocalDate.of(2026, 12, 1)), Agent.User)
    println(views.counts("uk.wikipedia", day).pages.top(3))
