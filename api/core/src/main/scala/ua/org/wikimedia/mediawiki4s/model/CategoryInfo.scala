package ua.org.wikimedia.mediawiki4s.model

import upickle.default.*

/** The member counts of a category: `size` is `pages + files + subcats`. */
final case class CategoryInfo(
    size: Int,
    pages: Int,
    files: Int,
    subcats: Int,
    hidden: Boolean = false
)

object CategoryInfo:
  given Reader[CategoryInfo] = macroR[CategoryInfo]
