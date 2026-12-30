package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** One page's revisions in one answer: the page's id, namespace and prefixed title, then its rows
  * (`list=allrevisions` groups an answer's revisions by page; `Revisions.historyWithPage` gives the
  * page with each answer of its history). A page can come again in a later answer, with the next of
  * its revisions.
  */
final case class PageRevisions[+R](
    pageId: PageId,
    ns: Namespace,
    title: PageTitle,
    revisions: Vector[R]
)
