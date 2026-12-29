package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.Wikitext

private[api] object CalledPages:

  /** Tells `wiki` which pages `text`, one of `page`, calls. */
  def tell(wiki: ServedWiki, page: PageTitle, text: String): Unit =
    val called = Wikitext.parse(text, wiki.site.syntax).templates.flatMap(_.title)
    wiki.expect(page, called.distinct)
