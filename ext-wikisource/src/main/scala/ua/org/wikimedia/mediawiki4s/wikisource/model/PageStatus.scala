package ua.org.wikimedia.mediawiki4s.wikisource.model

import ua.org.wikimedia.mediawiki4s.title.CategoryName
import ua.org.wikimedia.mediawiki4s.wikisource.PageLevel

/** The level of a scanned page now, and the category in which the wiki keeps the pages of it. */
final case class PageStatus(level: PageLevel, category: CategoryName)
