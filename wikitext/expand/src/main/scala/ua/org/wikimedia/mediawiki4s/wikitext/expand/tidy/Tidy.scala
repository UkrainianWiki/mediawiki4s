package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

/** The last step of a page's HTML: a tree out of tags that are nested badly or not closed, with
  * what stands loose in it put into paragraphs, as MediaWiki does it (`RemexDriver`, for which
  * browsers' rules are the model).
  */
private[wikitext] object Tidy:

  def tidied(html: String): String = tidied(html, identity)

  /** `html` repaired, with `ofText` made on each of its texts. */
  def tidied(html: String, ofText: String => String): String = repaired(html, ofText).html

  /** The same, and whether the page is formatted to its end. */
  def repaired(html: String, ofText: String => String): Repaired =
    val copies = Copies(MostCopies)
    val written = HtmlWriter(tree(html, copies), ofText).written
    Repaired(written, !copies.isExhausted)

  /** The tree of `html`, in an element of its own. */
  def tree(html: String): Element = tree(html, Copies(MostCopies))

  /** The same without paragraphs for loose text. */
  def plainTree(html: String): Element = tree(html, Copies(MostCopies), wrapsText = false)

  private def tree(html: String, copies: Copies, wrapsText: Boolean = true): Element =
    val builder = TreeBuilder(copies, wrapsText)
    val reader = Tables(builder, BodyTags(builder))
    HtmlTokens(html, reader).read()
    reader.finished()
    builder.root

  /** More than any page needs that is not made to need them. */
  private val MostCopies = 200_000

/** `isWhole` is `false` when formatted text began again so often that the rest was left without. */
final private[wikitext] case class Repaired(html: String, isWhole: Boolean)
