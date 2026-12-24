package ua.org.wikimedia.mediawiki4s.wikibase.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** One hit of `action=wbsearchentities`, decided from Wikibase's `SearchEntities` (master,
  * `buildTermSearchMatchPageEntry` and `buildTermSearchMatchDisplayEntry`) and its search
  * controllers:
  *
  * @param id
  *   the entity id (`Q101`)
  * @param title
  *   the entity's page title (`Q101`, `Property:P101`)
  * @param pageId
  *   the entity's page id; `None` for an entity without a local page: the server sends `null`
  *   (`EntityArticleIdLookup::getArticleId` returns `?int`; a federated property has none) or 0
  *   (`Title::getArticleID` of a page that no longer exists, an index entry not yet removed)
  * @param conceptUri
  *   the entity's concept URI; every search controller sets it (`ItemWbSearchEntitiesController`,
  *   `PropertyWbSearchEntitiesController`, and `ConceptUriSearchHelper` for the other types)
  * @param url
  *   the entity page's address, as the wiki writes it (protocol-relative on many wikis); sent for
  *   `props=url`, which the binding always leaves at its default
  * @param label
  *   the label shown for the hit, in the asked language or a fallback; `None` for an entity without
  *   a label there (the server sets the key only for a display label)
  * @param description
  *   the description shown, as `label`
  * @param matchType
  *   which term matched: `label`, `alias`, `description` or `entityId` (the search text was the id)
  * @param matchLanguage
  *   the matched term's language; `None` for an `entityId` match, which has none
  * @param matchText
  *   the matched term's text (the id for an `entityId` match)
  */
final case class WbSearchHit(
    id: String,
    title: PageTitle,
    pageId: Option[PageId],
    conceptUri: String,
    url: String,
    label: Option[String],
    description: Option[String],
    matchType: String,
    matchLanguage: Option[String],
    matchText: String
)

/** One page of `action=wbsearchentities`.
  *
  * @param hits
  *   the hits of the page, in the wiki's order
  * @param next
  *   `search-continue`: the value for the next page's `continue` parameter (this page's `continue`
  *   plus its limit); `None` on the last page and when that value would pass 50, the server's limit
  *   for continuation (`CONTINUE_SOFT_LIMIT`)
  */
final case class WbSearchPage(hits: Vector[WbSearchHit], next: Option[Long])
