package ua.org.wikimedia.mediawiki4s.wikimedia

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.ApiMessage
import ua.org.wikimedia.mediawiki4s.ModuleError
import ua.org.wikimedia.mediawiki4s.WikiError
import ua.org.wikimedia.mediawiki4s.api.ApiCall
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport.answerOf
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport.requiredKey
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport.writeError
import ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable
import ua.org.wikimedia.mediawiki4s.wikimedia.model.GlobalAccountState
import ua.org.wikimedia.mediawiki4s.wikimedia.model.GlobalStatusResult
import ua.org.wikimedia.mediawiki4s.wikimedia.model.HiddenLevel

/** The parameters of `action=setglobalaccountstatus` (CentralAuth), generated from the Wikimedia
  * snapshot, in the order they were set. The required `user` goes to `apply`; the token, of the
  * type `setglobalaccountstatus`, is the session's.
  * https://www.mediawiki.org/wiki/Extension:CentralAuth/API
  */
export generated.SetGlobalAccountStatusParams

/** Response tier: fixed (`model.GlobalStatusResult`).
  *
  * Locks, unlocks, hides or unhides a global account; `locked` or `hidden` must be set to a value
  * other than `""` (else the `ApiError` `missingparam`, as [[GlobalStatusError.Other]]), and
  * `reason` must be set: master's `adminLockHide` takes a non-null string, so a request without it
  * fails with `internal_api_error_TypeError` (as `Other`) before anything changes. Failures:
  * [[GlobalStatusError]]; the result's state may differ from what was asked
  * (`GlobalStatusResult.Changed`).
  *
  * Read from CentralAuth's `ApiSetGlobalAccountStatus::execute` and
  * `CentralAuthUser::adminLockHide` at commit 019564c65350059e90bf73e52ac4218b87326aba of its
  * master branch, and REL1_43's, whose API module answers in the same shape. The module dies with
  * an API error (`errors`) for a missing right, an account that does not exist or is suppressed
  * from the caller, and a failed `statecheck`. A refusal of `adminLockHide` (no right to hide, too
  * many edits to hide, locking oneself, a state changed meanwhile) is not an API error: the server
  * answers HTTP 200 with the status's messages under `error` and the account's state beside them,
  * so this decoder reads `error` first and fails with the typed error of its first message (the
  * others are the cause's `others`), carrying that state as `stateAfter`.
  *
  * A refusal may have left part of the change applied. REL1_43 does not roll back: it locks (the
  * lock's hook fired, the sessions ended), then sets the hidden level, suppresses the local
  * accounts whatever that step reported, and merges both failures. Master rolls a lock back when
  * the hide that follows it fails, but does not check the rollback, so a concurrent change of the
  * account leaves it locked. After any refusal the caller reads the account again
  * (`GlobalUserInfo`) rather than trust `stateAfter` or assume nothing changed.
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
      throw GlobalStatusError.refused(refusal(error), Try(state(response)).toOption)
    }
    val after = state(response)
    GlobalStatusResult.Changed(after.locked, after.hidden)

  /** The account's state in the answer; an absent key or an unknown level fails loudly. */
  private def state(response: ApiResponse): GlobalAccountState =
    val answer = answerOf(response, Name)
    val hidden = requiredKey[String](answer, Name, "hidden") match
      case ""           => None
      case "lists"      => Some(HiddenLevel.Lists)
      case "suppressed" => Some(HiddenLevel.Suppressed)
      case other => throw IllegalArgumentException(s"$Name: key hidden: unknown level $other")
    GlobalAccountState(requiredKey[Boolean](answer, Name, "locked"), hidden)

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
sealed abstract class GlobalStatusError(message: String) extends ModuleError(message):

  /** The account's state the server sent beside a refusal of `adminLockHide` (an answer with
    * `error`), which may show part of the change applied; `None` for a failure the module died with
    * (`errors`), for exhausted retries, and for a refusal whose state could not be read.
    */
  def stateAfter: Option[GlobalAccountState]

object GlobalStatusError:

  /** The account has more global edits than CentralAuth lets anyone hide
    * (`centralauth-admin-too-many-edits`, `CentralAuthUser::HIDE_CONTRIBLIMIT`, 1000); a lock
    * without a hide is not limited.
    */
  final case class TooManyEdits(info: String, stateAfter: Option[GlobalAccountState])
      extends GlobalStatusError(s"too many edits: $info")

  /** No global account of that name, or one suppressed from a caller without `centralauth-suppress`
    * (`nosuchuser`).
    */
  final case class NoSuchAccount(info: String) extends GlobalStatusError(s"no such account: $info"):
    def stateAfter: Option[GlobalAccountState] = None

  /** The account changed since the caller looked: `editconflict`, a `statecheck` that is not the
    * account's state hash, or `centralauth-state-mismatch`, a change made while this one was
    * applied.
    */
  final case class StateMismatch(info: String, stateAfter: Option[GlobalAccountState])
      extends GlobalStatusError(s"state mismatch: $info")

  /** The caller may not do this; `code` is the server's: `permissiondenied` or a `badaccess-*` code
    * (no `centralauth-lock`), `centralauth-admin-not-authorized` (no `centralauth-suppress` for a
    * hide), `centralauth-admin-cannot-lock-self` or
    * `centralauth-admin-cannot-lock-temporary-account`.
    */
  final case class NotAllowed(code: String, info: String, stateAfter: Option[GlobalAccountState])
      extends GlobalStatusError(s"$code: $info")
  final case class RateLimited(attempts: Int)
      extends GlobalStatusError(s"rate limited after $attempts attempts"):
    def stateAfter: Option[GlobalAccountState] = None
  final case class ReadOnly(attempts: Int)
      extends GlobalStatusError(s"read-only after $attempts attempts"):
    def stateAfter: Option[GlobalAccountState] = None
  final case class Other(error: WikiError, stateAfter: Option[GlobalAccountState])
      extends GlobalStatusError(error.getMessage):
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
      case _ => writeError(error)(fromApi(_, None), RateLimited(_), ReadOnly(_))

  /** The typed error of a refusal of `adminLockHide` that the server answered beside `stateAfter`.
    */
  private[wikimedia] def refused(
      error: ApiError,
      stateAfter: Option[GlobalAccountState]
  ): GlobalStatusError =
    val typed = fromApi(error, stateAfter)
    if Option(typed.getCause).isEmpty then typed.initCause(error): Unit
    typed

  private def fromApi(error: ApiError, state: Option[GlobalAccountState]): GlobalStatusError =
    val info = error.info
    error.code match
      case "centralauth-admin-too-many-edits"            => TooManyEdits(info, state)
      case "nosuchuser"                                  => NoSuchAccount(info)
      case "editconflict" | "centralauth-state-mismatch" => StateMismatch(info, state)
      case code if NotAllowedCodes(code) || code.startsWith("badaccess-") =>
        NotAllowed(code, info, state)
      case _ => Other(error, state)
