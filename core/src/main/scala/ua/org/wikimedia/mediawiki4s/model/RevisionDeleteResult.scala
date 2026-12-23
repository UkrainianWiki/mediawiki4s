package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.api.ApiRequest

/** What `action=revisiondelete` did to one item (a revision, a log entry, a file version).
  *
  * @param id
  *   the item's id: a `Long` from `RevisionDelete.apply`, a `RevisionId` from
  *   `RevisionDelete.revisions`, an `Instant` from `RevisionDelete.archived`, a `LogId` from
  *   `RevisionDelete.logEntries`
  * @param ok
  *   whether the wiki changed or kept the item as asked; `false` for an item it refused
  * @param errors
  *   the message codes of the refusal (such as `revdelete-hide-current`); the messages' text is not
  *   kept, since it may quote the item
  * @param textHidden
  *   the item's content is hidden now: a revision's text (`texthidden`), a file version's file
  *   (`contenthidden`) or a log entry's action (`actionhidden`)
  * @param commentHidden
  *   the item's edit summary is hidden now
  * @param userHidden
  *   the item's user is hidden now
  *
  * The wiki reports no per-item `suppressed` flag (stock MediaWiki 1.43 to 1.47), so there is none
  * here: read `Revisions.suppressed` to learn it.
  */
final case class RevDelItem[+Id](
    id: Id,
    ok: Boolean,
    errors: Vector[String],
    textHidden: Boolean,
    commentHidden: Boolean,
    userHidden: Boolean
)

/** What `action=revisiondelete` answered, its items named by `Id`. */
enum RevisionDeleteResult[+Id]:

  /** The wiki's answer, one item for each id it processed, in its order. A refusal of one item is
    * an item with `ok = false`, not an exception.
    */
  case Done(items: Vector[RevDelItem[Id]])

  /** `config.dryRun`: what would have been sent, with the token unresolved. */
  case DryRun(request: ApiRequest) extends RevisionDeleteResult[Nothing]
