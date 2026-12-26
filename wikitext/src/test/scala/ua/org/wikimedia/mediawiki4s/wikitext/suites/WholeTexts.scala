package ua.org.wikimedia.mediawiki4s.wikitext.suites

import ua.org.wikimedia.mediawiki4s.wikitext.*

/** Whether a parsed text loses nothing. */
trait WholeTexts:

  /** The nodes cover `text` from its start to its end, and a page without edits is `text`. */
  protected def isWhole(text: String, syntax: WikiSyntax): Boolean =
    val page = Wikitext.parse(text, syntax)
    Spans.areWhole(Span(0, text.length), page.nodes) && page.edited(Nil) == text
