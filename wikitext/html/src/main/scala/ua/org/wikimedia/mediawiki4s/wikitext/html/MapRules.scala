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
  * @param groups
  *   whether maps may name groups, `group=` that of their own data and `show=` those of other maps
  *   to show with it (`$wgKartographerWikivoyageMode`)
  * @param markerColours
  *   whether a link that shows the number of a marker has the marker's colour
  *   (`$wgKartographerUseMarkerStyle`)
  */
final case class MapRules(
    server: String,
    styles: Vector[String],
    domain: String,
    specialPage: String,
    groups: Boolean = false,
    markerColours: Boolean = false
)

object MapRules:

  /** Those of Wikimedia's wiki at `domain`. Wikivoyage and mediawiki.org have groups and colours.
    */
  def ofWikimedia(domain: String, specialPage: String): MapRules =
    val isGuide = WithGroups.exists(domain.endsWith)
    MapRules(
      "https://maps.wikimedia.org",
      Vector("osm-intl", "osm"),
      domain,
      specialPage,
      groups = isGuide,
      markerColours = isGuide
    )

  /** By `wgKartographerWikivoyageMode` and `wgKartographerUseMarkerStyle` of Wikimedia's settings.
    */
  private val WithGroups = Vector(".wikivoyage.org", "www.mediawiki.org")
