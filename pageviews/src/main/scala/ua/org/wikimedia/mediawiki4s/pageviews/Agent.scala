package ua.org.wikimedia.mediawiki4s.pageviews

/** Who made a page view, as the REST API and the dumps name it. */
enum Agent(val wire: String):
  /** People, as far as the detection tells. */
  case User extends Agent("user")

  /** Traffic that looks automated but does not say so. */
  case Automated extends Agent("automated")

  /** Crawlers that name themselves. The dumps leave them out. */
  case Spider extends Agent("spider")

  /** Everything (REST API only). */
  case All extends Agent("all-agents")

object Agent:
  /** The agents that have dump files. */
  val InDumps: Set[Agent] = Set(User, Automated)
