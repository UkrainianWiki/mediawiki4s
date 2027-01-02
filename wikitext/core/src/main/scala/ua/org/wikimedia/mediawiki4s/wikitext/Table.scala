package ua.org.wikimedia.mediawiki4s.wikitext

import scala.collection.immutable.VectorMap

/** A table of a page, written as `{| … |}` or, when it `isHtml`, as `<table>`; [[Document.tables]]
  * gives them. Rows and cells may be written either way in both, and are those that MediaWiki makes
  * of them. Each part is known by its place in the source. Two tables are equal only when they are
  * the same one.
  *
  * `rows` are those with a cell, for one without any shows nothing, and `caption` is the first.
  * `attributes` is what stands behind the `{|` or in the tag, an empty span when that is nothing. A
  * table that is not closed ends with the page. `withIndent` is the `span` from the `:` before it
  * on.
  *
  * What stands in no cell is in `loose`, by its places: a text before a row's first cell, a second
  * caption, and above all a call where a row is expected. A line of a `{|` that begins with a call
  * is in it too, though it is a part of the cell before it: only the wiki knows whether it gives
  * rows. So where `loose` is not empty the table may have more rows than these. Those of calls are
  * in the text of the page with its templates expanded. A call elsewhere in a cell may give cells
  * too, and nothing tells of that.
  */
final class Table private[wikitext] (
    document: Document,
    val span: Span,
    val attributes: Span,
    val caption: Option[TableCell],
    val rows: Vector[TableRow],
    val loose: Vector[Span],
    heading: Option[Node.Heading],
    private[wikitext] val withIndent: Span,
    val isHtml: Boolean,
    private[wikitext] val emptyLines: Int,
    private[wikitext] val hasRowMark: Boolean,
    private[wikitext] val endsWithMark: Boolean
):

  // `emptyLines` counts those between the rows that stand behind another one: MediaWiki makes a
  // paragraph of them, before the table. A `|-` that ends no row is an empty line for it. Where the
  // marks of a `{|` have begun no row (`hasRowMark`), it has an empty one at its end. It
  // `endsWithMark` when a `|}` ends it.

  /** The heading of the section in which the table begins. */
  lazy val section: Option[Node.Heading] = heading.map(document.withLinks)

  /** The table laid out: each merged cell in all the places that it covers. */
  lazy val grid: TableGrid = TableGrid.of(rows)

  /** The cells under the one header of the first row whose [[TableCell.words]] are `heading`, from
    * the top, a merged one once for each row that it covers. A row that ends before the column has
    * none and is left out, so the cells of two columns do not belong together by their numbers: for
    * that there is [[records]].
    *
    * `None` without such a header, with more than one, with one over several columns, when the
    * second row has headers only too, and for a table whose [[grid]] is not whole. Where [[loose]]
    * is not empty cells may be missing.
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

  /** The rows after the first, each as its cells by the words of the headers above them, in their
    * order; [[Fields]] reads one into a named tuple or a class. A row that ends early lacks the
    * names of the others, and a cell under no header has no name: it is in [[grid]] alone.
    *
    * `None` when the headers do not tell the columns apart: when the first row has another cell
    * than headers, two of the same words or a merged one, when the second row has headers only and
    * so belongs to them, and when the [[grid]] is not whole. Where [[loose]] is not empty rows may
    * be missing.
    */
  def records: Option[Vector[TableRecord]] =
    val names = headers.map(_.cell.words)
    val isTold = headers.nonEmpty && names.distinct.size == names.size &&
      headers.forall(one => one.cell.isHeader && !one.cell.isMerged)
    val headings = names.toSet
    Option.when(isTold)(
      grid.rows.drop(1).map(row => TableRecord(names.zip(row.map(_.cell)).to(VectorMap), headings))
    )

  /** Adds a row with the texts `cells` at the end; [[Document.edited]] puts it in the page. It is
    * the other form with the last of [[rows]] as `after`. A table without one is refused, since
    * nothing tells its columns.
    */
  def addRow(cells: Vector[String]): Edit = document.addRow(this, cells, None)

  /** Adds a row with the texts `cells` right below the row `after`. It is written as that one: with
    * marks or tags, in one line or with a line for each cell, and with the same blanks. It has no
    * attributes, and a header in a column where all rows that have another cell too have one, as
    * with the names of the rows. Several rows added below one come in the order of the edits. No
    * row can be put above the first one.
    *
    * The page read again has these texts in the cells of this row, and every other cell, row,
    * table, call and link as before. Where that cannot be promised the change is refused with an
    * [[EditRefusedException]], here or by [[Document.edited]]:
    *   - another number of cells than the table has columns, as the widest row of its [[grid]];
    *   - a text that [[TableCell.set]] refuses in its place;
    *   - a place that a merged cell reaches over, one from below the last row on too, and a table
    *     whose [[grid]] is not whole;
    *   - a table in HTML with empty lines behind one another between its rows, which MediaWiki
    *     shows before the table;
    *   - a table with a call between its rows, and a row `after` whose last cell has a line that
    *     begins with a call: each may give rows, and nobody knows where the new one would stand;
    *   - the end of a table that is not closed;
    *   - a row `after` with cells in marks and in HTML, and one that does not end its line where
    *     the new one has to begin one.
    *
    * A row of another table, and one of a page read with [[Wikitext.parseTranscluded]], are
    * mistakes of the program, for which there is a plain `IllegalArgumentException`.
    */
  def addRow(cells: Vector[String], after: TableRow): Edit =
    document.addRow(this, cells, Some(after))

  /** The first row, none where the grid or a second row of headers does not tell the columns. */
  private def headers: Vector[GridPlace] =
    val isTold = grid.isWhole && !grid.rows.lift(1).exists(_.forall(_.cell.isHeader))
    if isTold then grid.rows.headOption.getOrElse(Vector.empty) else Vector.empty

/** A row of a [[Table]], from its `|-` or `<tr>`, or from its first cell without one, until the end
  * of its last cell or its `</tr>`. `attributes` is what stands behind the `|-` or in the `<tr>`. A
  * `|-` may stand before the row, with a caption or a row in HTML between the two, and give its
  * attributes all the same.
  */
final class TableRow private[wikitext] (
    source: CellSource,
    val span: Span,
    val attributes: Span,
    val cells: Vector[TableCell]
):

  /** Takes the row away, from its `|-` or `<tr>` to the end of its last cell, with the lines that
    * it has for itself; [[Document.edited]] changes the page. Comments before it stay, and so does
    * the `|-` of the row below it. A table may lose its only row.
    *
    * The page read again has every other cell, row, table, call and link as before. Where that
    * cannot be promised the change is refused with an [[EditRefusedException]], here or by
    * [[Document.edited]]:
    *   - a row that a merged cell covers together with another one, and one of a table whose
    *     [[Table.grid]] is not whole;
    *   - one with a line that begins with a call, in a cell or before the first one: it may stand
    *     for rows or cells. The form with [[Swallowed]] may drop it;
    *   - one with a `<ref>` or the like that has other cells in it, as one without its end has.
    *     That form may drop these too;
    *   - one with a text in no cell, which shows before the table, also in the line of such a call;
    *   - one in HTML right behind a text in no cell, such as a `<tbody>`, or in a table with empty
    *     lines behind one another between the rows: what MediaWiki shows of them before the table
    *     may depend on the row;
    *   - one with the `|-` that gives the next row its attributes, in a cell in HTML without an
    *     end;
    *   - one with the only text of a footnote that stays in use elsewhere by its name, `<ref
    *     name="x" />`. Set that text in another place in the same [[Document.edited]], or take the
    *     other uses away with it. Names and texts that a template gives are not seen;
    *   - one with a `<noinclude>`, `<onlyinclude>` or `<includeonly>`.
    *
    * A row of a page read with [[Wikitext.parseTranscluded]] is a mistake of the program, for which
    * there is a plain `IllegalArgumentException`.
    */
  def remove: Edit = remove(Swallowed.Refuse)

  /** The same, told what to do with lines that begin with a call, and with cells that a tag has in
    * it: [[Swallowed.Drop]] takes them away with the row. All else that is refused is refused then
    * too.
    */
  def remove(swallowed: Swallowed): Edit = source.remove(this, swallowed)

/** A cell of a [[Table]], or its caption. `span` has all of it from its mark or tag on, with its
  * end tag if it has one, and `content` only what stands behind its `attributes`, with the blanks
  * around that. `isHeader` is one with a `!` or a `<th>`. `tables` are those that begin in it,
  * without the ones in these.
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
    val tables: Vector[Table],
    rowMarks: Vector[Span]
):

  /** What stands in the [[content]] and shows nothing of its own: the [[tables]], and the lines
    * with a `|-` that end nothing, since no mark has begun the cell.
    */
  private[wikitext] lazy val without: Vector[Span] =
    (tables.map(_.withIndent) ++ rowMarks).sortBy(_.start)

  /** How many rows and columns the cell covers, at most as many as a browser lets it: 65,534 and
    * 1,000. `rowspan="0"`, all the rows that follow, is 65,534.
    */
  def rowspan: Int = covered.rows
  def colspan: Int = covered.columns

  private[wikitext] def isMerged: Boolean = rowspan > 1 || colspan > 1

  /** The source of [[content]] without comments and without blanks at its ends. Its links and marks
    * stay as they are written, and nothing in it is expanded.
    *
    * It is made anew each time, at the cost of its length: the text of a cell holds those of all
    * tables in it, so to keep each would take the memory of the page once for each level of them.
    */
  def text: String = source.text(content)

  /** Sets the [[text]] of the cell or caption; [[Document.edited]] puts the change in the page. Its
    * mark or tag and its attributes stay, and so do the blanks, the ends of lines and the comments
    * around the text, while what stands in it goes, tables too. An empty cell gets blanks as the
    * one beside it has them, and a text that would make another mark of a `|` right before it, such
    * as `-1`, gets one, and so does one that begins with a call, which may give such a text. An
    * empty text leaves an empty cell, with a blank where a `||` would stand right behind the `|` of
    * its attributes.
    *
    * The page read again has this text in this cell, and every other cell, row, table, call and
    * link as before. Where that cannot be promised the change is refused with an
    * [[EditRefusedException]], here or by [[Document.edited]], whose message tells the table, the
    * row and the column and never the text. They count from 1, and the column counts the cells of
    * the row as they are written, not the columns of the [[Table.grid]]. Of several edits it names
    * the one with which the page is first read otherwise:
    *   - a text that would be more than one cell: with a `|`, a `||` or a `{{!}}` outside links and
    *     calls, a `!!` in a line of headers, a line that begins with a mark of a table, or a tag
    *     such as `</td>`. Nothing is escaped: write a `|` as `<nowiki>|</nowiki>`. Where the text
    *     cannot be parted it is allowed, as a `|` in most cells in HTML;
    *   - a text of several lines where another cell follows in the same line, `| a || b`, and one
    *     with a call that has the end of a line in a value, `{{t|a⏎}}`. At the ends of a named
    *     value it is allowed, and so is one before a `|`, as in a call with a line for each
    *     parameter;
    *   - a bracket, a tag of an extension or a comment in it that is not closed;
    *   - a `<noinclude>`, `<onlyinclude>` or `<includeonly>` in it or in the old text;
    *   - a cell that a link or the like reaches out of, `[[a||b]]`;
    *   - an old text with the only text of a footnote that stays in use elsewhere by its name, as
    *     [[TableRow.remove]] tells, when the new one lacks it;
    *   - an old text with a call that has the end of a line in a value, where another cell follows
    *     in the same line: the page may have no such cell;
    *   - an old text with a line that begins with a call: that may stand for rows or cells, as
    *     [[Table.loose]] tells. The form with [[Swallowed]] may drop it;
    *   - an old text with a `<ref>` or the like that has other cells in it, as one without its end
    *     has. That form may drop these too.
    *
    * What a template of the new text gives is not known here: one that gives a `|` or several lines
    * by itself may still make more cells.
    *
    * A list or a table in the new text has to begin a line: `"\n* a"`. A cell of a page read with
    * [[Wikitext.parseTranscluded]] is a mistake of the program, for which there is a plain
    * `IllegalArgumentException`.
    */
  def set(text: String): Edit = set(text, Swallowed.Refuse)

  /** The same, told what to do with lines of the old text that begin with a call, and with cells
    * that a tag has in it: [[Swallowed.Drop]] takes them away with it. All else that is refused is
    * refused then too.
    */
  def set(text: String, swallowed: Swallowed): Edit = source.edit(this, text, swallowed)

  /** The edit that sets the text and begins a refusal with `what`. */
  private[wikitext] def textEdit(text: String, what: () => String): Edit =
    source.edit(this, text, Swallowed.Refuse, what).edit

  /** What a reader sees of it, in one line: the label of a link, or its target without one, and
    * characters for their codes. Left out are files, footnotes, categories, the tags of HTML, the
    * marks of bold and italic text, headings and lists, and the [[tables]] in it. A call stays as
    * it is written, since only the wiki knows its words. Every run of blanks is one, a no-break
    * space and a `<br>` too.
    */
  lazy val words: String = source.words(content, without)

  /** Whether the [[words]] are written as one piece, so that no two texts were joined. */
  private[wikitext] def isTogether: Boolean = source.isTogether(content, without)

  /** Whether `node`, one of the page's, stands in it. */
  def contains(node: Node): Boolean = node.span.start >= span.start && node.span.end <= span.end
