package ua.org.wikimedia.mediawiki4s.wikisource

import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiResponse, ParamValue}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.modules.{BindingSupport, ModuleUnavailable}
import ua.org.wikimedia.mediawiki4s.query.Fields.{optionalId, required}
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, GeneratorModule, ListModule, RowOf}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

import BindingSupport.{selectedList, wireName}

/** The parameters of `list=proofreadpagesinindex` (ProofreadPage), generated from the Wikisource
  * snapshot. https://www.mediawiki.org/wiki/Extension:ProofreadPage/Index_pagination_API
  *
  * `prppiiprop` comes from the selected fields; a `prop` set here is not sent and does not change
  * what the selection asks for (`BindingSupport.propParameter`).
  */
export generated.ProofreadPagesInIndexParams

/** Response tier: selected.
  *
  * The scanned pages of one work, in the work's order, those not begun included, one row per page
  * with the selected fields. The work is its page in the namespace of works, by its title or
  * `ProofreadPagesInIndexParams.pageid`; a page of another namespace is refused by the wiki, but a
  * missing one gives no pages (`DatabaseIndexContentLookup`), and so, by the source, does a
  * redirect: an empty list may be a mistyped or moved work. On a wiki without ProofreadPage the
  * list fails with `ModuleUnavailable("query+proofreadpagesinindex")`.
  *
  * The module takes no limit and gives the whole work in one answer. By its source
  * (`ApiQueryPagesInIndex::run`, master) a work too long for one answer is cut, and the wiki names
  * a place to go on from that the module then does not read: asked to go on, it would give the same
  * pages. The pager refuses that second answer (`DecodeError`), so a read to the end never takes a
  * cut list for a whole one.
  *
  * One value is a list call for `wiki.pager` and the page set of `wiki.query.generator`. As a
  * generator the selection is not sent, a page not begun is a missing page, and the pages come in
  * the server's order, which is not the work's: read the list too for that, and join by title.
  * {{{
  * wiki.pager(ProofreadPagesInIndex(PageTitle("Index:Example.djvu"))).all
  * }}}
  */
object ProofreadPagesInIndex:

  /** Always sent: the page's place in the work, from 1 on. */
  val offset: Fields["pageoffset" *: EmptyTuple, Int *: EmptyTuple] =
    required[Int]("pageoffset", Gate.Always)

  /** `prppiiprop=ids`: the page's id; `None` for a page not begun, for which the server sends 0
    * (`Title::getId`).
    */
  val ids: Fields["pageid" *: EmptyTuple, Option[PageId] *: EmptyTuple] =
    optionalId[PageId]("pageid", Gate.anyOf("ids"))

  /** `prppiiprop=title`: the page's prefixed title, also of a page not begun. */
  val title: Fields["title" *: EmptyTuple, PageTitle *: EmptyTuple] =
    required[PageTitle]("title", Gate.anyOf("title"))

  /** `prppiiprop=formattedpagenumber`: the page's number as the work's list of pages shows it, a
    * piece of HTML in the language of the request: a number in that language's digits, a roman
    * number, a word (`Cover`) or a folio (`12<sup>r</sup>`, `PageNumber::getFormattedPageNumber`).
    */
  val pageNumber: Fields["formattedPageNumber" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("formattedPageNumber", Gate.anyOf("formattedpagenumber"))

  /** What the server sends without `prppiiprop`; sent explicitly. */
  val default: Fields[
    "pageoffset" *: "pageid" *: "title" *: EmptyTuple,
    Int *: Option[PageId] *: PageTitle *: EmptyTuple
  ] = offset ++ ids ++ title

  /** The pages of `work`, a page of the namespace of works, with the [[default]] selection. */
  def apply(work: PageTitle): ListModule[default.Row] & GeneratorModule = apply(work, default)

  def apply[N <: Tuple, V <: Tuple](
      work: PageTitle,
      fields: Fields[N, V]
  ): ListModule[RowOf[N, V]] & GeneratorModule =
    apply(fields, ProofreadPagesInIndexParams().title(work))

  /** The pages of the work that `params` name. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: ProofreadPagesInIndexParams
  ): ListModule[RowOf[N, V]] & GeneratorModule = Pages(fields, params)

  private final class Pages[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      options: ProofreadPagesInIndexParams
  ) extends ListModule[RowOf[N, V]]
      with GeneratorModule:

    private val meta = ProofreadPagesInIndexParams.meta
    private val list = selectedList(meta, fields, options.toParams)

    def name: String = list.name
    def params: Vector[(String, ParamValue)] = list.params
    def request: ApiRequest = list.request

    def decodeBatch(response: ApiResponse): Vector[RowOf[N, V]] =
      ModuleUnavailable.check(meta, response)
      list.decodeBatch(response)

    /** Without the selection's prop, and without a limit, which the module does not have. */
    def generatorParams: Vector[(String, ParamValue)] =
      val prop = s"g${wireName(meta, "prop")}"
      options.toGeneratorParams.filterNot((name, _) => name == prop)
