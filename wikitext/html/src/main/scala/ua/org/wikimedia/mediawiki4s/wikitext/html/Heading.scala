package ua.org.wikimedia.mediawiki4s.wikitext.html

/** A heading of a page.
  *
  * @param level
  *   1 to 6, as in `<h2>`
  * @param text
  *   HTML with only the tags that a contents box has
  * @param anchor
  *   the `id` by which an address leads to it
  */
final private[mediawiki4s] case class Heading(level: Int, text: String, anchor: String)
