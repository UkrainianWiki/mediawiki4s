package ua.org.wikimedia.mediawiki4s.wikitext.api

import scala.annotation.unused

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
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

  /** Told before a text of `page` that calls something (`{{…}}`) is rendered or expanded, with the
    * pages that the text itself calls, so that a wiki which is far away can ask for all that is
    * needed together: the renderer asks [[source]] for them one by one. Nothing has to be done.
    */
  def expect(@unused page: PageTitle, @unused called: Vector[PageTitle]): Unit = ()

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
  * @param isNewest
  *   whether a text that was asked for by its revision is known to be the page's newest: MediaWiki
  *   does not list a page among its own templates then for asking its own size
  * @param made
  *   when the revision was saved and by whom, for `{{REVISIONDAY}}`, `{{REVISIONUSER}}` and their
  *   like; without it a page that has them has a problem
  */
final case class SavedPage(
    id: PageId,
    revision: RevisionId,
    title: PageTitle,
    model: String,
    text: String,
    isNewest: Boolean = false,
    made: Option[LastRevision] = None
):

  /** This text as the state of a page: `older` tells what the page gets of itself when this is not
    * its newest text.
    */
  private[api] def state(older: OwnRevision): PageState =
    val own = if isNewest then OwnRevision.Newest else older
    PageState.Saved(revision, Some(PageAnswer.Found(text, None).size), own, made)
