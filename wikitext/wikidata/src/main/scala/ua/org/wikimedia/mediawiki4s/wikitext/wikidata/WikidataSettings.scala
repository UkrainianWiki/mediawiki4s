package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

/** What a wiki decides about the items of Wikidata.
  *
  * @param site
  *   what Wikidata calls the wiki, `ukwiki`
  * @param entitiesOfPage
  *   how many entities the modules of one page may read whole; asking for a label is not reading
  * @param repository
  *   where the wiki with the items is, `https://www.wikidata.org`
  */
final case class WikidataSettings(site: String, entitiesOfPage: Int, repository: String)

object WikidataSettings:

  /** Those of Wikimedia's wiki `site`. */
  def wikimedia(site: String): WikidataSettings =
    val most = if site == Commons then MostOnCommons else MostOfPage
    WikidataSettings(site, most, "https://www.wikidata.org")

  private val Commons = "commonswiki"
  private val MostOfPage = 500
  private val MostOnCommons = 400
