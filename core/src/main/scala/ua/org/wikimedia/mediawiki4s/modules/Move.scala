package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.model.MoveResult
import ua.org.wikimedia.mediawiki4s.model.SubpageMove
import ua.org.wikimedia.mediawiki4s.model.SubpageMoves
import ua.org.wikimedia.mediawiki4s.model.TalkMove

import BindingSupport.BlockedCodes
import BindingSupport.NotAllowedCodes
import BindingSupport.ProtectionCodes
import BindingSupport.answerOf
import BindingSupport.flagOf
import BindingSupport.objectOf
import BindingSupport.requiredKey
import BindingSupport.singleValue
import BindingSupport.wireName
import BindingSupport.writeError

/** The parameters of `action=move`, generated from the snapshot, in the order they were set. The
  * token is the session's. https://www.mediawiki.org/wiki/API:Move
  */
export generated.MoveParams

/** Response tier: fixed (`model.MoveResult`).
  *
  * Moves a page, and on request its talk page and subpages. Failures: `MoveError`. A move whose
  * answer is lost is not sent again: the transport failure surfaces unchanged and the caller finds
  * out with `wiki.pages.exists`.
  * {{{
  * wiki.call(Move("Example one", "Example two", "Renamed"))
  * }}}
  */
object Move:

  def apply(params: MoveParams): ApiCall[MoveResult] =
    new ApiCall[MoveResult]:
      def request: ApiRequest = params.toRequest

      def decode(response: ApiResponse): MoveResult =
        if response.isDryRun then MoveResult.DryRun(request)
        else read(answerOf(response, "move"))

      override def mapError(error: WikiError): WikiError =
        MoveError.from(error, singleValue(params.toParams, wireName(MoveParams.meta, "from")))

  /** Moves the page `from` to `to`, leaving a redirect: `MoveParams(to).from(from).reason(reason)`.
    */
  def apply(from: String, to: String, reason: String): ApiCall[MoveResult] =
    apply(MoveParams(to).from(from).reason(reason))

  private def read(move: ujson.Obj): MoveResult =
    MoveResult.Moved(
      requiredKey[String](move, "move", "from"),
      requiredKey[String](move, "move", "to"),
      flagOf(move, "redirectcreated"),
      flagOf(move, "moveoverredirect"),
      talk(move),
      subpages(move, "subpages"),
      subpages(move, "subpages-talk")
    )

  private def talk(move: ujson.Obj): Option[TalkMove] =
    if move.value.contains("talkmove-errors") then
      Some(TalkMove.Failed(Pipeline.messages(move.value.get("talkmove-errors"))))
    else if move.value.contains("talkfrom") then
      Some(
        TalkMove.Moved(
          requiredKey[String](move, "move", "talkfrom"),
          requiredKey[String](move, "move", "talkto"),
          flagOf(move, "talkmoveoverredirect")
        )
      )
    else None

  /** `ApiMove::moveSubpages`: an array of subpages, or an object with the `errors` of a refusal. */
  private def subpages(move: ujson.Obj, key: String): SubpageMoves =
    move.value.get(key) match
      case None | Some(ujson.Null) => SubpageMoves.NotAttempted
      case Some(ujson.Arr(items))  =>
        SubpageMoves.Done(items.iterator.map(i => subpage(objectOf(i, key), key)).toVector)
      case Some(refused: ujson.Obj) =>
        SubpageMoves.Refused(Pipeline.messages(refused.value.get("errors")))
      case Some(other) =>
        throw IllegalArgumentException(
          s"$key: neither an array nor an object: ${ApiResponse.shown(other)}"
        )

  private def subpage(page: ujson.Obj, key: String): SubpageMove =
    val from = requiredKey[String](page, key, "from")
    if page.value.contains("errors") then
      SubpageMove.Failed(from, Pipeline.messages(page.value.get("errors")))
    else SubpageMove.Moved(from, requiredKey[String](page, key, "to"))

/** What `action=move` can fail with, beyond the errors every request has. Each case keeps the
  * original error as its cause.
  */
sealed abstract class MoveError(message: String) extends ModuleError(message)

object MoveError:

  /** The page to move does not exist (`missingtitle`). `title` is the `from` of the request; a move
    * by page id (`fromid`) has no title, so its `missingtitle` or `nosuchpageid` stays [[Other]].
    */
  final case class Missing(title: String) extends MoveError(s"page missing: $title")

  /** A page exists at the target and the move may not replace it (`articleexists`). */
  final case class TargetExists(info: String) extends MoveError(s"target exists: $info")

  /** The source and the target are the same page (`selfmove`). */
  final case class SelfMove(info: String) extends MoveError(s"self move: $info")

  /** The page or the target title is protected (`protectedpage`, `cascadeprotected`,
    * `protectedtitle`).
    */
  final case class Protected(info: String) extends MoveError(s"protected: $info")

  /** The user may not move this page, or not to this title; `code` is the server's. */
  final case class NotAllowed(code: String, info: String) extends MoveError(s"$code: $info")
  final case class Blocked(info: String) extends MoveError(s"blocked: $info")
  final case class RateLimited(attempts: Int)
      extends MoveError(s"rate limited after $attempts attempts")
  final case class ReadOnly(attempts: Int) extends MoveError(s"read-only after $attempts attempts")
  final case class Other(error: WikiError) extends MoveError(error.getMessage):
    initCause(error)

  /** `Move`'s `mapError`; `title` is the request's `from`, `None` for a move by page id. */
  private[mediawiki4s] def from(error: WikiError, title: Option[String]): WikiError =
    writeError(error)(fromApi(_, title), RateLimited(_), ReadOnly(_))

  private def fromApi(error: ApiError, title: Option[String]): MoveError =
    val info = error.info
    error.code match
      case "missingtitle" | "nosuchpageid" => title.fold(Other(error))(Missing(_))
      case "articleexists"                 => TargetExists(info)
      case "selfmove"                      => SelfMove(info)
      case code if ProtectionCodes(code)   => Protected(info)
      case code if NotAllowedCodes(code)   => NotAllowed(code, info)
      case code if BlockedCodes(code)      => Blocked(info)
      case _                               => Other(error)
