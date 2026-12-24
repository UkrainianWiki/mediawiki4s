package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.id.{BlockId, UserId}
import ua.org.wikimedia.mediawiki4s.model.BlockResult

/** The parameters of `action=block`, generated from the snapshot, in the order they were set. The
  * token is the session's. https://www.mediawiki.org/wiki/API:Block
  */
export generated.BlockParams

/** Response tier: fixed (`model.BlockResult`).
  *
  * Failures: `BlockError`. The answer's `user` and `reason` are not kept.
  */
object Block:

  def apply(params: BlockParams): ApiCall[BlockResult] =
    new ApiCall[BlockResult]:
      def request: ApiRequest = params.toRequest

      def decode(response: ApiResponse): BlockResult =
        if response.isDryRun then BlockResult.DryRun(request)
        else
          val block = response.body("block")
          BlockResult.Blocked(
            id(block, "userID").map(UserId(_)),
            id(block, "id").map(BlockId(_)),
            block.obj.get("expiry").flatMap(_.strOpt).getOrElse(""),
            block.obj.get("hidename").exists(_.boolOpt.contains(true))
          )

      override def mapError(error: WikiError): WikiError = BlockError.from(error)

  /** An id that the wiki sends as 0 or `""` for none reads as `None`. */
  private def id(block: ujson.Value, key: String): Option[Long] =
    block.obj
      .get(key)
      .flatMap {
        case ujson.Num(n) => Some(n.toLong)
        case ujson.Str(s) => s.toLongOption
        case _            => None
      }
      .filter(_ > 0)

/** What `action=block` can fail with, beyond the errors every request has. Each case keeps the
  * original error as its cause.
  */
sealed abstract class BlockError(message: String) extends ModuleError(message)

object BlockError:

  /** `canthide`, the code the brief and the API's message catalogue name. Stock MediaWiki 1.43 to
    * 1.47 does not raise it: an account without `hideuser`, or a grant without it, is refused as
    * `permissiondenied` or `badaccess-*` and reads as `NotAllowed`.
    */
  final case class CannotHide(info: String) extends BlockError(s"cannot hide: $info")

  /** The target has more edits than `$wgHideUserContribLimit` allows to hide. */
  final case class HideTooManyEdits(info: String)
      extends BlockError(s"too many edits to hide: $info")

  /** Hiding needs an infinite block. */
  final case class HideNotInfinite(info: String) extends BlockError(s"hide needs infinite: $info")

  /** Hiding needs a sitewide block, not a partial one. */
  final case class HideNotSitewide(info: String) extends BlockError(s"hide needs sitewide: $info")

  /** The target is blocked already and `reblock` was not set. */
  final case class AlreadyBlocked(info: String) extends BlockError(s"already blocked: $info")

  /** No such user. */
  final case class NoSuchUser(info: String) extends BlockError(s"no such user: $info")

  /** The account lacks a right: `permissiondenied` or a `badaccess-*` code. */
  final case class NotAllowed(code: String, info: String) extends BlockError(s"$code: $info")

  /** The blocking account is blocked itself: `BlockPermissionChecker::checkBlockPermissions`
    * answers `ipbblocked`, or `ipbnounblockself` for a blocked account that may not unblock itself
    * (MediaWiki 1.43 to 1.47); `blocked` and `autoblocked` are the codes a block has elsewhere.
    */
  final case class Blocked(info: String) extends BlockError(s"blocked: $info")
  final case class RateLimited(attempts: Int)
      extends BlockError(s"rate limited after $attempts attempts")
  final case class ReadOnly(attempts: Int) extends BlockError(s"read-only after $attempts attempts")

  final case class Other(error: WikiError) extends BlockError(error.getMessage):
    initCause(error)

  /** The codes of a block of the blocking account. */
  private val BlockerBlockedCodes: Set[String] =
    BindingSupport.BlockedCodes ++ Set("ipbblocked", "ipbnounblockself")

  /** `Block`'s `mapError` (`BindingSupport.writeError`): the typed error for an API failure or for
    * retries exhausted by `ratelimited` or `readonly`; other failures stay as they are.
    */
  private[mediawiki4s] def from(error: WikiError): WikiError =
    BindingSupport.writeError(error)(fromApi, RateLimited(_), ReadOnly(_))

  private def fromApi(error: ApiError): BlockError =
    error.code match
      case "canthide"         => CannotHide(error.info)
      case "ipb_hide_invalid" => HideTooManyEdits(error.info)
      case "ipb_expiry_temp"  => HideNotInfinite(error.info)
      case "ipb_hide_partial" => HideNotSitewide(error.info)
      case "alreadyblocked"   => AlreadyBlocked(error.info)
      case "nosuchuser"       => NoSuchUser(error.info)
      case code if code == "permissiondenied" || code.startsWith("badaccess-") =>
        NotAllowed(code, error.info)
      case code if BlockerBlockedCodes(code) => Blocked(error.info)
      case _                                 => Other(error)
