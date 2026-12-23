package ua.org.wikimedia.mediawiki4s.record

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

/** A revision, from any source. `content` and `contentModel` are the main slot's. */
final case class RevisionRecord(
    revId: RevisionId,
    pageId: Option[PageId],
    parentId: Option[RevisionId],
    timestamp: Instant,
    contributor: Option[Contributor],
    comment: Option[String],
    minor: Option[Boolean],
    bytes: Option[Long],
    sha1: Option[Sha1],
    content: Option[String],
    contentModel: Option[String],
    visibility: Visibility = Visibility()
)
