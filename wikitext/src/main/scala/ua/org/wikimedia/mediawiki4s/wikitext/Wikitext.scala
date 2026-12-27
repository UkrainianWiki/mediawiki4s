package ua.org.wikimedia.mediawiki4s.wikitext

/** Reads wikitext. */
object Wikitext:

  /** The page whose wikitext is `source`, as it is viewed, read by `syntax`, that of its wiki.
    * Every text can be read: what MediaWiki would show as text is text here.
    */
  def parse(source: String, syntax: WikiSyntax): Document =
    new Document(source, syntax, Reading.Viewed)

  /** The same page as the pages get it that call it as a template, before its parameters are filled
    * in: without what stands in `<noinclude>`, with what stands in `<includeonly>`, and, when it
    * has `<onlyinclude>` and `</onlyinclude>`, only with what stands between those. It is for
    * reading: a change is made on the page as it is viewed, so `set` and `remove` are refused here.
    */
  def parseTranscluded(source: String, syntax: WikiSyntax): Document =
    new Document(source, syntax, Reading.Transcluded)
