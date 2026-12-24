package ua.org.wikimedia.mediawiki4s.dumps

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** What a [[PageIndex]] keeps of a row of a wiki's `page` table: the page's id, namespace and title
  * (as the table keeps it, with underscores and without the namespace's prefix), and whether it is
  * a redirect.
  */
final case class PageRow(id: PageId, namespace: Namespace, title: String, redirect: Boolean)

/** A row of a wiki's `redirect` table, as a [[PageIndex]] keeps it: the redirect's page id, the
  * namespace and title it names (the title as the table keeps it, with underscores and without the
  * namespace's prefix), and its interwiki prefix and fragment, `None` when the table holds none or
  * an empty one.
  */
final case class RedirectRow(
    from: PageId,
    namespace: Namespace,
    title: String,
    interwiki: Option[String],
    fragment: Option[String]
)
