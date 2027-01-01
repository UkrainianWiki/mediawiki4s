package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.net.URI
import java.util.Locale

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.title.{Namespace, SpecialPages, TitleCodec}
import ua.org.wikimedia.mediawiki4s.wikitext.html.MapRules

/** How the wikis of Wikimedia show maps, which no wiki tells of itself. */
private[api] object MapsOfWikis:

  /** Those of the wiki at `server`, which calls its special pages as `special` tells and whose
    * extensions have `tags`; `None` for one without maps, or with a server of maps of its own.
    */
  def of(
      server: String,
      titles: TitleCodec,
      special: SpecialPages,
      tags: Set[String]
  ): Option[MapRules] =
    for
      host <- Try(URI(server).getHost).toOption.flatMap(Option(_)).map(_.toLowerCase(Locale.ROOT))
      if tags(Tag) && WikiConfig.isWikimediaHost(host)
      page <- titles.title(Namespace.Special, special.local("Map"))
    yield MapRules.ofWikimedia(host, page.value)

  private val Tag = "mapframe"
