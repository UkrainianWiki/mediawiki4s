package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.PagedCall
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.model.SearchAnswer
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Fields.flag
import ua.org.wikimedia.mediawiki4s.query.Fields.optional
import ua.org.wikimedia.mediawiki4s.query.Fields.required
import ua.org.wikimedia.mediawiki4s.query.Gate
import ua.org.wikimedia.mediawiki4s.query.GeneratorModule
import ua.org.wikimedia.mediawiki4s.query.ListModule
import ua.org.wikimedia.mediawiki4s.query.RowOf

import BindingSupport.objectOf
import BindingSupport.optionalText
import BindingSupport.propGenerator
import BindingSupport.propParameter
import BindingSupport.sized
import BindingSupport.wireName

/** The parameters of `list=search`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Search
  *
  * `srprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`). CirrusSearch's sort orders go to `sort` as strings, its
  * profiles (`srqiprofile`, `srqdprofile`) through `param`.
  */
export generated.SearchParams

/** Response tier: selected.
  *
  * The pages that match a search, best first; a row is a named tuple of the selected fields. The
  * snippets are HTML with the matches marked. A selection of only [[page]] sends `srprop` empty, so
  * the server adds none of its default props (it would send the snippets, the text around each
  * match). [[answers]] gives each answer with the total the engine counted (`searchinfo`); the
  * suggestion and the interwiki results are not read here: use `wiki.request` for them. A search
  * text that must stay out of URLs goes with `PagedCall.posted`.
  *
  * `size` is labelled `bytes` (`size` is a member of every named tuple). One value is a
  * `list=search` call for `wiki.pager` and the page set of `wiki.query.generator`; as a generator
  * the selection is not sent (it yields pages).
  * {{{
  * wiki.pager(Search("example", Search.page ++ Search.snippet)).take(10)
  * }}}
  */
object Search:

  /** Always sent: the page's namespace, prefixed title and id (a hit without a page is skipped by
    * the server).
    */
  val page: Fields["ns" *: "title" *: "pageid" *: EmptyTuple, Int *: String *: Long *: EmptyTuple] =
    required[Int]("ns", Gate.Always) ++ required[String]("title", Gate.Always) ++
      required[Long]("pageid", Gate.Always)

  /** `srprop=size`, labelled `bytes`: the page's length in bytes. */
  val size: Fields["bytes" *: EmptyTuple, Long *: EmptyTuple] =
    required[Long]("bytes", Gate.anyOf("size"), "size")

  /** `srprop=wordcount`: the number of words of the page. */
  val wordcount: Fields["wordcount" *: EmptyTuple, Long *: EmptyTuple] =
    required[Long]("wordcount", Gate.anyOf("wordcount"))

  /** `srprop=timestamp`: when the page was last edited. */
  val timestamp: Fields["timestamp" *: EmptyTuple, Instant *: EmptyTuple] =
    required[Instant]("timestamp", Gate.anyOf("timestamp"))

  /** `srprop=snippet`: the matching text, `None` when the engine has none (it sends `""`). */
  val snippet: Fields["snippet" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optionalText("snippet", Gate.anyOf("snippet"), "snippet")

  /** `srprop=titlesnippet`: the title with the matches marked, `None` when the title did not match
    * or the engine does not mark it (it sends `""`).
    */
  val titlesnippet: Fields["titlesnippet" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optionalText("titlesnippet", Gate.anyOf("titlesnippet"), "titlesnippet")

  /** `srprop=categorysnippet`: the matching category, `None` when none matched (`""`). */
  val categorysnippet: Fields["categorysnippet" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optionalText("categorysnippet", Gate.anyOf("categorysnippet"), "categorysnippet")

  /** `srprop=redirecttitle`: the redirect through which the page matched, `None` for a page that
    * matched itself (the server sends it only for a match through a redirect).
    */
  val redirecttitle: Fields["redirecttitle" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("redirecttitle", Gate.anyOf("redirecttitle"))

  /** `srprop=redirectsnippet`: that redirect's title with the matches marked, `None` for a page
    * that matched itself and when the engine does not mark it (`""`).
    */
  val redirectsnippet: Fields["redirectsnippet" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optionalText("redirectsnippet", Gate.anyOf("redirectsnippet"), "redirectsnippet")

  /** `srprop=sectiontitle`: the section that matched, `None` when no section did (the server sends
    * it only then).
    */
  val sectiontitle: Fields["sectiontitle" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("sectiontitle", Gate.anyOf("sectiontitle"))

  /** `srprop=sectionsnippet`: that section's title with the matches marked, `None` when no section
    * matched and when the engine does not mark it (`""`).
    */
  val sectionsnippet: Fields["sectionsnippet" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optionalText("sectionsnippet", Gate.anyOf("sectionsnippet"), "sectionsnippet")

  /** `srprop=isfilematch`: the match is in the content of a file, not of the page. */
  val isfilematch: Fields["isfilematch" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("isfilematch", Gate.anyOf("isfilematch"))

  /** `srprop=extensiondata`: what the search engine's extensions add, by extension; `None` when
    * they add nothing (the server sends it only then). A stock wiki adds nothing.
    */
  val extensiondata: Fields["extensiondata" *: EmptyTuple, Option[ujson.Obj] *: EmptyTuple] =
    optional[ujson.Obj]("extensiondata", Gate.anyOf("extensiondata"))

  /** What MediaWiki sends without `srprop` (`size`, `wordcount`, `timestamp`, `snippet`). */
  val default: Fields[
    ("ns", "title", "pageid", "bytes", "wordcount", "timestamp", "snippet"),
    (Int, String, Long, Long, Long, Instant, Option[String])
  ] = page ++ size ++ wordcount ++ timestamp ++ snippet

  /** The pages that match `query`, the [[default]] selection, `srlimit=max`. */
  def apply(query: String): ListModule[default.Row] & GeneratorModule = apply(query, default)

  /** The pages that match `query`, `srlimit=max`. */
  def apply[N <: Tuple, V <: Tuple](
      query: String,
      fields: Fields[N, V]
  ): ListModule[RowOf[N, V]] & GeneratorModule =
    apply(fields, SearchParams(query))

  /** `srlimit=max` is sent unless `params` set a limit. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: SearchParams
  ): ListModule[RowOf[N, V]] & GeneratorModule =
    val meta = SearchParams.meta
    val list = ListModule(meta.name, listParams(fields, params))(item =>
      fields.decode(objectOf(item, meta.name))
    )
    val generator =
      propGenerator(meta, sized(meta, params.toParams).filterNot((name, _) => isProp(name)))
    new ListModule[RowOf[N, V]] with GeneratorModule:
      def name: String = list.name
      def params: Vector[(String, ParamValue)] = list.params
      def request: ApiRequest = list.request
      def decodeBatch(response: ApiResponse): Vector[RowOf[N, V]] = list.decodeBatch(response)
      def generatorParams: Vector[(String, ParamValue)] = generator.generatorParams

  /** The answers of a search for `query`, `srlimit=max`, each with the engine's count. */
  def answers[N <: Tuple, V <: Tuple](
      query: String,
      fields: Fields[N, V]
  ): PagedCall[SearchAnswer[RowOf[N, V]]] =
    answers(fields, SearchParams(query))

  /** The answers of the search `params` describe, each with the engine's count: `totalhits` is
    * among the server's default `srinfo`, and params that set `info` without it fail with
    * `IllegalArgumentException` when the request is built.
    */
  def answers[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: SearchParams
  ): PagedCall[SearchAnswer[RowOf[N, V]]] =
    val meta = SearchParams.meta
    val rows = apply(fields, params)
    new PagedCall[SearchAnswer[RowOf[N, V]]]:
      def request: ApiRequest =
        val info = wireName(meta, "info")
        params.get(info).foreach { value =>
          if !BindingSupport.valuesOf(value).contains(TotalHits) then
            throw IllegalArgumentException(s"$info must name $TotalHits for Search.answers")
        }
        rows.request
      def decodeBatch(response: ApiResponse): Vector[SearchAnswer[RowOf[N, V]]] =
        val info = response.body.objOpt
          .flatMap(_.get("query"))
          .flatMap(_.objOpt)
          .flatMap(_.get("searchinfo"))
          .flatMap(_.objOpt)
        Vector(
          SearchAnswer(
            hits = rows.decodeBatch(response),
            totalHits = info.flatMap(_.get(TotalHits)).flatMap(_.numOpt).map(_.toLong),
            approximate = info.flatMap(_.get("approximate_totalhits")).contains(ujson.True),
            truncated = response.warnings.exists(_.code == Truncated)
          )
        )

  /** The `srinfo` value of the count, and the warning of an answer cut at the size limit. */
  private val TotalHits = "totalhits"
  private val Truncated = "truncatedresult"

  private def isProp(name: String): Boolean = name == wireName(SearchParams.meta, "prop")

  /** The selection's `srprop`, empty when it needs no value, then `params` without their prop. */
  private def listParams(fields: Fields[?, ?], params: SearchParams): Vector[(String, ParamValue)] =
    val meta = SearchParams.meta
    val sent = propParameter(meta, fields, sized(meta, params.toParams))
    if sent.exists((name, _) => isProp(name)) then sent
    else (wireName(meta, "prop") -> Single("")) +: sent
