package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.collection.mutable

import TableReader.*

/** Cuts the tables that `nodes`, siblings of `document`, hold in their lines, as
  * `Parser::handleTables` of MediaWiki 1.47 does.
  *
  * It goes over the lines once. The tables that are open are on a stack, the innermost on top, so
  * no depth takes stack of the thread.
  */
private final class TableReader(
    document: Document,
    nodes: Vector[Node],
    headings: Vector[Node.Heading]
):

  private val lines = SourceLines(document.source, nodes, document.syntax)
  private val source = CellSource(document, nodes)

  import lines.text

  private val tags = lines.tableTags.iterator.buffered
  private val open = mutable.Stack.empty[OpenTable]
  private val done = Vector.newBuilder[Table]
  private val headingEnds = headings.map(_.span.end).toArray

  def read(): Vector[Table] =
    lines.foreach(line)
    while open.nonEmpty do close(text.length, lines.end)
    done.result()

  private def line(from: Int, until: Int): Unit =
    val start = lines.afterBlanks(from, until)
    val end = lines.beforeBlanks(start, until)
    val table = TableMarks.startIn(text, start, end)
    if table >= 0 then open.push(OpenTable(start, table, end)): Unit
    else if open.nonEmpty && start < end then lineOf(open.top, from, start, end)
    // Those of a line that ends a table stand behind its end, and belong to the table around it.
    tagsBefore(until)

  /** Gives the innermost table the tags that begin before `until` and that no table has yet. */
  private def tagsBefore(until: Int): Unit =
    while tags.headOption.exists(_.start < until) do
      val tag = tags.next()
      open.headOption.foreach(_.add(tag))

  private def lineOf(table: OpenTable, from: Int, start: Int, end: Int): Unit =
    // A cell ends before the end of the line above.
    val before = from - 1
    if text.startsWith(TableMarks.End, start) then
      close(before, lines.after(start + 1))
      val after = lines.afterBlanks(start + TableMarks.End.length, end)
      if after < end then open.headOption.foreach(textIn(_, after, end))
    else if text.startsWith(TableMarks.Row, start) then
      table.endRow(before)
      val attributes = text.indexWhere(_ != '-', start + 1)
      table.row = Some(
        OpenRow(start, lines.trimmed(if attributes < 0 then end else attributes, end))
      )
    else if text.startsWith(TableMarks.Caption, start) then
      table.endRow(before)
      cells(table, Kind.Caption, before, start, TableMarks.Caption.length, end)
    else if text.charAt(start) == '|' then cells(table, Kind.Data, before, start, 1, end)
    else if text.charAt(start) == '!' then cells(table, Kind.Header, before, start, 1, end)
    else textIn(table, start, end)

  /** A text that begins no part of `table`. */
  private def textIn(table: OpenTable, start: Int, end: Int): Unit =
    table.piece match
      case None => table.loose += lines.span(start, end)
      // The call may give rows, or more of this text.
      case Some(piece) if !piece.isLoose && lines.isCall(start) =>
        table.loose += lines.span(start, end)
      case _ => ()

  /** The cells or captions of the line whose mark of `length` stands at `start`. */
  private def cells(
      table: OpenTable,
      kind: Kind,
      before: Int,
      start: Int,
      length: Int,
      end: Int
  ): Unit =
    val from = start + length
    val written = text.substring(from, end)
    // Those in tags are hidden, and MediaWiki has a plain `<` as `&lt;` by now.
    val line =
      if kind == Kind.Header then written.replace(TableMarks.Headers, TableMarks.Cells) else written

    @tailrec def next(mark: Int, at: Int, endBefore: Int): Unit =
      val cut = line.indexOf(TableMarks.Cells, at)
      tagsBefore(endBefore)
      table.endPiece(endBefore)
      begin(table, kind, mark, from + at, line.substring(at, if cut < 0 then line.length else cut))
      if cut >= 0 then next(from + cut, cut + TableMarks.Cells.length, from + cut)

    next(start, 0, before)

  /** Begins a cell whose mark stands at `mark` and whose text `written`, that of its first line, at
    * `at`.
    */
  private def begin(table: OpenTable, kind: Kind, mark: Int, at: Int, written: String): Unit =
    if kind != Kind.Caption && table.row.isEmpty then
      table.row = Some(OpenRow(mark, Span(lines.place(mark), lines.place(mark))))
    val bar = written.indexOf('|')
    val hasAttributes = bar >= 0 && !TableMarks.isText(written.take(bar))
    val content = if hasAttributes then at + bar + 1 else at
    table.piece = Some(
      OpenPiece(
        kind,
        isLoose = kind == Kind.Caption && table.caption.isDefined,
        mark,
        attributes = Option.when(hasAttributes)(lines.trimmed(at, at + bar)),
        content,
        if hasAttributes then Covered.of(written.take(bar)) else Covered.One
      )
    )

  /** Ends the innermost table, whose last cell ends at `before`, at `end` of the source. */
  private def close(before: Int, end: Int): Unit =
    val closed = open.pop()
    closed.endRow(before)
    val table = closed.made(end)
    done += table
    open.headOption.foreach: outer =>
      outer.piece match
        case Some(piece) => piece.tables += table
        case None        => outer.loose += table.span

  // scalafix:off DisableSyntax.var
  /** A table that is not closed yet: its `{|` stands at `start`, and its line begins at `line` and
    * ends at `lineEnd`.
    */
  private final class OpenTable(line: Int, start: Int, lineEnd: Int):
    var caption: Option[TableCell] = None
    var row: Option[OpenRow] = None
    var piece: Option[OpenPiece] = None
    val rows: mutable.Builder[TableRow, Vector[TableRow]] = Vector.newBuilder
    val loose: mutable.Builder[Span, Vector[Span]] = Vector.newBuilder

    private val attributes = lines.trimmed(start + TableMarks.Start.length, lineEnd)
    private val from = lines.place(start)

    /** The `<table>`s that have not ended yet in the open cell, and the tags that are of none that
      * ends in its cell.
      */
    private val inside = mutable.Stack.empty[SourceLines.Tag]
    private val own = Vector.newBuilder[SourceLines.Tag]

    /** Takes a tag of HTML that stands in this table and in none in it. */
    def add(tag: SourceLines.Tag): Unit =
      if tag.name == SourceLines.TableName && !tag.isEnd then inside.push(tag): Unit
      else if inside.isEmpty then own += tag
      else if tag.isEnd && tag.name == SourceLines.TableName then inside.pop(): Unit

    /** Ends the cell or the caption that is open, if any, at `before`. A `<table>` that goes on
      * behind it takes the next cells into its own.
      */
    def endPiece(before: Int): Unit =
      own ++= inside
      inside.clear()
      piece.foreach: one =>
        val cell = one.made(before)
        if one.isLoose then loose += cell.span
        else if one.kind == Kind.Caption then caption = Some(cell)
        else row.foreach(_.cells += cell)
      piece = None

    /** A row without a cell is none, as in MediaWiki. */
    def endRow(before: Int): Unit =
      endPiece(before)
      row.foreach(one => rows ++= one.made)
      row = None

    def made(end: Int): Table =
      val before = NodeRow.lastUpTo(headingEnds, from)
      val tags = own.result().map(tag => Span(lines.place(tag.start), lines.after(tag.end)))
      Table(
        document,
        Span(from, end),
        attributes,
        caption,
        rows.result(),
        apart(loose.result() ++ tags),
        headings.lift(before),
        Span(lines.place(line), end),
        isKnown = tags.isEmpty
      )
  // scalafix:on DisableSyntax.var

  private final class OpenRow(start: Int, attributes: Span):
    val cells: mutable.ArrayBuffer[TableCell] = mutable.ArrayBuffer.empty

    def made: Option[TableRow] =
      cells.lastOption.map: last =>
        TableRow(Span(lines.place(start), last.span.end), attributes, cells.toVector)

  /** A cell or a caption that is not closed yet, its mark at `mark` and its text from `content`. It
    * `isLoose` when the table has a caption already.
    */
  private final class OpenPiece(
      val kind: Kind,
      val isLoose: Boolean,
      mark: Int,
      attributes: Option[Span],
      content: Int,
      covered: Covered
  ):
    val tables: mutable.ArrayBuffer[Table] = mutable.ArrayBuffer.empty

    def made(before: Int): TableCell =
      val inside = lines.between(content, before)
      TableCell(
        source,
        Span(lines.place(mark), inside.end),
        inside,
        attributes.getOrElse(Span(inside.start, inside.start)),
        kind == Kind.Header,
        covered,
        tables.toVector
      )

private[wikitext] object TableReader:

  /** `spans` in their order without those that stand in another. */
  private def apart(spans: Vector[Span]): Vector[Span] =
    val sorted = spans.sortBy(span => (span.start, -span.end))
    val ends = sorted.scanLeft(0)((end, span) => end.max(span.end))
    sorted.zip(ends).collect { case (span, end) if span.end > end => span }

  private enum Kind:
    case Caption, Header, Data

  /** The tables of `document` in the order in which they begin, also those in tags that hold
    * wikitext. A table in an argument of a call is none of them: only the call knows what it does
    * with it.
    */
  def read(document: Document): Vector[Table] =
    if !mayHoldTables(document.source) then Vector.empty
    else
      val found = Vector.newBuilder[Table]

      /** The texts still to be read, each with the last heading before it. */
      val left = mutable.Stack((document.nodesWithoutLinks, Option.empty[Node.Heading]))
      while left.nonEmpty do
        val (nodes, before) = left.pop()
        val headings = before.toVector ++ nodes.collect { case one: Node.Heading => one }
        val flat = SourceLines.flat(nodes)
        found ++= TableReader(document, flat, headings).read()
        val ends = headings.map(_.span.end).toArray
        flat.foreach:
          case Node.Extension(span, _, _, children) if children.nonEmpty =>
            val last = headings.lift(NodeRow.lastUpTo(ends, span.start))
            left.push((children, last)): Unit
          case _ => ()
      found.result().sortBy(_.span.start)

  /** Whether a `{` of `source` may be the first half of a `{|`. Nearly every page without a table
    * is known by that at once.
    */
  private def mayHoldTables(source: String): Boolean =
    @tailrec def from(at: Int): Boolean =
      val open = source.indexOf('{', at)
      open >= 0 && (isHalf(source, open + 1) || from(open + 1))
    from(0)

  /** Whether a `|`, what may be no text and stand before it, or a `{{!}}` begins at `at`. */
  private def isHalf(source: String, at: Int): Boolean =
    source.startsWith("|", at) || source.startsWith("<", at) || (source.startsWith(Call, at) &&
      source.startsWith("!", source.indexWhere(!Blanks.isBlank(_), at + Call.length)))

  private val Call = "{{"
