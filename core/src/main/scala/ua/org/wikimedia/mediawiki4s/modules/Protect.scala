package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.model.AppliedProtection
import ua.org.wikimedia.mediawiki4s.model.ProtectResult

import BindingSupport.BlockedCodes
import BindingSupport.NotAllowedCodes
import BindingSupport.ProtectionCodes
import BindingSupport.answerOf
import BindingSupport.objectOf
import BindingSupport.requiredKey
import BindingSupport.singleValue
import BindingSupport.wireName
import BindingSupport.writeError

/** The parameters of `action=protect`, generated from the snapshot, in the order they were set. The
  * token is the session's. https://www.mediawiki.org/wiki/API:Protect
  */
export generated.ProtectParams

/** Response tier: fixed (`model.ProtectResult`).
  *
  * Sets the restrictions of a page: each `protections` value is `{action}={level}`, the level `all`
  * lifting the restriction. Failures: `ProtectError`.
  * {{{
  * wiki.call(Protect("Example page", Seq("edit" -> "sysop", "move" -> "sysop"), "1 week", "r"))
  * }}}
  */
object Protect:

  def apply(params: ProtectParams): ApiCall[ProtectResult] =
    new ApiCall[ProtectResult]:
      def request: ApiRequest = params.toRequest

      def decode(response: ApiResponse): ProtectResult =
        if response.isDryRun then ProtectResult.DryRun(request)
        else read(answerOf(response, "protect"))

      override def mapError(error: WikiError): WikiError =
        ProtectError.from(
          error,
          singleValue(params.toParams, wireName(ProtectParams.meta, "title"))
        )

  /** Sets the restrictions of `title`. `protections` pairs an action with a level: `"edit" ->
    * "sysop"`; the level `"all"` lifts the restriction. `expiry` applies to each of them. The
    * params are `ProtectParams(protections.map((a, l) => s"$a=$l"))` with `title`, `expiry` and
    * `reason` set.
    */
  def apply(
      title: String,
      protections: Seq[(String, String)],
      expiry: String,
      reason: String
  ): ApiCall[ProtectResult] =
    apply(
      ProtectParams(protections.map((action, level) => s"$action=$level"))
        .title(title)
        .expiry(expiry)
        .reason(reason)
    )

  private def read(protect: ujson.Obj): ProtectResult =
    val protections = protect.value.get("protections") match
      case Some(ujson.Arr(items)) => items.iterator.map(applied).toVector
      case _                      =>
        throw IllegalArgumentException(
          s"protect: key protections is not an array: ${ApiResponse.shown(protect)}"
        )
    ProtectResult.Protected(requiredKey[String](protect, "protect", "title"), protections)

  /** One element of `protections`: `expiry` and one key, the action, whose value is the level
    * (`ApiProtect::execute`), `""` for an unrestricted action.
    */
  private def applied(item: ujson.Value): AppliedProtection =
    val entry = objectOf(item, "protections")
    val expiry = requiredKey[String](entry, "protections", "expiry")
    entry.value.keys.filter(_ != "expiry").toList match
      case List(action) =>
        val level = requiredKey[String](entry, "protections", action)
        AppliedProtection(action, Option.when(level.nonEmpty)(level), expiry)
      case other =>
        throw IllegalArgumentException(
          s"protections: expected expiry and one action, not ${other.size} actions in ${ApiResponse.shown(entry)}"
        )

/** What `action=protect` can fail with, beyond the errors every request has. Each case keeps the
  * original error as its cause.
  */
sealed abstract class ProtectError(message: String) extends ModuleError(message)

object ProtectError:

  /** The page does not exist (`missingtitle`, and `missingtitle-createonly`, which
    * `ApiProtect::execute` answers for a missing page unless the action is `create`). `title` is
    * the `title` of the request; a protection by page id has no title, so its failure stays
    * [[Other]].
    */
  final case class Missing(title: String) extends ProtectError(s"page missing: $title")

  /** An action the page does not have, or a level the namespace does not offer
    * (`protect-invalidaction`, `protect-invalidlevel`).
    */
  final case class InvalidLevel(code: String, info: String) extends ProtectError(s"$code: $info")

  /** An expiry that cannot be read, is in the past, or does not match the number of protections
    * (`invalidexpiry`, `pastexpiry`, `toofewexpiries`).
    */
  final case class InvalidExpiry(code: String, info: String) extends ProtectError(s"$code: $info")

  /** The user may not protect this page; `code` is the server's (a protection code among them). */
  final case class NotAllowed(code: String, info: String) extends ProtectError(s"$code: $info")
  final case class Blocked(info: String) extends ProtectError(s"blocked: $info")
  final case class RateLimited(attempts: Int)
      extends ProtectError(s"rate limited after $attempts attempts")
  final case class ReadOnly(attempts: Int)
      extends ProtectError(s"read-only after $attempts attempts")
  final case class Other(error: WikiError) extends ProtectError(error.getMessage):
    initCause(error)

  private val missing = Set("missingtitle", "missingtitle-createonly", "nosuchpageid")
  private val invalidLevel = Set("protect-invalidaction", "protect-invalidlevel")
  private val invalidExpiry = Set("invalidexpiry", "pastexpiry", "toofewexpiries")

  /** `Protect`'s `mapError`; `title` is the request's `title`, `None` for a page id. */
  private[mediawiki4s] def from(error: WikiError, title: Option[String]): WikiError =
    writeError(error)(fromApi(_, title), RateLimited(_), ReadOnly(_))

  private def fromApi(error: ApiError, title: Option[String]): ProtectError =
    val info = error.info
    error.code match
      case code if missing(code)       => title.fold(Other(error))(Missing(_))
      case code if invalidLevel(code)  => InvalidLevel(code, info)
      case code if invalidExpiry(code) => InvalidExpiry(code, info)
      case code if ProtectionCodes(code) || NotAllowedCodes(code) => NotAllowed(code, info)
      case code if BlockedCodes(code)                             => Blocked(info)
      case _                                                      => Other(error)
