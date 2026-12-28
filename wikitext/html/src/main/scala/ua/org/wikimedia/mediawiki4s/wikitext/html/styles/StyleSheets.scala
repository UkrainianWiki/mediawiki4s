package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import java.util.LinkedHashMap

import ua.org.wikimedia.mediawiki4s.wikitext.html.StyleRules

/** The style sheets of a wiki as they were let through, the `most` that were used last, or fewer
  * when they are long. Several threads may ask at once.
  */
final private[html] class StyleSheets(rules: StyleRules, most: Int):

  import StyleSheets.MostLength

  private val filter = StyleSheetFilter(rules)
  private val kept = LinkedHashMap[String, FilteredStyle]()

  /** How long those that are kept are together. */
  private var length = 0L // scalafix:ok DisableSyntax.var

  /** `text` as the selector of an element that a style is only for, `None` when it is none. */
  def wrapper(text: String): Option[StyleWrapper] = filter.wrapper(text)

  /** What is let through of `css`; `key` names that text and that wrapper. */
  def filtered(key: String, css: String, wrapper: Option[StyleWrapper]): FilteredStyle =
    kept
      .synchronized(taken(key).map(put(key, _)))
      .getOrElse:
        val made = filter.filtered(css, wrapper)
        kept.synchronized(put(key, made))

  private def taken(key: String): Option[FilteredStyle] =
    val found = Option(kept.remove(key))
    found.foreach(style => length -= lengthOf(key, style))
    found

  /** Puts `style` last and forgets the first ones when there are too many or too long ones. */
  private def put(key: String, style: FilteredStyle): FilteredStyle =
    taken(key): Unit
    kept.put(key, style): Unit
    length += lengthOf(key, style)
    while kept.size > most || length > MostLength do taken(kept.firstEntry.getKey): Unit
    style

  private def lengthOf(key: String, style: FilteredStyle): Long = key.length + style.length

private[html] object StyleSheets:

  /** How many MediaWiki keeps in one request, and a renderer for all pages of a wiki. */
  val Most: Int = 1000

  /** How many characters those that are kept may have together. */
  private val MostLength = 20_000_000L
