package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Part

/** What an extension may ask of a page while its HTML is written.
  *
  * @param htmlOf
  *   the HTML of what was made before
  */
final private[html] class PageWriting(htmlOf: Vector[Part] => String):

  def html(parts: Vector[Part]): String = htmlOf(parts)
