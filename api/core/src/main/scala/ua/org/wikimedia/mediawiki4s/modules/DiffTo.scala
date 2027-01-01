package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.id.RevisionId

/** What a revision is compared with, for the `diffto` parameters of `prop=revisions` and of
  * `list=deletedrevs` and the like: another revision, by its id, or the revision before it
  * ([[Prev]]), after it ([[Next]]) or the page's current one ([[Cur]]). [[wire]] is what the
  * parameter sends: the id's number or the word.
  */
enum DiffTo(val wire: String):

  /** The revision of this id. */
  case Revision(id: RevisionId) extends DiffTo(id.value.toString)

  /** The revision before. */
  case Prev extends DiffTo("prev")

  /** The revision after. */
  case Next extends DiffTo("next")

  /** The page's current revision. */
  case Cur extends DiffTo("cur")
