package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.record.RevisionRecord

/** A revision and what the replica shows of the one it was made from.
  *
  * @param record
  *   the revision itself. Its `visibility` says which parts the wiki hides: a hidden user is
  *   `Contributor.Hidden`, a hidden summary or length `None`. An old revision may lack a length
  *   without being hidden. An account that a block hides is still named by a revision that does not
  *   hide its user, but as `Contributor.Named` also when it is a temporary one, since its kind is
  *   not shown. The text, hash and content model are `None`: the lookups do not read them.
  */
final case class Revision(record: RevisionRecord, parent: Revision.Parent):

  /** The revision as every source of the library gives one: [[record]]. */
  def toRecord: RevisionRecord = record

  /** By how many bytes the revision changed the page's length: its whole length when it is the
    * first. `None` when its own length or its parent's is not known.
    */
  def delta: Option[Long] = parent match
    case Revision.Parent.First           => record.bytes
    case Revision.Parent.Known(_, bytes) => record.bytes.map(_ - bytes)
    case Revision.Parent.Unreadable      => None

object Revision:

  /** The revision that another was made from. */
  enum Parent:

    /** There is none: the revision began a page. After a merge of histories a page has several such
      * revisions.
      */
    case First

    /** `bytes` is its length. */
    case Known(id: RevisionId, bytes: Long)

    /** It is deleted, its text is hidden, or the wiki did not note it or its length. */
    case Unreadable
