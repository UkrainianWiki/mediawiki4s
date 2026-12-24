package ua.org.wikimedia.mediawiki4s.bots.popular.cards

/** A wiki's site id as Wikidata's sitelinks name it: `uk.wikipedia` is `ukwiki`. */
object SiteId:
  private val Wikipedia = "wikipedia"
  private val WikipediaSuffix = "wiki"

  /** The wikis whose id does not follow from their address: an older name kept as the database's
    * (`be-tarask`, once `be-x-old`), and the wikis of no language, whose project is `wiki`.
    */
  private val Exceptions = Map(
    "be-tarask.wikipedia" -> "be_x_oldwiki",
    "commons.wikimedia" -> "commonswiki",
    "meta.wikimedia" -> "metawiki",
    "species.wikimedia" -> "specieswiki",
    "www.wikidata" -> "wikidatawiki"
  )

  def apply(wiki: String): String = Exceptions.getOrElse(wiki, derived(wiki))

  private def derived(wiki: String): String =
    val language = wiki.takeWhile(_ != '.')
    val project = wiki.drop(language.length + 1)
    language.replace('-', '_') + (if project == Wikipedia then WikipediaSuffix else project)
