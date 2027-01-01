package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiResponse, ParamValue}
import ua.org.wikimedia.mediawiki4s.model.PageKeys.{NsKey, PageIdKey, TitleKey}
import ua.org.wikimedia.mediawiki4s.model.{PageKeys, PageRevisions}
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, Fields, GeneratorModule, ListModule, RowOf}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

import BindingSupport.*

/** The parameters of `list=allrevisions`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Allrevisions
  *
  * `arvprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for (`BindingSupport.propParameter`).
  */
export generated.AllRevisionsParams

/** Response tier: selected.
  *
  * Every revision of the wiki, or of one user, newest first unless the params say otherwise,
  * grouped by page within an answer ([[model.PageRevisions]]); the rows are those of [[Revisions]]
  * (its `Fields` values are used as they are). Deleted revisions are not listed
  * ([[AllDeletedRevisions]] has them). One value is a `list=allrevisions` call for `wiki.pager` and
  * the page set of `wiki.query.generator` (the pages of the revisions; `generatetitles` gives the
  * pages rather than the revisions); as a generator the selection is not sent.
  *
  * Decided from `ApiQueryAllRevisions::run` on MediaWiki's master branch (commit `86898a0`,
  * 2026-12-15): each page of an answer is sent with `pageid`, `ns`, `title` and `revisions`, the id
  * that of the page the revision belongs to, which exists (the query joins the page table). In
  * miser mode a revision outside the asked namespaces is skipped, so an answer may hold fewer than
  * the limit.
  * {{{
  * wiki.pager(AllRevisions.byUser("ExampleUser", Revisions.ids ++ Revisions.timestamp)).all
  * }}}
  */
object AllRevisions:

  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = PageKeys.keys

  /** Every revision of the wiki, `arvlimit=max`. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V]
  ): ListModule[PageRevisions[RowOf[N, V]]] & GeneratorModule =
    apply(fields, AllRevisionsParams())

  /** The revisions `params` select (`user`, `namespace`, `start`, `end`, `dir`); `arvlimit=max` is
    * sent unless they set a limit, and `arvslots=main` with content unless they name the slots.
    */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: AllRevisionsParams
  ): ListModule[PageRevisions[RowOf[N, V]]] & GeneratorModule =
    val meta = AllRevisionsParams.meta
    def own = sized(meta, params.toParams)
    def listParams = propParameter(meta, fields, own) ++ mainSlot(meta, fields, own)
    val list = ListModule(meta.name, listParams) { item =>
      val page = objectOf(item, meta.name)
      PageRevisions(
        pageId = PageIdKey.required(page),
        ns = NsKey.required(page),
        title = TitleKey.required(page),
        revisions = fields.decodeArray(page, "revisions")
      )
    }
    val generator = propGenerator(meta, own.filterNot((name, _) => name == wireName(meta, "prop")))
    new ListModule[PageRevisions[RowOf[N, V]]] with GeneratorModule:
      def name: String = list.name
      def params: Vector[(String, ParamValue)] = list.params
      def request: ApiRequest = list.request
      def decodeBatch(response: ApiResponse): Vector[PageRevisions[RowOf[N, V]]] =
        list.decodeBatch(response)
      def generatorParams: Vector[(String, ParamValue)] = generator.generatorParams

  /** The revisions of one user, `arvlimit=max`. */
  def byUser[N <: Tuple, V <: Tuple](
      user: UserName | UserTarget.Actor | UserTarget.Id,
      fields: Fields[N, V]
  ): ListModule[PageRevisions[RowOf[N, V]]] & GeneratorModule =
    apply(fields, AllRevisionsParams().users(UserFilter.Only(user)))
