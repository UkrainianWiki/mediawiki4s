package ua.org.wikimedia.mediawiki4s.examples

/** The README's snippet of expanding a page's templates. Compiled, never run. */
object ExpandingWikitext:

  def categories(): Unit =
    import java.time.{Instant, ZoneOffset}
    import ua.org.wikimedia.mediawiki4s.Wiki
    import ua.org.wikimedia.mediawiki4s.query.PageResult
    import ua.org.wikimedia.mediawiki4s.title.PageTitle
    import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax
    import ua.org.wikimedia.mediawiki4s.wikitext.expand.*

    val wiki = Wiki("commons.wikimedia.org")
    val templates = new PageSource:
      def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
        val found =
          wiki.pages.texts(titles).all.collect { case PageResult.Found(_, _, title, page, _) =>
            title -> PageAnswer.Found(page.content, Some(page.revId))
          }
        titles.map(_ -> PageAnswer.Missing).toMap ++ found
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = wiki.pages.exists(titles)

    val syntax = WikiSyntax.of(wiki.site.titleCodec, wiki.site.markupWords)
    val site = ExpansionSite(wiki.site.info.general, syntax, Map.empty, ZoneOffset.UTC)
    val expander = Expander(site, templates)

    val title = PageTitle("File:Example.jpg")
    val text = wiki.pages.text(title).fold("")(_.content)
    val page = expander.expand(title, text, Instant.now())
    println(page.categories.map(_.name)) // those that templates add too
    println(page.problems.map(_.kind)) // what could not be expanded, as NoFunction(invoke)
