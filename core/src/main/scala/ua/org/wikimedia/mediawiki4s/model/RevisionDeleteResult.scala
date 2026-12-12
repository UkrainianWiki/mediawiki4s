package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.api.ApiRequest

/** What `action=revisiondelete` did to one item (a revision, a log entry, a file version).
  *
  * @param id
  *   the item's id
  * @param ok
  *   whether the wiki changed or kept the item as asked; `false` for an item it refused
  * @param errors
  *   the message codes of the refusal (such as `revdelete-hide-current`); the messages' text is not
  *   kept, since it may quote the item
  * @param textHidden
  *   the item's text (or file) is hidden now
  * @param commentHidden
  *   the item's edit summary is hidden now
  * @param userHidden
  *   the item's user is hidden now
  * @param suppressed
  *   the item is hidden from administrators too. Stock MediaWiki does not answer it for an item: it
  *   is read from a `suppressed` key when the answer has one, else it is what the request asked
  *   (`suppress=yes` is true, `suppress=no` false) for an item that is `ok`, and false for a
  *   refused item or `suppress=nochange`.
  */
final case class RevDelItem(
    id: Long,
    ok: Boolean,
    errors: Vector[String],
    textHidden: Boolean,
    commentHidden: Boolean,
    userHidden: Boolean,
    suppressed: Boolean
)

/** What `action=revisiondelete` answered. */
enum RevisionDeleteResult:

  /** The wiki's answer, one item for each id it processed, in its order. A refusal of one item is
    * an item with `ok = false`, not an exception.
    */
  case Done(items: Vector[RevDelItem])

  /** `config.dryRun`: what would have been sent, with the token unresolved. */
  case DryRun(request: ApiRequest)
