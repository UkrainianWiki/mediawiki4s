package ua.org.wikimedia.mediawiki4s.wikitext

import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** A link that puts the page in the category `name`: `[[Category:Example files|key]]`. The
  * `sortKey` is the text after the first `|` as it is written, blanks and calls included and
  * comments left out, `None` for a link without one; it is never empty, since MediaWiki makes no
  * link of `[[Category:Example files|]]`.
  */
final case class CategoryLink(name: CategoryName, sortKey: Option[String], node: Node.Link)
