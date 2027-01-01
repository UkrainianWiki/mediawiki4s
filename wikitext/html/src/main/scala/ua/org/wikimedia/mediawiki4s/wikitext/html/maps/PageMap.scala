package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.{Part, Passage}

/** A map of a page or a link to one.
  *
  * @param data
  *   what it shows, the markers counted and the titles still wikitext
  * @param words
  *   what stands below a map or in a link
  * @param titles
  *   the titles of [[data]], read
  * @param alt
  *   the words in place of the picture of a map
  * @param isNowhere
  *   whether a link has neither a place nor words
  * @param colour
  *   the one of a link, `#` and its digits
  */
final private[html] class PageMap(
    val arguments: MapArguments,
    val data: MapData,
    val words: Part,
    val titles: Vector[Passage],
    val alt: String,
    val isNowhere: Boolean,
    val colour: Option[String]
):

  /** Whether it has data that no other map can show by a name. */
  def isPrivate: Boolean = data.items.nonEmpty && arguments.group.isEmpty
