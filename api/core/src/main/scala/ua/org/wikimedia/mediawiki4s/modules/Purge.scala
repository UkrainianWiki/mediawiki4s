package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.ApiMessage
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.model.PageKeys.{NsKey, PageIdKey, TitleKey}
import ua.org.wikimedia.mediawiki4s.model.{PageKeys, PurgeResult, PurgedPage}
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, KeyFailure}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

import BindingSupport.{flagOf, objectOf, requiredKey}

/** The parameters of `action=purge`, generated from the snapshot, in the order they were set.
  * https://www.mediawiki.org/wiki/API:Purge
  */
export generated.PurgeParams

/** Response tier: fixed (`model.PurgeResult`).
  *
  * Purges the cache of the pages of a page set (`titles`, `pageids`, `revids` or a generator). A
  * write without a token: paced by `writeInterval`, not sent under `dryRun`, refused without
  * credentials unless `anonymousWrites` is set. Its failures are `ApiError`s; a page the wiki
  * refused to purge is a page with `purged = false` and a warning, not a failure.
  *
  * One answer is read: the `continue` of a generator whose pages do not fit in one request is not
  * followed (send the request again with `wiki.request`, or purge by `titles`).
  * {{{
  * wiki.call(Purge.titles(Seq(PageTitle("Example page"), PageTitle("Another page"))))
  * }}}
  */
object Purge:

  private[mediawiki4s] val RevIdKey: DeclaredKey[RevisionId] = DeclaredKey[RevisionId]("revid")
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = PageKeys.keys

  def apply(params: PurgeParams): ApiCall[PurgeResult] =
    ApiCall(params.toRequest) { response =>
      if response.isDryRun then PurgeResult.DryRun(params.toRequest)
      else
        response.body.objOpt.flatMap(_.value.get("purge")) match
          case Some(ujson.Arr(items)) =>
            PurgeResult.Purged(
              KeyFailure.within("purge")(
                items.iterator.map(i => page(objectOf(i, "purge"))).toVector
              )
            )
          case _ =>
            throw IllegalArgumentException(
              s"the answer has no purge array: ${ApiResponse.shown(response.body)}"
            )
    }

  /** Purges the pages `titles`: `PurgeParams().pages(PageSelection.Titles(titles))`. */
  def titles(titles: Seq[PageTitle]): ApiCall[PurgeResult] =
    apply(PurgeParams().pages(PageSelection.Titles(titles)))

  /** One page as `ApiPurge::execute` reports it: an invalid title with its reason, a special page,
    * a missing id, revision or title, an interwiki title, or an existing page.
    */
  private def page(page: ujson.Obj): PurgedPage =
    def title = TitleKey.required(page)
    def ns = NsKey.required(page)
    if flagOf(page, "invalid") then PurgedPage.Invalid(title, reason(page))
    else if flagOf(page, "special") then PurgedPage.Special(title)
    else if page.value.contains("iw") then
      PurgedPage.Interwiki(title, requiredKey[String](page, "purge", "iw"))
    else if flagOf(page, "missing") then
      if page.value.contains(PageIdKey.key) then PurgedPage.MissingId(PageIdKey.required(page))
      else if page.value.contains(RevIdKey.key) then
        PurgedPage.MissingRevision(RevIdKey.required(page))
      else PurgedPage.Missing(ns, title)
    else PurgedPage.Found(ns, title, flagOf(page, "purged"), flagOf(page, "linkupdate"))

  /** `invalidreason`, a message object under `errorformat=plaintext`; anything else fails naming
    * the key.
    */
  private def reason(page: ujson.Obj): ApiMessage =
    page.value.get("invalidreason") match
      case Some(obj: ujson.Obj) if obj.value.get("code").exists(_.strOpt.isDefined) =>
        Pipeline.message(obj)
      case other =>
        val shown = other.fold("nothing")(ApiResponse.shown)
        throw IllegalArgumentException(s"purge: key invalidreason is not a message: $shown")
