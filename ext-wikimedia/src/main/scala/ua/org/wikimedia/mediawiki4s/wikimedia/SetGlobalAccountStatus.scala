package ua.org.wikimedia.mediawiki4s.wikimedia

import ua.org.wikimedia.mediawiki4s.{ApiError, ApiMessage, ModuleError, WikiError}
import ua.org.wikimedia.mediawiki4s.api.{ApiCall, ApiRequest, ApiResponse}
import ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable
import ua.org.wikimedia.mediawiki4s.wikimedia.model.{GlobalStatusResult, HiddenLevel}

import ua.org.wikimedia.mediawiki4s.modules.BindingSupport.{answerOf, requiredKey, writeError}

/** The parameters of `action=setglobalaccountstatus` (CentralAuth), generated from the Wikimedia
  * snapshot, in the order they were set. The required `user` goes to `apply`; the token, of the
  * type `setglobalaccountstatus`, is the session's.
  * https://www.mediawiki.org/wiki/Extension:CentralAuth/API
  */
export generated.SetGlobalAccountStatusParams

/** Response tier: fixed (`model.GlobalStatusResult`).
  *
  * Locks, unlocks, hides or unhides a global account; `locked` or `hidden` must be set (else the
  * `ApiError` `missingparam`, as [[GlobalStatusError.Other]]). Failures: [[GlobalStatusError]].
  *
  * Read from CentralAuth's `ApiSetGlobalAccountStatus::execute` and
  * `CentralAuthUser::adminLockHide` at commit 019564c65350059e90bf73e52ac4218b87326aba of its
  * master branch (REL1_43 answers the same). The module dies with an API error (`errors`) for a
  * missing right, an account that does not exist or is suppressed from the caller, and a failed
  * `statecheck`. A refusal of `adminLockHide` (no right to hide, too many edits to hide, locking
  * oneself, a state changed meanwhile) is not an API error: the server answers HTTP 200 with the
  * status's messages under `error` and the account's unchanged state beside them, so this decoder
  * reads `error` first and fails with the typed error of its first message (the others are the
  * cause's `others`). `adminLockHide` rolls a lock back when the hide that follows it fails, so a
  * refusal changed nothing.
  *
  * On a wiki without CentralAuth the session's fetch of the `setglobalaccountstatus` token fails
  * first, with `DecodeError` (`meta=tokens` does not know the type and sends no token); the
  * action's own `badvalue` of the `main` module, which a request with a token of the caller's
  * reaches, fails with `ModuleUnavailable("setglobalaccountstatus")`.
  * {{{
  * wiki.call(
  *   SetGlobalAccountStatus(
  *     SetGlobalAccountStatusParams("ExampleVandal")
  *       .locked(SetGlobalAccountStatusParams.Locked.Lock)
  *       .reason("Cross-wiki abuse")
  *   )
  * )
  * }}}
  */
object SetGlobalAccountStatus:

  def apply(params: SetGlobalAccountStatusParams): ApiCall[GlobalStatusResult] =
    new ApiCall[GlobalStatusResult]:
      def request: ApiRequest = params.toRequest

      def decode(response: ApiResponse): GlobalStatusResult =
        if response.isDryRun then GlobalStatusResult.DryRun(request)
        else read(response)

      override def mapError(error: WikiError): WikiError = GlobalStatusError.from(error)

  private val Name = SetGlobalAccountStatusParams.meta.name

  private def read(response: ApiResponse): GlobalStatusResult =
    response.body.objOpt.flatMap(_.value.get("error")).foreach { error =>
      throw GlobalStatusError.from(refusal(error))
    }
    val answer = answerOf(response, Name)
    val hidden = requiredKey[String](answer, Name, "hidden") match
      case ""           => None
      case "lists"      => Some(HiddenLevel.Lists)
      case "suppressed" => Some(HiddenLevel.Suppressed)
      case other => throw IllegalArgumentException(s"$Name: key hidden: unknown level $other")
    GlobalStatusResult.Changed(requiredKey[Boolean](answer, Name, "locked"), hidden)

  /** The `ApiError` of the messages under `error` (`ApiErrorFormatter::arrayFromStatus`, a list
    * that `ApiResult::addValue` appends to `error`), each message's module this one unless it names
    * its own.
    */
  private def refusal(error: ujson.Value): ApiError =
    def messages(value: ujson.Value): List[ApiMessage] = value match
      case ujson.Arr(items) => items.toList.flatMap(messages)
      case obj: ujson.Obj if obj.value.get("code").exists(_.strOpt.isDefined) =>
        def text(key: String) = obj.value.get(key).flatMap(_.strOpt)
        List(
          ApiMessage(
            text("code").get,
            text("text").getOrElse(""),
            text("module").orElse(Some(Name)),
            obj.value.getOrElse("data", ujson.Null)
          )
        )
      case _ => Nil
    messages(error) match
      case first :: rest => ApiError(first.code, first.text, first.module, first.data, rest)
      case Nil           =>
        throw IllegalArgumentException(s"$Name: the answer's error holds no message with a code")

/** What `action=setglobalaccountstatus` can fail with, beyond the errors every request has. Each
  * case keeps the original error as its cause. The module checks no block of the caller, so there
  * is no blocked case.
  */
sealed abstract class GlobalStatusError(message: String) extends ModuleError(message)

object GlobalStatusError:

  /** The account has more global edits than CentralAuth lets anyone hide
    * (`centralauth-admin-too-many-edits`, `CentralAuthUser::HIDE_CONTRIBLIMIT`, 1000); a lock
    * without a hide is not limited.
    */
  final case class TooManyEdits(info: String) extends GlobalStatusError(s"too many edits: $info")

  /** No global account of that name, or one suppressed from a caller without `centralauth-suppress`
    * (`nosuchuser`).
    */
  final case class NoSuchAccount(info: String) extends GlobalStatusError(s"no such account: $info")

  /** The account changed since the caller looked: `editconflict`, a `statecheck` that is not the
    * account's state hash, or `centralauth-state-mismatch`, a change made while this one was
    * applied.
    */
  final case class StateMismatch(info: String) extends GlobalStatusError(s"state mismatch: $info")

  /** The caller may not do this; `code` is the server's: `permissiondenied` or a `badaccess-*` code
    * (no `centralauth-lock`), `centralauth-admin-not-authorized` (no `centralauth-suppress` for a
    * hide), `centralauth-admin-cannot-lock-self` or
    * `centralauth-admin-cannot-lock-temporary-account`.
    */
  final case class NotAllowed(code: String, info: String) extends GlobalStatusError(s"$code: $info")
  final case class RateLimited(attempts: Int)
      extends GlobalStatusError(s"rate limited after $attempts attempts")
  final case class ReadOnly(attempts: Int)
      extends GlobalStatusError(s"read-only after $attempts attempts")
  final case class Other(error: WikiError) extends GlobalStatusError(error.getMessage):
    initCause(error)

  private val NotAllowedCodes: Set[String] = Set(
    "permissiondenied",
    "centralauth-admin-not-authorized",
    "centralauth-admin-cannot-lock-self",
    "centralauth-admin-cannot-lock-temporary-account"
  )

  /** `SetGlobalAccountStatus`'s `mapError`: `ModuleUnavailable` for an unknown action, else
    * `BindingSupport.writeError` with the action's own codes.
    */
  private[wikimedia] def from(error: WikiError): WikiError =
    ModuleUnavailable.fromError(SetGlobalAccountStatusParams.meta)(error) match
      case unavailable: ModuleUnavailable => unavailable
      case _                              => writeError(error)(fromApi, RateLimited(_), ReadOnly(_))

  private def fromApi(error: ApiError): GlobalStatusError =
    val info = error.info
    error.code match
      case "centralauth-admin-too-many-edits"                             => TooManyEdits(info)
      case "nosuchuser"                                                   => NoSuchAccount(info)
      case "editconflict" | "centralauth-state-mismatch"                  => StateMismatch(info)
      case code if NotAllowedCodes(code) || code.startsWith("badaccess-") => NotAllowed(code, info)
      case _                                                              => Other(error)
