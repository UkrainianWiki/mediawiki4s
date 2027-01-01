package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.id.{BlockId, UserId}
import ua.org.wikimedia.mediawiki4s.model.BlockResult
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, FieldReader}

import BindingSupport.readAnswer

/** The parameters of `action=block`, generated from the snapshot, in the order they were set. The
  * token is the session's. https://www.mediawiki.org/wiki/API:Block
  */
export generated.BlockParams

/** Response tier: fixed (`model.BlockResult`).
  *
  * Failures: `BlockError`. The answer's `user` and `reason` are not kept.
  */
object Block:

  /** An id as a number or as digits; 0 for what stands for none: `""`, and anything else that is
    * not above 0.
    */
  private val idNumber: FieldReader[Long] = value =>
    val number = value match
      case ujson.Num(n)    => n.toLong
      case ujson.Str(text) => text.toLongOption.getOrElse(0L)
      case _               => 0L
    number.max(0L)

  private[mediawiki4s] val UserIdKey: DeclaredKey[UserId] =
    DeclaredKey[UserId]("userID")(using idNumber.map(UserId(_)))

  private[mediawiki4s] val IdKey: DeclaredKey[BlockId] =
    DeclaredKey[BlockId]("id")(using idNumber.map(BlockId(_)))

  def apply(params: BlockParams): ApiCall[BlockResult] =
    new ApiCall[BlockResult]:
      def request: ApiRequest = params.toRequest

      def decode(response: ApiResponse): BlockResult =
        if response.isDryRun then BlockResult.DryRun(request)
        else readAnswer(response, "block")(read)

      override def mapError(error: WikiError): WikiError = BlockError.from(error)

  private def read(block: ujson.Obj): BlockResult =
    BlockResult.Blocked(
      UserIdKey.optionalId(block),
      IdKey.optionalId(block),
      block.value.get("expiry").flatMap(_.strOpt).getOrElse(""),
      block.value.get("hidename").exists(_.boolOpt.contains(true))
    )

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
