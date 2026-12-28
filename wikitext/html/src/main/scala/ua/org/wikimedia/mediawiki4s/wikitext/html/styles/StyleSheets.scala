package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import java.util.LinkedHashMap

import ua.org.wikimedia.mediawiki4s.wikitext.html.StyleRules

/** The style sheets of a wiki as they were let through, the `most` that were used last. Several
  * threads may ask at once.
  */
final private[html] class StyleSheets(rules: StyleRules, most: Int):

  private val filter = StyleSheetFilter(rules)
  private val kept = LinkedHashMap[String, FilteredStyle]()

  /** `text` as the selector of an element that a style is only for, `None` when it is none. */
  def wrapper(text: String): Option[StyleWrapper] = filter.wrapper(text)

  /** What is let through of `css`; `key` names that text and that wrapper. */
  def filtered(key: String, css: String, wrapper: Option[StyleWrapper]): FilteredStyle =
    kept
      .synchronized(Option(kept.remove(key)).map(put(key, _)))
      .getOrElse:
        val made = filter.filtered(css, wrapper)
        kept.synchronized(put(key, made))

  /** Puts `style` last and forgets the first when there are too many. */
  private def put(key: String, style: FilteredStyle): FilteredStyle =
    kept.put(key, style): Unit
    if kept.size > most then kept.pollFirstEntry(): Unit
    style

private[html] object StyleSheets:

  /** How many MediaWiki keeps in one request, and a renderer for all pages of a wiki. */
  val Most: Int = 1000
