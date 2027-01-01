package ua.org.wikimedia.mediawiki4s.wikitext

/** A tag that decides which lists a page has, as MediaWiki's parser leaves it to the repair of the
  * page: one that the page writes in HTML, or what the marks of a line became. What stood before it
  * ends at `before`, a place in a [[SourceLines]].
  */
private[wikitext] sealed trait ListTag:
  def before: Int

private[wikitext] object ListTag:

  /** The elements that begin or end lists and items, those of HTML 5 by their jobs. */
  enum Element:
    case Bullets, Numbers, Definitions

    /** `<li>`, `<dt>` and `<dd>`. */
    case Entry, Term, Description

    /** Elements whose end also ends the lists that began in them. */
    case Division, Quotation, Center, Heading

    /** A table and its cells, a caption among them, which keep in what begins in them. */
    case Table, Cell

  object Element:
    val Lists: Map[Element, ListKind] = Map(
      Bullets -> ListKind.Bullets,
      Numbers -> ListKind.Numbers,
      Definitions -> ListKind.Definitions
    )
    val Items: Set[Element] = Set(Entry, Term, Description)

  /** The mark or the tag begins at `start`, and what is in the element at `until`. */
  final case class Begin(element: Element, before: Int, start: Int, until: Int, isHtml: Boolean)
      extends ListTag

  final case class End(element: Element, before: Int, until: Int, isHtml: Boolean) extends ListTag

  /** Where the table or the cell `id`, which the source has in `span`, begins, or ends if it
    * `isEnd`.
    */
  final case class Border(element: Element, before: Int, id: Int, span: Span, isEnd: Boolean)
      extends ListTag
