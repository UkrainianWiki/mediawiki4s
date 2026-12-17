package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.model.PageRevisions
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.GeneratorModule
import ua.org.wikimedia.mediawiki4s.query.ListModule
import ua.org.wikimedia.mediawiki4s.query.RowOf

import BindingSupport.objectOf
import BindingSupport.propGenerator
import BindingSupport.propParameter
import BindingSupport.sized
import BindingSupport.wireName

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
    val slots = wireName(meta, "slots")
    def own = sized(meta, params.toParams)
    def listParams =
      val content = Option.when(fields.values(Content) && !params.contains(slots))(
        slots -> Multi(Seq(MainSlot))
      )
      propParameter(meta, fields, own) ++ content
    val list = ListModule(meta.name, listParams) { item =>
      val page = objectOf(item, meta.name)
      PageRevisions(
        pageId = page("pageid").num.toLong,
        ns = page("ns").num.toInt,
        title = page("title").str,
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
      user: String,
      fields: Fields[N, V]
  ): ListModule[PageRevisions[RowOf[N, V]]] & GeneratorModule =
    apply(fields, AllRevisionsParams().user(user))

  /** The prop value that brings a revision's content, and the slot it is read from. */
  private val Content = "content"
  private val MainSlot = "main"
