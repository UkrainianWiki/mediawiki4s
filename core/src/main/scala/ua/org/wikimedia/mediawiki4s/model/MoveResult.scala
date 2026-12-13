package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.ApiMessage
import ua.org.wikimedia.mediawiki4s.api.ApiRequest

/** What `action=move` answered. */
enum MoveResult:

  /** The page was moved. `from` and `to` are the prefixed titles; `redirectCreated` says that a
    * redirect now stands at `from` (the server reports whether `from` exists after the move);
    * `overRedirect` that `to` existed before (a redirect the move replaced).
    *
    * `talk` is `None` when no talk page was moved: `movetalk` was not set, the page has no talk
    * page, the page is itself a talk page, or the target's namespace has no talk namespace
    * (`ApiMove::execute` attempts the talk move only then, and sets `talkfrom`/`talkto` or
    * `talkmove-errors` only inside that branch).
    *
    * `subpages` and `talkSubpages` hold the subpages of the page and of its talk page; each is
    * `SubpageMoves.Done(Vector.empty)` when `movesubpages` was not set (and `talkSubpages` also
    * when `movetalk` was not), because the server then sends neither key.
    */
  case Moved(
      from: String,
      to: String,
      redirectCreated: Boolean,
      overRedirect: Boolean,
      talk: Option[TalkMove],
      subpages: SubpageMoves,
      talkSubpages: SubpageMoves
  )

  /** `config.dryRun`: what would have been sent, with the token unresolved. */
  case DryRun(request: ApiRequest)

/** The move of the talk page that `movetalk` asks for, after the page itself was moved. */
enum TalkMove:

  /** The talk page was moved; `overRedirect` says that its target existed before. */
  case Moved(from: String, to: String, overRedirect: Boolean)

  /** The talk page stayed where it was: the page itself was moved all the same, so the failure is
    * reported here rather than as an error of the call.
    */
  case Failed(errors: List[ApiMessage])

/** The moves of a page's subpages (`movesubpages`). */
enum SubpageMoves:

  /** Each subpage the server tried, moved or not; empty when there were none to move. */
  case Done(pages: Vector[SubpageMove])

  /** No subpage was moved: the server refused the whole move of the subpages (a namespace without
    * subpages, a missing right).
    */
  case Refused(errors: List[ApiMessage])

/** The move of one subpage. */
enum SubpageMove:
  case Moved(from: String, to: String)
  case Failed(from: String, errors: List[ApiMessage])
