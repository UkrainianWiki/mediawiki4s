package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.model.RevDelItem
import ua.org.wikimedia.mediawiki4s.model.RevisionDeleteResult

/** The parameters of `action=revisiondelete`, generated from the snapshot, in the order they were
  * set. The required `type` and `ids` go to `apply`. The token is the session's.
  * https://www.mediawiki.org/wiki/API:Revisiondelete
  */
export generated.RevisionDeleteParams

/** Response tier: fixed (`model.RevisionDeleteResult`).
  *
  * Failures: `RevisionDeleteError`. An item the wiki refuses is a `RevDelItem` with `ok = false`.
  */
object RevisionDelete:

  def apply(params: RevisionDeleteParams): ApiCall[RevisionDeleteResult] =
    new ApiCall[RevisionDeleteResult]:
      def request: ApiRequest = params.toRequest

      def decode(response: ApiResponse): RevisionDeleteResult =
        if response.isDryRun then RevisionDeleteResult.DryRun(request)
        else
          val items = response.body("revisiondelete")("items").arr.toVector
          RevisionDeleteResult.Done(items.map(item))

      override def mapError(error: WikiError): WikiError = RevisionDeleteError.from(error)

  /** The codes of an item's refusals. A `revdelete-only-restricted` warning counts: the wiki
    * skipped the item and counted it as failed.
    */
  private def refusals(item: ujson.Value): Vector[String] =
    def codes(key: String): Vector[String] =
      item.obj
        .get(key)
        .flatMap(_.arrOpt)
        .fold(Vector.empty[String]) { messages =>
          for
            message <- messages.toVector
            fields <- message.objOpt
            code <- fields.get("code")
            text <- code.strOpt
          yield text
        }
    codes("errors") ++ codes("warnings").filter(_ == OnlyRestricted)

  private val OnlyRestricted = "revdelete-only-restricted"

  /** A revision's hidden text. */
  private val TextHidden = "texthidden"

  /** A file version's hidden file. */
  private val ContentHidden = "contenthidden"

  /** A log entry's hidden action. */
  private val ActionHidden = "actionhidden"

  /** A hidden comment. */
  private val CommentHidden = "commenthidden"

  /** A hidden user. */
  private val UserHidden = "userhidden"

  private def flag(item: ujson.Value, key: String): Boolean =
    item.obj.get(key).exists(_.boolOpt.contains(true))

  private def item(item: ujson.Value): RevDelItem =
    val errors = refusals(item)
    val ok = errors.isEmpty
    RevDelItem(
      item("id").num.toLong,
      ok,
      errors,
      flag(item, TextHidden) || flag(item, ContentHidden) || flag(item, ActionHidden),
      flag(item, CommentHidden),
      flag(item, UserHidden)
    )

/** What `action=revisiondelete` can fail with as a whole, beyond the errors every request has. Each
  * case keeps the original error as its cause.
  */
sealed abstract class RevisionDeleteError(message: String) extends ModuleError(message)

object RevisionDeleteError:

  /** The wiki cannot tell which page the ids belong to (`needtarget`; named `revdel-needtarget` in
    * older sources): give `target`.
    */
  final case class NeedTarget(info: String) extends RevisionDeleteError(s"target needed: $info")

  /** The change would hide the item from administrators alone, with no field hidden. */
  final case class OnlyRestricted(info: String)
      extends RevisionDeleteError(s"only restricted: $info")

  /** The account lacks a right: `permissiondenied` or a `badaccess-*` code. */
  final case class NotAllowed(code: String, info: String)
      extends RevisionDeleteError(s"$code: $info")

  /** The account is blocked from the target page (`ApiRevisionDelete::execute` asks
    * `PermissionManager::isBlockedFrom` and answers `blocked` or `autoblocked`).
    */
  final case class Blocked(info: String) extends RevisionDeleteError(s"blocked: $info")
  final case class RateLimited(attempts: Int)
      extends RevisionDeleteError(s"rate limited after $attempts attempts")
  final case class ReadOnly(attempts: Int)
      extends RevisionDeleteError(s"read-only after $attempts attempts")

  final case class Other(error: WikiError) extends RevisionDeleteError(error.getMessage):
    initCause(error)

  /** `RevisionDelete`'s `mapError` (`BindingSupport.writeError`): the typed error for an API
    * failure or for retries exhausted by `ratelimited` or `readonly`; other failures stay as they
    * are.
    */
  private[mediawiki4s] def from(error: WikiError): WikiError =
    BindingSupport.writeError(error)(fromApi, RateLimited(_), ReadOnly(_))

  private def fromApi(error: ApiError): RevisionDeleteError =
    error.code match
      case "needtarget" | "revdel-needtarget" => NeedTarget(error.info)
      case "revdelete-only-restricted"        => OnlyRestricted(error.info)
      case code if code == "permissiondenied" || code.startsWith("badaccess-") =>
        NotAllowed(code, error.info)
      case code if BindingSupport.BlockedCodes(code) => Blocked(error.info)
      case _                                         => Other(error)
