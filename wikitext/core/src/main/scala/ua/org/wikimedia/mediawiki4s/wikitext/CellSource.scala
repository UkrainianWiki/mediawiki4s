package ua.org.wikimedia.mediawiki4s.wikitext

/** The text in which cells stand: `nodes`, siblings of `document` in its order. */
private[wikitext] final class CellSource(document: Document, nodes: Vector[Node]):

  private val row = NodeRow(nodes)

  /** What the source has in `span`, without comments and without blanks at its ends. */
  def text(span: Span): String = Blanks.trimmed(document.kept(Part(span, row.in(span))))

  /** What the address in `span` leads to, with the calls in it as they are written. */
  def address(span: Span): String =
    val nodes = row.in(span)
    val calls = nodes.collect:
      case node: (Node.Template | Node.Parameter) => document.kept(Part(node.span, Vector(node)))
    val clean = AddressRules.clean(Siblings(document.source, nodes).text)
    // A character that stands for a call may be written in the page too; then nothing is put back.
    val pieces = clean.split(Siblings.Unknown.toString, -1).toVector
    if pieces.size == calls.size + 1 then pieces.zipAll(calls, "", "").map(_ + _).mkString
    else clean

  /** What a reader sees of `span`, but for `without`, which stand in it in order. */
  def words(span: Span, without: Vector[Span]): String =
    Words.of(document, pieces(span, without))

  /** Whether those words stand together in the source, see [[Words.isTogether]]. */
  def isTogether(span: Span, without: Vector[Span]): Boolean =
    Words.isTogether(document, pieces(span, without))

  private def pieces(span: Span, without: Vector[Span]): Vector[Vector[Node]] =
    LinkReader.spansBetween(span, without).map(row.in)
