package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.Wikitext

private[api] object CalledPages:

  /** Tells `wiki` which pages `text`, one of `page`, calls; a text without any call needs nothing.
    */
  def tell(wiki: ServedWiki, page: PageTitle, text: String): Unit =
    val calls = Wikitext.parse(text, wiki.site.syntax).templates
    if calls.nonEmpty then wiki.expect(page, calls.flatMap(_.title).distinct)
