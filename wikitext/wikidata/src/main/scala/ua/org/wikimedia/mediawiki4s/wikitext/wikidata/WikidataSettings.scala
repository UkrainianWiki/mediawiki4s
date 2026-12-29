package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

/** What a wiki decides about the items of Wikidata.
  *
  * @param site
  *   what Wikidata calls the wiki, `ukwiki`
  * @param entitiesOfPage
  *   how many entities one page may read whole, by its modules and `{{#property:}}`; asking for a
  *   label is not reading
  * @param repository
  *   where the wiki with the items is, `https://www.wikidata.org`
  * @param repositoryName
  *   what it is called, for `{{WBREPONAME}}`, where the wiki has no message `wikibase-repo-name`
  */
final case class WikidataSettings(
    site: String,
    entitiesOfPage: Int,
    repository: String,
    repositoryName: String
)

object WikidataSettings:

  /** Those of Wikimedia's wiki `site`. */
  def wikimedia(site: String): WikidataSettings =
    val most = if site == Commons then MostOnCommons else MostOfPage
    WikidataSettings(site, most, "https://www.wikidata.org", "Wikidata")

  private val Commons = "commonswiki"
  private val MostOfPage = 500
  private val MostOnCommons = 400
