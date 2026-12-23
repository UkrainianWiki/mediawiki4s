package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.id.{GlobalUserId, LogId, PageId, RevisionId, UserId}

/** The number of an id, so that [[Fields.optionalId]] can read MediaWiki's 0 for "none" as `None`
  * whatever type the id has.
  */
trait IdNumber[A]:
  def number(id: A): Long

object IdNumber:
  /** An id still held as a plain number. */
  given IdNumber[Long] = id => id

  given IdNumber[PageId] = _.value

  given IdNumber[RevisionId] = _.value

  given IdNumber[UserId] = _.value

  given IdNumber[GlobalUserId] = _.value

  given IdNumber[LogId] = _.value
