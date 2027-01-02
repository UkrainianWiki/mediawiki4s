package ua.org.wikimedia.mediawiki4s.wikitext

/** A tag of a table as MediaWiki's parser leaves it to the repair of the page: one that the page
  * writes in HTML, or what a mark of a `{| … |}` became. Places are those of a [[SourceLines]].
  */
private[wikitext] sealed trait TableTag:

  /** What stood before it ends at `before`, and the mark begins at `start`. */
  def before: Int
  def start: Int

  /** Where what stands in the part begins, or what stands behind its end. */
  def until: Int

private[wikitext] object TableTag:

  /** What a tag begins or ends; a `Header` and a `Data` are cells. */
  enum Kind:
    case Table, Caption, Row, Header, Data

  /** The attributes are in the span; `covered` is what they say of a cell. A cell of a `{|`
    * `isFirst` when no mark has begun its row: then a row begins with it. `line` is where the line
    * of a `{|` begins. The attributes of that row are those of the `rowMark`, the last `|-` before
    * it, whatever else stands between the two.
    */
  final case class Begin(
      kind: Kind,
      before: Int,
      start: Int,
      until: Int,
      attributes: Span,
      covered: Covered,
      isHtml: Boolean,
      isFirst: Boolean,
      line: Int,
      rowMark: Option[RowMark] = None
  ) extends TableTag

  final case class End(kind: Kind, before: Int, start: Int, until: Int) extends TableTag

  /** The `|-` of a row, which begins with its first cell. It ends only what a mark has begun: the
    * cell or the caption `ends`, if any, and a row if it `endsRow`.
    */
  final case class RowMark(
      before: Int,
      start: Int,
      until: Int,
      attributes: Span,
      ends: Option[Kind],
      endsRow: Boolean
  ) extends TableTag
