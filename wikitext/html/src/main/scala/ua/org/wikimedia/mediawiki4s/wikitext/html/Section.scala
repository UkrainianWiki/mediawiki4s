package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A section of a page as `action=parse` tells it: one for each heading.
  *
  * @param tocLevel
  *   how deep it is in the contents box, from 1
  * @param level
  *   that of its heading, 1 to 6 as in `<h2>`
  * @param line
  *   the text of its heading, HTML with only the tags that a contents box has
  * @param number
  *   its number in the contents box, `2.1`
  * @param index
  *   what `action=edit&section=…` names it by: `3`, or `T-1` for one of a template; empty for a
  *   heading that is written as HTML or in a call
  * @param fromTitle
  *   the page that its heading is written in, the template's for `T-1`
  * @param offset
  *   where it begins in the text of the page, in characters (code points); MediaWiki calls it
  *   `byteoffset`
  * @param anchor
  *   the `id` by which an address leads to it
  * @param linkAnchor
  *   the same as it stands in an address
  */
final case class Section(
    tocLevel: Int,
    level: Int,
    line: String,
    number: String,
    index: String,
    fromTitle: Option[PageTitle],
    offset: Option[Int],
    anchor: String,
    linkAnchor: String
)
