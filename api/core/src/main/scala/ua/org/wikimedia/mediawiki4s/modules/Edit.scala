package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.PageTitle

import BindingSupport.readAnswer

/** The parameters of `action=edit`, generated from the snapshot, in the order they were set. The
  * token is the session's. https://www.mediawiki.org/wiki/API:Edit
  */
export generated.EditParams

/** Response tier: fixed (`model.EditResult`).
  *
  * Failures: `EditError`.
  */
object Edit:

  private[mediawiki4s] val PageIdKey: DeclaredKey[PageId] = DeclaredKey[PageId]("pageid")
  private[mediawiki4s] val TitleKey: DeclaredKey[PageTitle] = DeclaredKey[PageTitle]("title")
  private[mediawiki4s] val OldRevIdKey: DeclaredKey[RevisionId] =
    DeclaredKey[RevisionId]("oldrevid")
  private[mediawiki4s] val NewRevIdKey: DeclaredKey[RevisionId] =
    DeclaredKey[RevisionId]("newrevid")

  def apply(params: EditParams): ApiCall[EditResult] =
    new ApiCall[EditResult]:
      def request: ApiRequest = params.toRequest

      def decode(response: ApiResponse): EditResult =
        if response.isDryRun then EditResult.DryRun(request)
        else readAnswer(response, "edit")(read)

      override def mapError(error: WikiError): WikiError = EditError.from(error, title)

      /** The page's title when the edit is addressed by title; `None` for a page id. */
      private def title: Option[String] =
        params.get("title").collect { case Single(t) => t }

  private def read(edit: ujson.Obj): EditResult =
    edit("result").str match
      case "Success" =>
        val pageId = PageIdKey.required(edit)
        val title = TitleKey.required(edit)
        if edit.value.get("nochange").exists(_.boolOpt.contains(true)) then
          EditResult.Unchanged(pageId, title)
        else
          EditResult.Saved(
            pageId,
            title,
            OldRevIdKey.optionalId(edit),
            NewRevIdKey.required(edit),
            Instant.parse(edit("newtimestamp").str),
            edit.value.get("new").exists(_.boolOpt.contains(true))
          )
      case other =>
        throw EditError.Other(
          ApiError(
            "edit-failure",
            s"action=edit answered result=$other",
            Some("edit"),
            data = edit
          )
        )

/** What `action=edit` can fail with, beyond the errors every request has. */
sealed abstract class EditError(message: String) extends ModuleError(message)

object EditError:
  final case class Conflict(info: String) extends EditError(s"edit conflict: $info")
  final case class AlreadyExists(info: String) extends EditError(s"page exists: $info")

  /** An edit by title of a page that must exist (`nocreate`). `title` is the page's title, both
    * when the wiki answers `missingtitle` (its own text stays reachable through `getCause`) and
    * when `wiki.pages.edit` finds no page to read. An edit by page id of a page that does not exist
    * answers `nosuchpageid`, and any `missingtitle` answer to it stays [[Other]] too, since there
    * is no title to give: do not rely on `Missing` for a page id.
    */
  final case class Missing(title: String) extends EditError(s"page missing: $title")
  final case class Protected(info: String, cascade: Boolean) extends EditError(s"protected: $info")
  final case class SpamBlacklist(info: String, matches: List[String])
      extends EditError(s"spam blacklist: $info")
  final case class AbuseFilter(code: String, info: String, filter: Option[String])
      extends EditError(s"$code: $info")
  final case class Blocked(info: String) extends EditError(s"blocked: $info")
  final case class RateLimited(attempts: Int)
      extends EditError(s"rate limited after $attempts attempts")
  final case class ReadOnly(attempts: Int) extends EditError(s"read-only after $attempts attempts")
  final case class Other(error: WikiError) extends EditError(error.getMessage):
    initCause(error)

  private val protections = Set(
    "protectedpage",
    "cascadeprotected",
    "protectedtitle",
    "protectednamespace",
    "protectednamespace-interface"
  )

  /** `Edit`'s `mapError`: the typed error for an API failure of `action=edit`; other failures stay
    * as they are. A mapped error keeps the original as its cause. `title` is the edited page's
    * title, `None` for an edit by page id.
    */
  private[mediawiki4s] def from(error: WikiError, title: Option[String]): WikiError =
    BindingSupport.writeError(error)(fromApi(_, title), RateLimited(_), ReadOnly(_))

  private def fromApi(error: ApiError, title: Option[String]): EditError =
    val info = error.info
    error.code match
      case "editconflict" | "pagedeleted" => Conflict(info)
      case "articleexists"                => AlreadyExists(info)
      case "missingtitle"                 => title.fold(Other(error))(Missing(_))
      case code if protections(code)      => Protected(info, cascade = code == "cascadeprotected")
      case "spamblacklist"                =>
        val matches = error.data.objOpt
          .flatMap(_.get("spamblacklist"))
          .flatMap(_.objOpt)
          .flatMap(_.get("matches"))
          .flatMap(_.arrOpt)
          .fold(List.empty[String])(_.toList.flatMap(_.strOpt))
        SpamBlacklist(info, matches)
      case code if code.startsWith("abusefilter-") =>
        val filter = error.data.objOpt
          .flatMap(_.get("abusefilter"))
          .flatMap(_.objOpt)
          .flatMap(_.get("id"))
          .map {
            case ujson.Str(s)              => s
            case ujson.Num(n) if n.isWhole => n.toLong.toString
            case other                     => ujson.write(other)
          }
        AbuseFilter(code, info, filter)
      case "blocked" | "autoblocked" => Blocked(info)
      case _                         => Other(error)
