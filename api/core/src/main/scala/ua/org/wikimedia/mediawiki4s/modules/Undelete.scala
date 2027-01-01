package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.model.UndeleteResult
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.PageTitle

import BindingSupport.*

/** The parameters of `action=undelete`, generated from the snapshot, in the order they were set.
  * The token is the session's. https://www.mediawiki.org/wiki/API:Undelete
  */
export generated.UndeleteParams

/** Response tier: fixed (`model.UndeleteResult`).
  *
  * Restores deleted revisions of a page, all of them or those `timestamps` and `fileids` name.
  * Failures: `UndeleteError`.
  * {{{
  * wiki.call(Undelete("Example page", "Deleted by mistake"))
  * }}}
  */
object Undelete:

  private[mediawiki4s] val TitleKey: DeclaredKey[PageTitle] = DeclaredKey[PageTitle]("title")

  def apply(params: UndeleteParams): ApiCall[UndeleteResult] =
    new ApiCall[UndeleteResult]:
      def request: ApiRequest = params.toRequest

      def decode(response: ApiResponse): UndeleteResult =
        if response.isDryRun then UndeleteResult.DryRun(request)
        else readAnswer(response, "undelete")(read)

      override def mapError(error: WikiError): WikiError = UndeleteError.from(error)

  /** Restores every deleted revision of `title`: `UndeleteParams(title).reason(reason)`. */
  def apply(title: PageTitle, reason: String): ApiCall[UndeleteResult] =
    apply(UndeleteParams(title).reason(reason))

  private def read(undelete: ujson.Obj): UndeleteResult =
    UndeleteResult.Restored(
      TitleKey.required(undelete),
      requiredKey[Int](undelete, "undelete", "revisions"),
      requiredKey[Int](undelete, "undelete", "fileversions")
    )

/** What `action=undelete` can fail with, beyond the errors every request has. Each case keeps the
  * original error as its cause.
  */
sealed abstract class UndeleteError(message: String) extends ModuleError(message)

object UndeleteError:

  /** Nothing was restored: the page has no deleted revisions, or none of those named. For a page
    * with nothing in the archive `UndeletePage::undeleteRevisions` returns a status that is OK with
    * the non-fatal error `undelete-no-results`; `ApiUndelete::execute` adds it to the answer's
    * errors and then, nothing being restored, fails with `cantundelete`. The answer lists both,
    * `undelete-no-results` first, so the `ApiError` has that code and `cantundelete` in `others`;
    * `cantundelete` alone is mapped too.
    */
  final case class NothingToRestore(info: String)
      extends UndeleteError(s"nothing to restore: $info")

  /** The user may not restore this page; `code` is the server's (a protection code among them). */
  final case class NotAllowed(code: String, info: String) extends UndeleteError(s"$code: $info")
  final case class Blocked(info: String) extends UndeleteError(s"blocked: $info")
  final case class RateLimited(attempts: Int)
      extends UndeleteError(s"rate limited after $attempts attempts")
  final case class ReadOnly(attempts: Int)
      extends UndeleteError(s"read-only after $attempts attempts")
  final case class Other(error: WikiError) extends UndeleteError(error.getMessage):
    initCause(error)

  private val nothingRestored = Set("undelete-no-results", "cantundelete")

  /** `Undelete`'s `mapError`. */
  private[mediawiki4s] def from(error: WikiError): WikiError =
    writeError(error)(fromApi, RateLimited(_), ReadOnly(_))

  private def fromApi(error: ApiError): UndeleteError =
    val info = error.info
    error.code match
      case code if nothingRestored(code)                          => NothingToRestore(info)
      case code if ProtectionCodes(code) || NotAllowedCodes(code) => NotAllowed(code, info)
      case code if BlockedCodes(code)                             => Blocked(info)
      case _                                                      => Other(error)
