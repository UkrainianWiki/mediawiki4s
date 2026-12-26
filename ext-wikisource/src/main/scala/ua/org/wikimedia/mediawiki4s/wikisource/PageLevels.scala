package ua.org.wikimedia.mediawiki4s.wikisource

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.id.PageId

/** The levels of scanned pages, read from the tags of their edits: an edit's tag tells only the
  * level it gave, so the level before it is that of the page's earlier edits.
  *
  * It holds one level a page, so the edits of a whole wiki can go through it. Not for use by
  * several threads at once.
  */
final class PageLevels:

  private val last = mutable.LongMap[PageLevel]()

  /** Takes the next edit of a page and gives what it did to the page's level; `None` when its tags
    * tell no level. The edits of one page must come in the order of time, those of different pages
    * may come in any.
    */
  def add(page: PageId, tags: Iterable[String]): Option[PageLevels.Change] =
    PageLevel.ofTags(tags).map { after =>
      PageLevels.Change(last.put(page.value, after), after)
    }

object PageLevels:

  /** What an edit did to its page's level.
    *
    * @param before
    *   the level that the page's edits taken so far told; `None` when none told one, which is so
    *   for a page's first edit and for a page whose earlier edits were not given or had no tag
    * @param after
    *   the level that the edit gave, which may be the same as before (the tag also marks a change
    *   of who set it)
    */
  final case class Change(before: Option[PageLevel], after: PageLevel)
