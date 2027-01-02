package ua.org.wikimedia.mediawiki4s.wikitext

/** The text in which cells stand: `nodes`, siblings of `document` in its order. */
private[wikitext] final class CellSource(document: Document, nodes: Vector[Node]):

  private val row = NodeRow(nodes)

  /** What the source has in `span`, without comments and without blanks at its ends. */
  def text(span: Span): String = Blanks.trimmed(document.kept(Part(span, row.in(span))))

  /** Puts `text` into `cell`, one of these, as [[TableCell.set]] tells. */
  def edit(cell: TableCell, text: String, swallowed: Swallowed): Edit =
    val what = () => s"${document.tablePlaces.nameOf(cell)} cannot be set"
    edit(cell, text, swallowed, what).edit

  /** The same with `what` for a refusal to begin with. */
  def edit(cell: TableCell, text: String, swallowed: Swallowed, what: () => String): CellEdit =
    document.requireViewed()
    CellEdit(document, cell, Part(cell.content, row.in(cell.content)), text, swallowed, what)

  /** Takes `old`, a row with these cells, away, as [[TableRow.remove]] tells. */
  def remove(old: TableRow, swallowed: Swallowed): Edit =
    document.requireViewed()
    RowRemoval(document, old, row.in(old.span), swallowed).edit(edit(_, "", swallowed, _))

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
    Words.of(document, around(span, without), without)

  /** Whether those words stand together in the source, see [[Words.isTogether]]. */
  def isTogether(span: Span, without: Vector[Span]): Boolean =
    Words.isTogether(document, around(span, without), without)

  /** The nodes of `span` with a comment in the place of each of `without`, so that a link around
    * one is read as a link, and nothing of what it has is looked at.
    */
  private def around(span: Span, without: Vector[Span]): Vector[Node] =
    val kept = LinkReader.spansBetween(span, without).map(row.in)
    kept
      .zipAll(without.map(Node.Comment(_)).map(Vector(_)), Vector.empty, Vector.empty)
      .flatMap(_ ++ _)
