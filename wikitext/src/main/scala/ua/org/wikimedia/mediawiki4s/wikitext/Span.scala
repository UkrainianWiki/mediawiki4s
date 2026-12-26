package ua.org.wikimedia.mediawiki4s.wikitext

/** A piece of a page's source, from `start` until `end`, as `String.substring` counts. Every node
  * is one, so the source is never lost.
  */
final case class Span(start: Int, end: Int):

  /** This piece of `source`, the text the span was read from. */
  def in(source: String): String = source.substring(start, end)
