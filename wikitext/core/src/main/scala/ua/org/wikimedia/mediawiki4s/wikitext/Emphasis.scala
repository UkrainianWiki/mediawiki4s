package ua.org.wikimedia.mediawiki4s.wikitext

/** A text that the marks `''`, `'''` and `'''''` make italic, bold or both. [[Document.emphasis]]
  * gives them.
  *
  * `span` has the marks and `content` what stands between them. One without an end goes to the end
  * of its line, and has none there. Two may stand in one another or cross, `'''a ''b''' c''`, and
  * share the five apostrophes at which both begin or end: in `'''''a'' b'''` the bold one begins at
  * the first and the italic one at the fourth. Each tells only what its own marks say, so the
  * italic one in a bold one is not `isBold`.
  */
final class Emphasis private[wikitext] (
    val span: Span,
    val content: Span,
    val isBold: Boolean,
    val isItalic: Boolean
)
