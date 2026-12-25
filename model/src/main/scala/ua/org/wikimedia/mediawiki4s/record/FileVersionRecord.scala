package ua.org.wikimedia.mediawiki4s.record

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.title.Title

/** One version (upload) of a file, from any source. `archiveName` is set for an older version, and
  * is empty when the wiki has lost it.
  */
final case class FileVersionRecord(
    file: Title,
    timestamp: Option[Instant],
    contributor: Option[Contributor],
    comment: Option[String],
    bytes: Option[Long],
    width: Option[Int],
    height: Option[Int],
    sha1: Option[Sha1],
    mime: Option[String],
    url: Option[String],
    archiveName: Option[String],
    visibility: Visibility = Visibility()
)
