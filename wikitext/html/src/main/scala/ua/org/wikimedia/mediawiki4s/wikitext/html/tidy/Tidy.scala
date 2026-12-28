package ua.org.wikimedia.mediawiki4s.wikitext.html.tidy

/** The last step of a page's HTML: a tree out of tags that are nested badly or not closed, with
  * what stands loose in it put into paragraphs, as MediaWiki does it (`RemexDriver`, for which
  * browsers' rules are the model).
  */
private[html] object Tidy:

  def tidied(html: String): String = tidied(html, identity)

  /** `html` repaired, with `ofText` made on each of its texts. */
  def tidied(html: String, ofText: String => String): String =
    HtmlWriter(tree(html), ofText).written

  /** The tree of `html`, in an element of its own. */
  def tree(html: String): Element =
    val builder = TreeBuilder(Copies(MostCopies))
    val reader = Tables(builder, BodyTags(builder))
    HtmlTokens(html, reader).read()
    reader.finished()
    builder.root

  /** More than any page needs that is not made to need them. */
  private val MostCopies = 200_000
