package ua.org.wikimedia.mediawiki4s.bots.popular

import ua.org.wikimedia.mediawiki4s.dumps.{PageIndex, PageRow}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, TitleText}

/** Where titles of the article namespace lead, read offline from a run's `page` and `redirect`
  * tables (`index`, which holds the run's pages of the article namespace), with `changes`, every
  * change since the run began.
  *
  * A title is resolved here only when the tables finish its way inside the article namespace and no
  * change since touched it: its page is in the index, each redirect on the way has its row, names a
  * page of the article namespace and no other wiki, and leads to a page passed for the first time,
  * the way ends at a page that is not a redirect, and no change names a title or a page of the way
  * ([[Resolution.touchedBy]], and the ids `changes` takes out or puts in). Every other title (one
  * without a page, a way through another namespace, to another wiki or into a loop, a redirect
  * without its row) is left to the wiki. Since every change since the run's start is in `changes`,
  * a title so resolved leads where the wiki would say, but for what a change hidden from the reader
  * changed, which is not read; `mainPage`, as the wiki names it, leads to no article, as there.
  */
final class DumpedTitles(index: PageIndex, changes: RedirectChanges, mainPage: PageTitle):

  private val changedIds = changes.removed ++ changes.redirects.map(_.pageId)

  /** Where `title` leads, `None` when the wiki must be asked. */
  def resolve(title: PageTitle): Option[Resolution] =
    val path = index.path(Namespace.Main, TitleText(title.value))
    path.lastOption.filterNot(_.redirect).flatMap { end =>
      val article = Option.when(shown(end) != mainPage)(Article(end.id, shown(end)))
      // The way's end is the title itself or the last title passed, so touchedBy covers it.
      val resolution = Resolution(article, path.drop(1).map(shown))
      Option.unless(
        resolution.touchedBy(changes.touched, title) || path.exists(row => changedIds(row.id))
      )(resolution)
    }

  /** A page's title as the wiki shows it: its text, since the index holds the article namespace. */
  private def shown(row: PageRow): PageTitle = PageTitle(row.title.value)
