package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.model.DeletedPage
import ua.org.wikimedia.mediawiki4s.query.{Fields, ListModule, RowOf}
import ua.org.wikimedia.mediawiki4s.title.Namespace

import BindingSupport.{mainSlot, objectOf, propParameter, requiredKey, sized}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** The parameters of `list=alldeletedrevisions`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Alldeletedrevisions
  *
  * `adrprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.AllDeletedRevisionsParams

/** Response tier: selected.
  *
  * The deleted revisions of a user or of one page, grouped by page; the rows are those of
  * [[Revisions]] (its `Fields` values are used as they are), so `texthidden`, `suppressed` and the
  * other flags are read the same way. It needs the `deletedhistory` right, and `deletedtext` for
  * content. MediaWiki continues the list with `adrcontinue`; it is not a generator.
  * {{{
  * wiki.pager(AllDeletedRevisions.byUser("ExampleUser", Revisions.ids ++ Revisions.comment)).all
  * }}}
  */
object AllDeletedRevisions:

  /** `adrlimit=max` is sent unless `params` set a limit, and `adrslots=main` with content unless
    * they name the slots; `params` name the user or the page range. A page reads with its
    * revisions, newest first unless the params say otherwise.
    */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: AllDeletedRevisionsParams
  ): ListModule[DeletedPage[RowOf[N, V]]] =
    val meta = AllDeletedRevisionsParams.meta
    val own = sized(meta, params.toParams)
    ListModule(meta.name, propParameter(meta, fields, own) ++ mainSlot(meta, fields, own)) { item =>
      val page = objectOf(item, meta.name)
      DeletedPage(
        pageId =
          page.value.get("pageid").flatMap(_.numOpt).map(_.toLong).filter(_ != 0L).map(PageId(_)),
        ns = requiredKey[Namespace](page, meta.name, "ns"),
        title = requiredKey[String](page, meta.name, "title"),
        revisions = fields.decodeArray(page, "revisions")
      )
    }

  /** The deleted revisions of one user, `adrlimit=max`. */
  def byUser[N <: Tuple, V <: Tuple](
      user: UserName | UserTarget.Actor | UserTarget.Id,
      fields: Fields[N, V]
  ): ListModule[DeletedPage[RowOf[N, V]]] =
    apply(fields, AllDeletedRevisionsParams().user(UserTarget.wire(user)))

  /** The deleted revisions of the page `title` in namespace `ns`: `title` is the prefixed title
    * (`User:ExampleUser`), and the namespace prefix is cut off for `adrfrom` and `adrto`, which the
    * API reads without it. In the main namespace the title is sent as it is.
    */
  def ofPage[N <: Tuple, V <: Tuple](
      ns: Namespace,
      title: String,
      fields: Fields[N, V]
  ): ListModule[DeletedPage[RowOf[N, V]]] =
    val bare = if ns == Namespace.Main then title else title.substring(title.indexOf(':') + 1)
    apply(fields, AllDeletedRevisionsParams().namespace(ns).from(bare).to(bare))
