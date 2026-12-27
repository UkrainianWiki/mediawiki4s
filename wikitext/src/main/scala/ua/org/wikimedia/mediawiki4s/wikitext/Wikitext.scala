package ua.org.wikimedia.mediawiki4s.wikitext

import ua.org.wikimedia.mediawiki4s.title.PageTitle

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

  /** The page that `source` redirects to, one of another wiki with its prefix; `None` when it is no
    * redirect, or one that names no page. MediaWiki takes the text of a page for that of the page
    * it redirects to when it is called as a template.
    */
  def redirect(source: String, syntax: WikiSyntax): Option[PageTitle] =
    Redirects.target(source, syntax)
