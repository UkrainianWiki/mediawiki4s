package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.title.PageTitle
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
    * `subpages` and `talkSubpages` hold the subpages of the page and of its talk page, or
    * `SubpageMoves.NotAttempted` when the server did not try to move them.
    */
  case Moved(
      from: PageTitle,
      to: PageTitle,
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
  case Moved(from: PageTitle, to: PageTitle, overRedirect: Boolean)

  /** The talk page stayed where it was: the page itself was moved all the same, so the failure is
    * reported here rather than as an error of the call.
    */
  case Failed(errors: List[ApiMessage])

/** The moves of a page's subpages (`movesubpages`). */
enum SubpageMoves:

  /** The server did not try: `movesubpages` was not set, or, for the talk page's subpages,
    * `movetalk` was not set or the target's namespace has no talk namespace (`ApiMove::execute`
    * sets `subpages` only with `movesubpages`, and `subpages-talk` only with `movetalk` and a talk
    * page of the target as well).
    */
  case NotAttempted

  /** Each subpage the server tried, moved or not; empty when there were none to move. */
  case Done(pages: Vector[SubpageMove])

  /** No subpage was moved: the server refused the whole move of the subpages (a namespace without
    * subpages, a missing right).
    */
  case Refused(errors: List[ApiMessage])

/** The move of one subpage. */
enum SubpageMove:
  case Moved(from: PageTitle, to: PageTitle)
  case Failed(from: PageTitle, errors: List[ApiMessage])
