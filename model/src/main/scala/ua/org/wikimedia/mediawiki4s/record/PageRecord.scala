package ua.org.wikimedia.mediawiki4s.record

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.Title

/** A page, from any source. Identity is required; everything a source may not carry is an Option.
  */
final case class PageRecord(
    pageId: PageId,
    title: Title,
    redirect: Option[Boolean] = None,
    redirectTarget: Option[Title] = None,
    latestRevId: Option[RevisionId] = None,
    length: Option[Long] = None,
    contentModel: Option[String] = None,
    touched: Option[Instant] = None
)
