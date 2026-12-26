package ua.org.wikimedia.mediawiki4s.wikitext

/** Reads wikitext. */
object Wikitext:

  /** The page whose wikitext is `source`, read by `syntax`, that of its wiki. Every text can be
    * read: what MediaWiki would show as text is text here.
    */
  def parse(source: String, syntax: WikiSyntax): Document =
    new Document(source, TreeReader.read(source, Span(0, source.length), syntax), syntax)
