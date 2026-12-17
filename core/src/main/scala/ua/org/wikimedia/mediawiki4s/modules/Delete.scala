package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.model.DeleteResult

import BindingSupport.BlockedCodes
import BindingSupport.NotAllowedCodes
import BindingSupport.ProtectionCodes
import BindingSupport.answerOf
import BindingSupport.flagOf
import BindingSupport.requiredKey
import BindingSupport.singleValue
import BindingSupport.wireName
import BindingSupport.writeError

/** The parameters of `action=delete`, generated from the snapshot, in the order they were set. The
  * token is the session's. https://www.mediawiki.org/wiki/API:Delete
  */
export generated.DeleteParams

/** Response tier: fixed (`model.DeleteResult`).
  *
  * Deletes a page, or an old version of a file (`oldimage`). Failures: `DeleteError`. A deletion
  * whose answer is lost is not sent again: the transport failure surfaces unchanged and the caller
  * finds out with `wiki.pages.exists`.
  *
  * An answer with neither a log id nor `scheduled` fails with [[DeleteError.Other]] holding the
  * `ApiError` `delete-failure`: `ApiDelete::execute` sends `logid = null` when the deletion's
  * status is good enough to go on but holds no deletion (the page was gone by the time it was to be
  * deleted, or a hook stopped it with a warning).
  * {{{
  * wiki.call(Delete("Example page", "Duplicate"))
  * }}}
  */
object Delete:

  def apply(params: DeleteParams): ApiCall[DeleteResult] =
    new ApiCall[DeleteResult]:
      def request: ApiRequest = params.toRequest

      def decode(response: ApiResponse): DeleteResult =
        if response.isDryRun then DeleteResult.DryRun(request)
        else read(answerOf(response, "delete"))

      override def mapError(error: WikiError): WikiError =
        DeleteError.from(error, singleValue(params.toParams, wireName(DeleteParams.meta, "title")))

  /** Deletes the page `title`: `DeleteParams().title(title).reason(reason)`. */
  def apply(title: String, reason: String): ApiCall[DeleteResult] =
    apply(DeleteParams().title(title).reason(reason))

  private def read(delete: ujson.Obj): DeleteResult =
    val title = requiredKey[String](delete, "delete", "title")
    if flagOf(delete, "scheduled") then DeleteResult.Scheduled(title)
    else
      delete.value.get("logid") match
        case None | Some(ujson.Null) =>
          throw DeleteError.Other(
            ApiError(
              "delete-failure",
              s"action=delete answered neither a log id nor scheduled for $title",
              Some("delete"),
              data = delete
            )
          )
        case Some(_) => DeleteResult.Deleted(title, requiredKey[Long](delete, "delete", "logid"))

/** What `action=delete` can fail with, beyond the errors every request has. Each case keeps the
  * original error as its cause.
  */
sealed abstract class DeleteError(message: String) extends ModuleError(message)

object DeleteError:

  /** The page does not exist (`missingtitle`). `title` is the `title` of the request; a deletion by
    * page id has no title, so its `missingtitle` or `nosuchpageid` stays [[Other]].
    */
  final case class Missing(title: String) extends DeleteError(s"page missing: $title")

  /** The page has more revisions than the wiki lets this user delete (`bigdelete`). */
  final case class TooBig(info: String) extends DeleteError(s"too big: $info")

  /** The user may not delete this page; `code` is the server's (a protection code among them). */
  final case class NotAllowed(code: String, info: String) extends DeleteError(s"$code: $info")
  final case class Blocked(info: String) extends DeleteError(s"blocked: $info")
  final case class RateLimited(attempts: Int)
      extends DeleteError(s"rate limited after $attempts attempts")
  final case class ReadOnly(attempts: Int)
      extends DeleteError(s"read-only after $attempts attempts")
  final case class Other(error: WikiError) extends DeleteError(error.getMessage):
    initCause(error)

  /** `Delete`'s `mapError`; `title` is the request's `title`, `None` for a deletion by page id. */
  private[mediawiki4s] def from(error: WikiError, title: Option[String]): WikiError =
    writeError(error)(fromApi(_, title), RateLimited(_), ReadOnly(_))

  private def fromApi(error: ApiError, title: Option[String]): DeleteError =
    val info = error.info
    error.code match
      case "missingtitle" | "nosuchpageid" => title.fold(Other(error))(Missing(_))
      case "bigdelete"                     => TooBig(info)
      case code if ProtectionCodes(code) || NotAllowedCodes(code) => NotAllowed(code, info)
      case code if BlockedCodes(code)                             => Blocked(info)
      case _                                                      => Other(error)
