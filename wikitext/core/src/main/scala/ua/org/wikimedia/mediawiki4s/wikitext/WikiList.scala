package ua.org.wikimedia.mediawiki4s.wikitext

/** What a [[WikiList]] is by its marks: `*`, `#`, or `;` and `:`. */
enum ListKind:

  case Bullets, Numbers

  /** Of terms and what is said of them. A `:` that only moves a text to the right makes one too. */
  case Definitions

/** A list that lines with marks make, as MediaWiki's HTML has it. `span` begins with the first mark
  * and ends with the last line. A list that stands in an item of another one is in
  * [[ListItem.lists]].
  *
  * MediaWiki ends a list at each line that has no marks, at an empty one too. So a call alone on
  * its line ends it here: whether it gives more items only the text of the page with its templates
  * expanded can tell.
  */
final class WikiList private[wikitext] (
    val span: Span,
    val kind: ListKind,
    val items: Vector[ListItem]
)

/** An item of a [[WikiList]]. `span` has all of it from its last mark on, with the lists under it,
  * and `content` only its own text, from behind the mark on. Both end with the last character that
  * the page shows, so before the categories that stand behind the last item. An item `isTerm` when
  * it stands behind a `;`: `; term : text` makes two items.
  *
  * The `lists` under it may stand in one another as deep as a line has marks. An item has no text
  * when its line has more marks than the one before it gave reason for: `** a` alone is a list in
  * an item without a text.
  */
final class ListItem private[wikitext] (
    source: CellSource,
    val span: Span,
    val content: Span,
    val isTerm: Boolean,
    val lists: Vector[WikiList]
):

  /** The source of [[content]] without comments and without blanks at its ends. Its links and marks
    * stay as they are written, and nothing in it is expanded.
    */
  def text: String = source.text(content)

  /** What a reader sees of it, in one line, as [[TableCell.words]] has it, without the [[lists]]
    * under it.
    */
  lazy val words: String = source.words(content, Vector.empty)

  /** Whether `node`, one of the page's, stands in it or in the lists under it. */
  def contains(node: Node): Boolean = node.span.start >= span.start && node.span.end <= span.end
