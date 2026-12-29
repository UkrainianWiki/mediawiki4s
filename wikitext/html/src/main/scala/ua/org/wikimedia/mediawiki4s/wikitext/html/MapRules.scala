package ua.org.wikimedia.mediawiki4s.wikitext.html

/** How a wiki shows maps, the settings of its extension Kartographer. A page asks `server` for
  * their pictures, which the pages made here therefore lead a reader's browser to.
  *
  * @param server
  *   the address of the server of maps (`$wgKartographerMapServer`), without a `/` at its end
  * @param styles
  *   the styles that a map may have, the usual one first (`$wgKartographerStyles`)
  * @param domain
  *   the wiki as that server knows it, `uk.wikipedia.org`
  * @param specialPage
  *   the page `Special:Map` as the wiki calls it, to which a map with a place leads
  */
final case class MapRules(
    server: String,
    styles: Vector[String],
    domain: String,
    specialPage: String
)

object MapRules:

  /** Those of Wikimedia's wiki at `domain`. */
  def ofWikimedia(domain: String, specialPage: String): MapRules =
    MapRules("https://maps.wikimedia.org", Vector("osm-intl", "osm"), domain, specialPage)
