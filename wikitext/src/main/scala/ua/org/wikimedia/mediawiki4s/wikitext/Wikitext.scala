package ua.org.wikimedia.mediawiki4s.wikitext

/** Reads wikitext. */
object Wikitext:

  /** The page whose wikitext is `source`, read by `syntax`, that of its wiki. Every text can be
    * read: what MediaWiki would show as text is text here.
    */
  def parse(source: String, syntax: WikiSyntax): Document =
    val whole = Span(0, source.length)
    new Document(
      source,
      TreeReader.read(source, whole, syntax, LinkReader.read(source, _, syntax)),
      syntax
    )
