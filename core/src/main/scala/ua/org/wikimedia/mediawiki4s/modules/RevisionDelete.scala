package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.model.{RevDelItem, RevisionDeleteResult}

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
          val asked = params.get("suppress") match
            case Some(Single("yes")) => Some(true)
            case Some(Single("no"))  => Some(false)
            case _                   => None
          val items = response.body("revisiondelete")("items").arr.toVector
          RevisionDeleteResult.Done(items.map(item(_, asked)))

      override def mapError(error: WikiError): WikiError = RevisionDeleteError.from(error)

  /** The codes of an item's refusals. A `revdelete-only-restricted` warning counts: the wiki
    * skipped the item and counted it as failed.
    */
  private def refusals(item: ujson.Value): Vector[String] =
    def codes(key: String): Vector[String] =
      item.obj
        .get(key)
        .flatMap(_.arrOpt)
        .fold(Vector.empty[String])(_.toVector.flatMap { m =>
          m.objOpt.flatMap(_.get("code")).flatMap(_.strOpt)
        })
    codes("errors") ++ codes("warnings").filter(_ == OnlyRestricted)

  private val OnlyRestricted = "revdelete-only-restricted"

  private def flag(item: ujson.Value, key: String): Boolean =
    item.obj.get(key).exists(_.boolOpt.contains(true))

  private def item(item: ujson.Value, asked: Option[Boolean]): RevDelItem =
    val errors = refusals(item)
    val ok = errors.isEmpty
    RevDelItem(
      item("id").num.toLong,
      ok,
      errors,
      flag(item, "texthidden"),
      flag(item, "commenthidden"),
      flag(item, "userhidden"),
      suppressed =
        item.obj.get("suppressed").flatMap(_.boolOpt).getOrElse(ok && asked.contains(true))
    )

/** What `action=revisiondelete` can fail with as a whole, beyond the errors every request has. */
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

  final case class Other(error: WikiError) extends RevisionDeleteError(error.getMessage):
    initCause(error)

  /** `RevisionDelete`'s `mapError`: the typed error for an API failure; other failures stay as they
    * are. A mapped error keeps the original as its cause.
    */
  private[mediawiki4s] def from(error: WikiError): WikiError =
    error match
      case api: ApiError =>
        val mapped: RevisionDeleteError = api.code match
          case "needtarget" | "revdel-needtarget" => NeedTarget(api.info)
          case "revdelete-only-restricted"        => OnlyRestricted(api.info)
          case code if code == "permissiondenied" || code.startsWith("badaccess-") =>
            NotAllowed(code, api.info)
          case _ => Other(api)
        if mapped.getCause == null then mapped.initCause(api)
        mapped
      case _ => error
