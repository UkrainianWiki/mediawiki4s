package ua.org.wikimedia.mediawiki4s.examples

/** The README's page texts snippet. Compiled, never run. */
object PageTexts:

  def articles(): Unit =
    import java.nio.file.Path
    import ua.org.wikimedia.mediawiki4s.dumps.pages.PageFile
    import ua.org.wikimedia.mediawiki4s.title.Namespace

    val file = PageFile(Path.of("ukwikivoyage-2026-12-01-p1p4482.xml.bz2"))
    println(s"${file.head.siteName}, written by ${file.head.generator}")

    // every page in the file's order, on this thread
    val pages = file.foreach { page =>
      if page.text.length > 100_000 then println(s"${page.title}: ${page.text.length}")
    }
    println(s"$pages pages")

    // a sum over the articles, on eight threads; no text is made of the other pages
    val articles = file.pages(page => page.namespace == Namespace.Main && page.redirect.isEmpty)
    val withTables = articles.fold(8)(0)(
      (count, page) => if page.text.contains("{|") then count + 1 else count,
      _ + _
    )
    println(s"$withTables articles with a table")
