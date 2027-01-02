package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** What is known of a page before it is read.
  *
  * @param revision
  *   that of the text, when it is saved
  * @param language
  *   the one that the page is written in
  * @param ofWiki
  *   that of the wiki
  */
final private[html] case class PageFacts(
    title: PageTitle,
    revision: Option[RevisionId],
    language: String,
    ofWiki: String
)
