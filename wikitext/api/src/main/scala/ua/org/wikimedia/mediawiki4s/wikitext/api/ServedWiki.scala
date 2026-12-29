package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ExpansionSite, PageSource}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageRules

/** The wiki for which a [[WikitextApi]] answers. What an implementation throws passes to who asked.
  * It is asked by the threads that answer, and with modules by others too, so it must be safe for
  * several.
  */
trait ServedWiki:

  def site: ExpansionSite

  def rules: PageRules

  /** Where templates and what is known of links and files come from. */
  def source: PageSource

  /** The text of `page` with its numbers; `None` when the wiki has no such page or revision. A
    * redirect is given as it is.
    */
  def saved(page: PageAsked): Option[SavedPage]

/** How a request names a page. */
enum PageAsked:

  /** The newest text of the page, whose title is written as the wiki does. */
  case Title(title: PageTitle)

  case Id(page: PageId)

  case Revision(revision: RevisionId)

/** A text that a wiki has.
  *
  * @param model
  *   what it is, as the wiki calls it: `wikitext`, `css`, `Scribunto`. Only wikitext is rendered.
  */
final case class SavedPage(
    id: PageId,
    revision: RevisionId,
    title: PageTitle,
    model: String,
    text: String
)
