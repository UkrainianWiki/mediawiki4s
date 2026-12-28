package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.wikitext.Blanks

/** What PHP does with a text. */
private[wikitext] object Php:

  /** `trim`. */
  def trimmed(text: String): String = Blanks.trimmed(text)
