package ua.org.wikimedia.mediawiki4s.bots.popular.cards

/** A wiki's site id as Wikidata's sitelinks name it: `uk.wikipedia` is `ukwiki`. */
object SiteId:
  private val Wikipedia = "wikipedia"
  private val WikipediaSuffix = "wiki"

  def apply(wiki: String): String =
    val language = wiki.takeWhile(_ != '.')
    val project = wiki.drop(language.length + 1)
    language.replace('-', '_') + (if project == Wikipedia then WikipediaSuffix else project)
