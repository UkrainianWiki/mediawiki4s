package ua.org.wikimedia.mediawiki4s.model

/** A page of `list=alldeletedrevisions`: its deleted revisions, read through a selection as `R`.
  *
  * @param pageId
  *   the id the page had, `None` when the wiki reports 0 (a page deleted whose id is gone, or a
  *   title that has no live page)
  */
final case class DeletedPage[+R](pageId: Option[Long], ns: Int, title: String, revisions: Vector[R])
