package ua.org.wikimedia.mediawiki4s.wikitext

/** The text in which cells stand: `nodes`, siblings of `document` in its order. */
private[wikitext] final class CellSource(document: Document, nodes: Vector[Node]):

  private val row = NodeRow(nodes)

  /** What the source has in `span`, without comments and without blanks at its ends. */
  def text(span: Span): String = Blanks.trimmed(document.kept(Part(span, row.in(span))))

  /** What a reader sees of `span`, but for `without`, which stand in it in order. */
  def words(span: Span, without: Vector[Span]): String =
    Words.of(document, LinkReader.spansBetween(span, without).map(row.in))
