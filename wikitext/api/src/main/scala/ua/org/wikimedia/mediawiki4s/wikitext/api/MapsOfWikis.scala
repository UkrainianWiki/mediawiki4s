package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.net.URI
import java.util.Locale

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.title.{Namespace, TitleCodec, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.html.MapRules

/** How the wikis of Wikimedia show maps, which no wiki tells of itself. */
private[api] object MapsOfWikis:

  /** Those of the wiki at `server` in the language `lang`, whose extensions have `tags`; `None` for
    * one without maps, with a server of maps of its own, or whose maps have what is not shown here.
    */
  def of(server: String, lang: String, titles: TitleCodec, tags: Set[String]): Option[MapRules] =
    for
      host <- Try(URI(server).getHost).toOption.flatMap(Option(_)).map(_.toLowerCase(Locale.ROOT))
      if tags(Tag) && WikiConfig.isWikimediaHost(host) && !WithGroups.exists(host.endsWith)
      page <- titles.title(Namespace.Special, TitleText(Names.getOrElse(lang, "Map")))
    yield MapRules.ofWikimedia(host, page.value)

  private val Tag = "mapframe"

  /** Where a map may be of a group with others and its number has a colour, by
    * `wgKartographerWikivoyageMode` and `wgKartographerUseMarkerStyle` of Wikimedia's settings.
    */
  private val WithGroups = Vector("wikivoyage.org", "mediawiki.org")

  /** What `Special:Map` is called by `Kartographer.alias.php`, in the languages of wikis that have
    * a name of their own or that of the language that MediaWiki takes in its place.
    */
  private val Names = Map(
    "az" -> "Xəritə",
    "rsk" -> "Мапа",
    "sh" -> "Mapa",
    "sr" -> "Мапа",
    "ur" -> "نقشہ"
  )
