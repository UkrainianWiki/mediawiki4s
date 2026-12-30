package ua.org.wikimedia.mediawiki4s.examples

/** The snippets of `dumps/pages/README.md`. Compiled, never run. */
object PageTexts:

  def articles(): Unit =
    import sttp.client4.DefaultSyncBackend
    import ua.org.wikimedia.mediawiki4s.dumps.{DumpSource, Http}
    import ua.org.wikimedia.mediawiki4s.dumps.pages.PageDumps
    import ua.org.wikimedia.mediawiki4s.title.Namespace

    val dumps = PageDumps(Http(DefaultSyncBackend()), DumpSource.fromEnv())
    val run = dumps.latest("uk.wikivoyage")
    println(s"${run.date}: ${run.files.size} file(s), ${run.files.map(_.bytes).sum} bytes")

    // every page in the files' order, on this thread
    val pages = run.foreach { page =>
      if page.text.length > 100_000 then println(s"${page.title}: ${page.text.length}")
    }
    println(s"$pages pages")

    // a sum over the articles, on eight threads; no text is made of the other pages
    val articles = run.pages(page => page.namespace == Namespace.Main && page.redirect.isEmpty)
    val withTables = articles.fold(8)(0)(
      (count, page) => if page.text.contains("{|") then count + 1 else count,
      _ + _
    )
    println(s"$withTables articles with a table")

  def ofFile(): Unit =
    import java.nio.file.Path
    import ua.org.wikimedia.mediawiki4s.dumps.pages.PageFile

    val file = PageFile(Path.of("ukwikinews-20261201-pages-articles.xml.bz2"))
    println(s"${file.head.siteName}, written by ${file.head.generator}")
    println(s"${file.foreach(page => println(page.title))} pages")
