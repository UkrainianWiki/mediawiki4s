package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.id.{BlockId, UserId}

/** What `action=block` answered. The answer also echoes the target's name and the reason; neither
  * is kept, since the name of a hidden account must not travel with the result.
  */
enum BlockResult:

  /** The block was placed.
    *
    * @param userId
    *   the target's user id; `None` for an address (the wiki sends 0)
    * @param blockId
    *   the block's id; `None` when the wiki sent none
    * @param expiry
    *   the expiry as the wiki reports it (`infinite` or a timestamp)
    * @param hidden
    *   the wiki's `hidename`: the name is hidden from the block log and lists
    */
  case Blocked(userId: Option[UserId], blockId: Option[BlockId], expiry: String, hidden: Boolean)

  /** `config.dryRun`: what would have been sent, with the token unresolved. */
  case DryRun(request: ApiRequest)
