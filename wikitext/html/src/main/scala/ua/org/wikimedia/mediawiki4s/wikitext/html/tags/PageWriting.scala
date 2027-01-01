package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Titles
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Part
import ua.org.wikimedia.mediawiki4s.wikitext.html.files.Pictures
import ua.org.wikimedia.mediawiki4s.wikitext.html.{LinkHolders, LinkHtml, WebLinks}

/** What an extension may ask of a page while its HTML is written.
  *
  * @param htmlOf
  *   the HTML of what was made before
  * @param unmarked
  *   puts back what stands behind the marks of a text
  */
final private[html] class PageWriting(
    htmlOf: Vector[Part] => String,
    val pictures: Pictures,
    val titles: Titles,
    val links: LinkHtml,
    val holders: LinkHolders,
    val web: WebLinks,
    val unmarked: String => String,
    val whenWhole: WhenWhole
):

  def html(parts: Vector[Part]): String = htmlOf(parts)
