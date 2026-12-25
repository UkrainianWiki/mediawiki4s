package ua.org.wikimedia.mediawiki4s.modules

import java.time.format.DateTimeFormatter
import java.time.{Instant, ZoneOffset}

import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.id.{LogId, RevisionId}
import ua.org.wikimedia.mediawiki4s.model.{RevDelItem, RevisionDeleteResult}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The parameters of `action=revisiondelete`, generated from the snapshot, in the order they were
  * set. The required `type` and `ids` go to `apply`. The token is the session's.
  * https://www.mediawiki.org/wiki/API:Revisiondelete
  */
export generated.RevisionDeleteParams

/** Response tier: fixed (`model.RevisionDeleteResult`).
  *
  * Failures: `RevisionDeleteError`. An item the wiki refuses is a `RevDelItem` with `ok = false`.
  *
  * [[revisions]], [[archived]] and [[logEntries]] name their items by the kind's own id; [[apply]]
  * takes any kind (file versions, `tags` too) and names its items by the wiki's number.
  *
  * The typed forms send an empty `hide` or `show` not at all. The wiki refuses, as a whole, a
  * request that hides and shows nothing, and one that names a part in both (`badparams`, with the
  * messages `apierror-revdel-paramneeded` and `apierror-revdel-mutuallyexclusive`;
  * `ApiRevisionDelete::execute`): that error is `RevisionDeleteError.Other`.
  */
object RevisionDelete:

  /** Any kind of item, as `params` set it; each item named by the number the wiki answers. */
  def apply(params: RevisionDeleteParams): ApiCall[RevisionDeleteResult[Long]] =
    typed(params)(identity)

  /** The revisions `ids` (`type=revision`); `target` may be left out, the wiki finds the page from
    * the ids. Hides and shows the parts named, sets `suppress` and gives the log `reason`.
    */
  def revisions(
      target: Option[PageTitle],
      ids: Seq[RevisionId],
      hide: Seq[RevisionDeleteParams.Hide],
      show: Seq[RevisionDeleteParams.Show],
      suppress: RevisionDeleteParams.Suppress,
      reason: String
  ): ApiCall[RevisionDeleteResult[RevisionId]] =
    val chosen = RevisionDeleteParams(RevisionDeleteParams.Type.Revision, ids.map(_.value.toString))
    val targeted = target.fold(chosen)(t => chosen.target(t))
    typed(change(targeted, hide, show, suppress, reason))(RevisionId(_))

  /** The deleted revisions of `target` saved at `at` (`type=archive`). The wiki names a deleted
    * revision by its timestamp (`yyyyMMddHHmmss`, UTC, whole seconds), so every deleted revision of
    * that page saved in one second is one item, and an item reads back as that second. An instant
    * with a fraction of a second is refused when the request is built (inside `F`, before anything
    * is sent) with an `IllegalArgumentException`: it would otherwise name the whole second.
    */
  def archived(
      target: PageTitle,
      at: Seq[Instant],
      hide: Seq[RevisionDeleteParams.Hide],
      show: Seq[RevisionDeleteParams.Show],
      suppress: RevisionDeleteParams.Suppress,
      reason: String
  ): ApiCall[RevisionDeleteResult[Instant]] =
    def params: RevisionDeleteParams =
      val names = at.iterator.map(archiveName).toVector
      val chosen = RevisionDeleteParams(RevisionDeleteParams.Type.Archive, names)
      change(chosen.target(target), hide, show, suppress, reason)
    typed(params)(number => Instant.from(ArchiveTimestamp.parse(number.toString)))

  /** The log entries `ids` (`type=logging`); no target is sent, the wiki needs none for log
    * entries. Hides and shows the parts named (`content` the action and target), sets `suppress`
    * and gives the log `reason`.
    */
  def logEntries(
      ids: Seq[LogId],
      hide: Seq[RevisionDeleteParams.Hide],
      show: Seq[RevisionDeleteParams.Show],
      suppress: RevisionDeleteParams.Suppress,
      reason: String
  ): ApiCall[RevisionDeleteResult[LogId]] =
    val chosen = RevisionDeleteParams(RevisionDeleteParams.Type.Logging, ids.map(_.value.toString))
    typed(change(chosen, hide, show, suppress, reason))(LogId(_))

  /** A deleted revision's name in `type=archive`: its timestamp as MediaWiki writes it. */
  private val ArchiveTimestamp =
    DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withZone(ZoneOffset.UTC)

  private def archiveName(instant: Instant): String =
    if instant.getNano != 0 then
      throw new IllegalArgumentException(
        s"RevisionDelete.archived: $instant is not a whole second; " +
          "MediaWiki names a deleted revision by its second (yyyyMMddHHmmss)"
      )
    ArchiveTimestamp.format(instant)

  private def change(
      params: RevisionDeleteParams,
      hide: Seq[RevisionDeleteParams.Hide],
      show: Seq[RevisionDeleteParams.Show],
      suppress: RevisionDeleteParams.Suppress,
      reason: String
  ): RevisionDeleteParams =
    val hidden = if hide.isEmpty then params else params.hide(hide*)
    val shown = if show.isEmpty then hidden else hidden.show(show*)
    shown.suppress(suppress).reason(reason)

  private def typed[Id](params: => RevisionDeleteParams)(
      idOf: Long => Id
  ): ApiCall[RevisionDeleteResult[Id]] =
    new ApiCall[RevisionDeleteResult[Id]]:
      def request: ApiRequest = params.toRequest

      def decode(response: ApiResponse): RevisionDeleteResult[Id] =
        if response.isDryRun then RevisionDeleteResult.DryRun(request)
        else
          val items = response.body("revisiondelete")("items").arr.toVector
          RevisionDeleteResult.Done(items.map(item(_, idOf)))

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

  /** One item; its id is read as a number, or a string of digits. */
  private def item[Id](item: ujson.Value, idOf: Long => Id): RevDelItem[Id] =
    val errors = refusals(item)
    val ok = errors.isEmpty
    RevDelItem(
      idOf(BindingSupport.wholeNumber.read(item("id"))),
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
