package ua.org.wikimedia.mediawiki4s.wikitext

/** A link to the web: `[https://example.org words]`, or an address that stands by itself.
  * [[Document.webLinks]] gives them.
  *
  * `span` has the brackets of the first, and for a bare address it is the `address`. The `label` is
  * what stands behind the address, without blanks at its ends; MediaWiki shows a number for a link
  * without one. A call in the address or right behind a bare one is a part of it, since only the
  * wiki knows whether what the call gives goes on with the address.
  */
final class WebLink private[wikitext] (
    source: CellSource,
    val span: Span,
    val address: Span,
    val label: Option[Span]
):

  /** Whether it is written without brackets. */
  def isBare: Boolean = span == address

  /** Where it leads to, as the page's HTML has it: without comments, its codes decoded, and what no
    * address may have written as `%…`. One that begins with `//` has the protocol of its page.
    * Calls and parameters in it stay as they are written.
    */
  lazy val target: String = source.address(address)

  /** What a reader sees of the label, in one line, as [[TableCell.words]] has it. */
  lazy val words: Option[String] = label.map(source.words(_, Vector.empty))
