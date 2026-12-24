package ua.org.wikimedia.mediawiki4s.bots.topics

/** The titles of pages, which the graph keeps with underscores. */
private[topics] object Titles:

  /** `title` as a person writes it, with spaces. */
  def spaced(title: String): String = title.replace('_', ' ')
