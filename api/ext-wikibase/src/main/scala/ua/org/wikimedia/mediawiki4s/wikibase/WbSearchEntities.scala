package ua.org.wikimedia.mediawiki4s.wikibase

import ua.org.wikimedia.mediawiki4s.WikiError
import ua.org.wikimedia.mediawiki4s.api.{ApiCall, ApiRequest, ApiResponse}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.modules.{BindingSupport, ModuleUnavailable}
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, KeyFailure}
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikibase.model.{WbSearchHit, WbSearchPage}

import BindingSupport.{objectOf, optionalKey, requiredKey, sized, wireName}

/** The parameters of `action=wbsearchentities` (Wikibase), generated from the Wikibase snapshot.
  * https://www.wikidata.org/wiki/Special:ApiHelp/wbsearchentities
  *
  * A `props` set here is not sent: the server's default, `url`, gives every hit the `url` the row
  * reads.
  */
export generated.WbSearchEntitiesParams

/** Response tier: fixed.
  *
  * One page of entities whose terms match a search text in a language: [[WbSearchPage]], its hits
  * and the value for the next page's `continue`. Wikibase continues with its own key
  * (`search-continue`), so this is an `ApiCall` of one page, not a `PagedCall`: ask for the next
  * page with `params.continue(page.next.get)`. Every form sends `limit=max` unless the params set a
  * limit. On a wiki without Wikibase the call fails with `ModuleUnavailable("wbsearchentities")`.
  *
  * The row is decided from Wikibase's `SearchEntities` and its search controllers on its master
  * branch (commit `6dd7491`, 2026-12-12); see [[WbSearchHit]]. The `display` terms, the `aliases`
  * of a hit matched by an alias, the `repository` and a property's `datatype` are not read: the raw
  * tier has them.
  * {{{
  * wiki.call(WbSearchEntities("Example item", "en")).hits.map(_.id)
  * }}}
  */
object WbSearchEntities:

  private[mediawiki4s] val PageIdKey: DeclaredKey[PageId] = DeclaredKey[PageId]("search[].pageid")
  private[mediawiki4s] val TitleKey: DeclaredKey[PageTitle] =
    DeclaredKey[PageTitle]("search[].title")

  private val meta = WbSearchEntitiesParams.meta

  /** The first page of hits for `search` in `language`. */
  def apply(search: String, language: String): ApiCall[WbSearchPage] =
    apply(WbSearchEntitiesParams(search, language))

  /** The page of hits `params` describe. */
  def apply(params: WbSearchEntitiesParams): ApiCall[WbSearchPage] =
    new ApiCall[WbSearchPage]:
      def request: ApiRequest =
        val props = wireName(meta, "props")
        meta.request(sized(meta, params.toParams.filterNot((name, _) => name == props)))
      def decode(response: ApiResponse): WbSearchPage = WbSearchEntities.decode(response)
      override def mapError(error: WikiError): WikiError = ModuleUnavailable.fromError(meta)(error)

  private def decode(response: ApiResponse): WbSearchPage =
    val body = objectOf(response.body, meta.name)
    val hits = body.value.get("search") match
      case Some(ujson.Arr(items)) => KeyFailure.within(meta.name)(items.iterator.map(hit).toVector)
      case Some(other)            =>
        throw IllegalArgumentException(s"search is not an array: ${ApiResponse.shown(other)}")
      case None =>
        throw IllegalArgumentException(
          s"the answer has no search: ${ApiResponse.shown(response.body)}"
        )
    WbSearchPage(hits, optionalKey[Long](body, meta.name, "search-continue"))

  private def hit(value: ujson.Value): WbSearchHit =
    val hit = objectOf(value, "search")
    val matched = objectOf(requiredKey[ujson.Value](hit, "search", "match"), "search match")
    WbSearchHit(
      id = requiredKey[String](hit, "search", "id"),
      title = TitleKey.required(hit),
      pageId = PageIdKey.optionalId(hit),
      conceptUri = requiredKey[String](hit, "search", "concepturi"),
      url = requiredKey[String](hit, "search", "url"),
      label = optionalKey[String](hit, "search", "label"),
      description = optionalKey[String](hit, "search", "description"),
      matchType = requiredKey[String](matched, "search match", "type"),
      matchLanguage = optionalKey[String](matched, "search match", "language"),
      matchText = requiredKey[String](matched, "search match", "text")
    )
