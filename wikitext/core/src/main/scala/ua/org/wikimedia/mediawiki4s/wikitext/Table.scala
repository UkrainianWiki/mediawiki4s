package ua.org.wikimedia.mediawiki4s.wikitext

/** A table of a page, `{| … |}`, as the page writes it; [[Document.tables]] gives them. Each part
  * is known by its place in the source. Two tables are equal only when they are the same one.
  *
  * `rows` are those with a cell, for one without any is none in MediaWiki either, and `caption` is
  * the first. `attributes` is what stands behind the `{|`, an empty span when that is nothing. A
  * table that is not closed ends with the page. `withIndent` is the `span` from the `:` before it
  * on.
  *
  * What stands in no cell is in `loose`, by its places: a text before a row's first cell, a table
  * there, a second caption, and above all a call where a row is expected. A call alone on its line
  * after a header or the caption is a part of that cell, and is in `loose` as well: only the wiki
  * knows whether it gives rows. So where `loose` is not empty the table may have more rows than
  * these, which the text of the page with its templates expanded has. A call elsewhere in a cell
  * may give cells too, and nothing tells of that.
  */
final class Table private[wikitext] (
    document: Document,
    val span: Span,
    val attributes: Span,
    val caption: Option[TableCell],
    val rows: Vector[TableRow],
    val loose: Vector[Span],
    heading: Option[Node.Heading],
    private[wikitext] val withIndent: Span
):

  /** The heading of the section in which the table begins. */
  lazy val section: Option[Node.Heading] = heading.map(document.withLinks)

  /** The table laid out: each merged cell in all the places that it covers. */
  lazy val grid: TableGrid = TableGrid.of(rows)

  /** The cells under the one header of the first row whose [[TableCell.words]] are `heading`, from
    * the top, a merged one once for each row that it covers. A row that ends before the column has
    * none. `None` without such a header, with more than one, with one over several columns, and for
    * a table whose [[grid]] is not whole.
    */
  def column(heading: String): Option[Vector[TableCell]] =
    val found = for
      (place, at) <- headers.zipWithIndex
      if place.cell.isHeader && place.cell.words == heading
    yield at -> place.cell
    found match
      case Vector((at, header)) =>
        Some(grid.rows.drop(1).flatMap(_.lift(at)).map(_.cell).filterNot(_ eq header))
      case _ => None

  /** The rows after the first, each as its cells by the words of the headers above them. A row that
    * ends early lacks the names of the others, and a cell under no header has no name: it is in
    * [[grid]] alone.
    *
    * `None` when the headers do not tell the columns apart: when the first row has another cell
    * than headers, two of the same words or a merged one, when the second row has headers only and
    * so belongs to them, and when the [[grid]] is not whole.
    */
  def records: Option[Vector[Map[String, TableCell]]] =
    val names = headers.map(_.cell.words)
    val isTold = headers.nonEmpty && names.distinct.size == names.size &&
      headers.forall(one => one.cell.isHeader && !one.cell.isMerged) &&
      !grid.rows.lift(1).exists(_.forall(_.cell.isHeader))
    Option.when(isTold)(grid.rows.drop(1).map(row => names.zip(row.map(_.cell)).toMap))

  /** The first row, none where the grid does not tell the columns. */
  private def headers: Vector[GridPlace] =
    if grid.isWhole then grid.rows.headOption.getOrElse(Vector.empty) else Vector.empty

/** A row of a [[Table]], from its `|-`, or from its first cell without one, until the end of its
  * last cell. `attributes` is what stands behind the `|-`.
  */
final class TableRow private[wikitext] (
    val span: Span,
    val attributes: Span,
    val cells: Vector[TableCell]
)

/** A cell of a [[Table]], or its caption. `span` has all of it from its mark on, and `content` only
  * what stands behind its `attributes`, with the blanks around that. `isHeader` is one with a `!`.
  * `tables` are those that begin in it, without the ones in these.
  *
  * The links and calls in it are those of the page that it [[contains]]: `page.links.filter(
  * cell.contains)`. MediaWiki cuts a table before it reads links, so a link of the page may reach
  * over two cells and is in none of them, `[[a||b]]`.
  */
final class TableCell private[wikitext] (
    source: CellSource,
    val span: Span,
    val content: Span,
    val attributes: Span,
    val isHeader: Boolean,
    private[wikitext] val covered: Covered,
    val tables: Vector[Table]
):

  /** How many rows and columns the cell covers, at most as many as a browser lets it: 65,534 and
    * 1,000. `rowspan="0"`, all the rows that follow, is 65,534.
    */
  def rowspan: Int = covered.rows
  def colspan: Int = covered.columns

  private[wikitext] def isMerged: Boolean = rowspan > 1 || colspan > 1

  /** The source of [[content]] without comments and without blanks at its ends. Its links and marks
    * stay as they are written, and nothing in it is expanded.
    */
  lazy val text: String = source.text(content)

  /** What a reader sees of it, in one line: the label of a link, or its target without one, and
    * characters for their codes. Left out are files, footnotes, categories, the tags of HTML, the
    * marks of bold and italic text, headings and lists, and the [[tables]] in it. A call stays as
    * it is written, since only the wiki knows its words. Every run of blanks is one, a no-break
    * space and a `<br>` too.
    */
  lazy val words: String = source.words(content, tables.map(_.withIndent))

  /** Whether `node`, one of the page's, stands in it. */
  def contains(node: Node): Boolean = node.span.start >= span.start && node.span.end <= span.end
