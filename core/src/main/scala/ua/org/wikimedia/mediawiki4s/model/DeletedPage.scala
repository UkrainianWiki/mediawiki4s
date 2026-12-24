package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** A page of `list=alldeletedrevisions`: its deleted revisions, read through a selection as `R`.
  *
  * @param pageId
  *   the id the page had, `None` when the wiki reports 0 (a page deleted whose id is gone, or a
  *   title that has no live page)
  * @param ns
  *   the namespace; sent with every page beside the title (`ApiQueryBase::addTitleInfo`), so a page
  *   without it fails to decode
  * @param title
  *   the prefixed title; the server sends it with every page (`ApiQueryAllDeletedRevisions::run`
  *   adds it through `ApiQueryBase::addTitleInfo`), so a page without it fails to decode
  */
final case class DeletedPage[+R](
    pageId: Option[PageId],
    ns: Namespace,
    title: PageTitle,
    revisions: Vector[R]
)
