package ua.org.wikimedia.mediawiki4s.model

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.{BlockId, UserId}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** A block as `blockinfo` reports it. `expiry` is a timestamp or `infinite`.
  *
  * @param id
  *   `None` for a block without an id of its own (a composite or system block)
  * @param by
  *   `None` for a block without a blocker
  * @param autoblocking
  *   whether the block also blocks the addresses the account uses (`blockautoblocking`, since
  *   MediaWiki 1.46; new to the library with the 1.47 reference):
  *   `ApiBlockInfoHelper::getBlockDetails` sends it, `true` or `false`, for a `DatabaseBlock` only.
  *   `None` before 1.46 and for a composite block (an account under several blocks), whose parts
  *   each carry their own in `blockcomponents`, which this model does not read.
  * @param hidden
  *   the block is hidden (`blockhidden`, since MediaWiki 1.47).
  *   `ApiBlockInfoHelper::getBlockDetails` sends the key only as `true`, only for a hidden block
  *   and only to a reader with `hideuser`; `ApiQueryBlockInfoTrait::getBlockDetailsForRows` gives a
  *   reader without it no hidden block at all, so on 1.47 `false` means the block shown is not
  *   hidden. Before 1.47 the server never says: `false` there means not known. A reader with
  *   `hideuser` sees hidden blocks on every version; one without it only on 1.46, which adds a
  *   hidden block whose name stays shown (`bl_deleted` 2) and does not filter it out. Up to 1.45
  *   every hidden block hides the name, and `ApiQueryBlockInfoTrait` leaves such an account out for
  *   a reader without `hideuser` (`ipb_deleted` to 1.41, `HideUserUtils` from 1.42). A flag rather
  *   than `Option[Boolean]`: the decoder cannot tell a 1.46 answer from a 1.47 one (their block
  *   keys are the same but for this one), so an `Option` could hold only `Some(true)` and `None`,
  *   the same two cases under names that promise a third.
  */
final case class UserBlock(
    id: Option[BlockId],
    by: Option[UserName],
    reason: String,
    timestamp: Instant,
    expiry: String,
    autoblocking: Option[Boolean],
    hidden: Boolean
)

/** One item of `list=users`, in the order the wiki answers: a user it found, with the selected
  * fields as `R`, or the name or id it does not know, or a name it refuses.
  */
enum UserLookup[+R]:
  case Found(user: R)

  /** The name was asked for by name and no such user exists. */
  case MissingName(name: UserName)

  /** The id was asked for by id and no such user exists. It is the id as asked: a caller's
    * `ususerids` is a plain number, echoed back here, which may be one no user has.
    */
  case MissingId(userId: UserId)

  /** The name is not a valid user name. */
  case Invalid(name: String)

/** A row of `list=allusers` with `auactiveusers`: the user, and the number of actions in the recent
  * period the wiki counts.
  */
final case class ActiveUser[+R](user: R, recentActions: Int)
