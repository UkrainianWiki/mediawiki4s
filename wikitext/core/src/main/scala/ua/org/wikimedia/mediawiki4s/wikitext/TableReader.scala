package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.collection.mutable

import TableReader.*
import TableTag.Kind

/** Makes the tables that `nodes`, siblings of `document`, hold in their lines, as the page has them
  * in MediaWiki 1.47: the marks of a `{| … |}` and the tags of HTML are one sequence of tags, and a
  * table is made of them by the rules that HTML has for tables that lack some.
  *
  * It goes over the tags once. The tables that are open are on a stack, the innermost on top, so no
  * depth takes stack of the thread. Only that one takes what follows, and another table begins in
  * it only where it has an open cell or caption.
  */
private final class TableReader(
    document: Document,
    nodes: Vector[Node],
    headings: Vector[Node.Heading]
):

  private val lines = SourceLines(document.source, nodes, document.syntax)
  private val source = CellSource(document, nodes)
  private val marks = TableLines(lines)

  import lines.text

  private val html = lines.tableTags.iterator.buffered
  private val calls = marks.callLines.iterator.buffered
  private val emptyLines = marks.emptyLines.iterator.buffered
  private val open = mutable.Stack.empty[OpenTable]

  /** The `{|`s among them, so that none is looked for among many tables of HTML. */
  private val openWithMarks = mutable.Stack.empty[OpenTable]
  private val done = Vector.newBuilder[Table]
  private val headingEnds = headings.map(_.span.end).toArray

  def read(): Vector[Table] =
    marks.tags.foreach: mark =>
      htmlBefore(mark.start)
      take(mark)
      // Among the attributes of a mark a tag is no tag any more.
      while html.headOption.exists(_.start < mark.until) do html.next(): Unit
    htmlBefore(text.length)
    linesBefore(text.length)
    if open.nonEmpty then open.top.textUntil(text.length)
    while open.nonEmpty do close(text.length, lines.end)
    done.result()

  private def htmlBefore(until: Int): Unit =
    while html.headOption.exists(_.start < until) do take(html.next())

  /** Gives the lines that begin with a call before `until` to the innermost `{|`, and those that
    * are empty behind another such one to the innermost table.
    */
  private def linesBefore(until: Int): Unit =
    while calls.headOption.exists(_.start < until) do
      val line = calls.next()
      openWithMarks.headOption.foreach(_.addCall(line))
    while emptyLines.headOption.exists(_ < until) do
      emptyLines.next(): Unit
      open.headOption.foreach(_.addEmptyLine())

  private def take(tag: TableTag): Unit =
    linesBefore(tag.start)
    if open.nonEmpty then open.top.textUntil(tag.before)
    tag match
      case one: TableTag.Begin if one.kind == Kind.Table  => beginTable(one)
      case one: TableTag.Begin                            => open.headOption.foreach(_.begin(one))
      case one: TableTag.RowMark                          => open.headOption.foreach(_.mark(one))
      case TableTag.End(Kind.Table, before, start, until) =>
        if open.nonEmpty then
          close(before, lines.after(until - 1), isByMark = text.charAt(start) != '<')
      case one: TableTag.End => open.headOption.foreach(_.end(one))
    open.headOption.foreach(_.read = tag.until)

  /** A table in no cell of another one ends that, and stands beside it. */
  private def beginTable(tag: TableTag.Begin): Unit =
    while open.headOption.exists(_.piece.isEmpty) do close(tag.before, lines.place(tag.before))
    val table = OpenTable(tag)
    open.push(table): Unit
    if !tag.isHtml then openWithMarks.push(table): Unit

  /** Ends the innermost table, whose last cell ends at `before`, at `end` of the source: `isByMark`
    * when a `|}` does.
    */
  private def close(before: Int, end: Int, isByMark: Boolean = false): Unit =
    val closed = open.pop()
    if openWithMarks.headOption.exists(_ eq closed) then openWithMarks.pop(): Unit
    closed.endRow(before)
    val table = closed.made(end, isByMark)
    done += table
    open.headOption.foreach: outer =>
      outer.piece.foreach(_.tables += table)
      outer.read = closed.read

  // scalafix:off DisableSyntax.var
  /** A table that is not closed yet, begun by `tag`. */
  private final class OpenTable(tag: TableTag.Begin):
    /** As far as its text has been looked at. */
    var read: Int = tag.until
    var piece: Option[OpenPiece] = None
    private var caption: Option[TableCell] = None
    private var row: Option[OpenRow] = None

    /** The `|-` with which the next cell of the `{|` begins its row, if nothing stands between. */
    private var rowMark: Option[TableTag.RowMark] = None
    private var emptyLines: Int = 0
    private var hasRowMark: Boolean = false
    private val rows = Vector.newBuilder[TableRow]
    private val loose = Vector.newBuilder[Span]
    private val from = lines.place(tag.start)

    /** The text before `until` that no tag has taken; what is in no piece of it is loose. */
    def textUntil(until: Int): Unit =
      if piece.isEmpty && read < until then
        lines.linesIn(read, until): (start, end) =>
          val first = lines.afterBlanks(start, end)
          val last = lines.beforeBlanks(first, end)
          if first < last then loose += lines.span(first, last)

    /** The call may give rows, or more of the text that is there. */
    def addCall(line: TableLines.CallLine): Unit =
      if piece.exists(!_.isLoose) then loose += lines.span(line.start, line.end)

    /** In a cell it is a part of that. */
    def addEmptyLine(): Unit = if piece.isEmpty then emptyLines += 1

    def mark(tag: TableTag.RowMark): Unit =
      hasRowMark = true
      if piece.exists(one => tag.ends.contains(one.kind)) then endPiece(tag.before)
      if tag.endsRow && !isInCaption then endRow(tag.before)
      piece.foreach(_.rowMarks += lines.span(tag.start, tag.until))
      rowMark = Option.when(row.isEmpty && piece.isEmpty)(tag)

    def begin(tag: TableTag.Begin): Unit = tag.kind match
      case Kind.Row =>
        endRow(tag.before)
        row = Some(OpenRow(tag.start, tag.attributes))
        rowMark = None
      case Kind.Caption =>
        endRow(tag.before)
        piece = Some(OpenPiece(tag, isLoose = caption.isDefined))
        rowMark = None
      case _ =>
        if !tag.isHtml then hasRowMark = true
        if tag.isFirst then endRow(tag.before) else endPiece(tag.before)
        if row.isEmpty then
          val nowhere = Span(lines.place(tag.start), lines.place(tag.start))
          row = Some(
            tag.rowMark
              .filter(_ => tag.isFirst)
              .fold(OpenRow(tag.start, nowhere)): mark =>
                OpenRow(if rowMark.contains(mark) then mark.start else tag.start, mark.attributes)
          )
        rowMark = None
        piece = Some(OpenPiece(tag, isLoose = false))

    /** A caption needs its own end, or a mark that ends it. */
    private def isInCaption: Boolean = piece.exists(_.kind == Kind.Caption)

    /** An end without its beginning in this table does nothing. */
    def end(tag: TableTag.End): Unit =
      val end = lines.after(tag.until - 1)
      if tag.kind == Kind.Row then
        if !isInCaption then endRow(tag.before, Some(end))
      else if piece.exists(_.kind == tag.kind) then endPiece(tag.before, Some(end))

    /** Ends the cell or the caption that is open, if any: its text at `before`, and it itself at
      * `end` of the source, where it has an end of its own.
      */
    private def endPiece(before: Int, end: Option[Int] = None): Unit =
      piece.foreach: one =>
        val cell = one.made(before, end)
        if one.isLoose then loose += cell.span
        else if one.kind == Kind.Caption then caption = Some(cell)
        else row.foreach(_.cells += cell)
      piece = None

    /** A row without a cell is none, as in MediaWiki. */
    def endRow(before: Int, end: Option[Int] = None): Unit =
      endPiece(before)
      row.foreach(one => rows ++= one.made(end))
      row = None

    def made(end: Int, isByMark: Boolean): Table =
      val before = NodeRow.lastUpTo(headingEnds, from)
      Table(
        document,
        Span(from, end),
        tag.attributes,
        caption,
        rows.result(),
        apart(loose.result()),
        headings.lift(before),
        Span(lines.place(tag.line), end),
        tag.isHtml,
        emptyLines,
        hasRowMark,
        isByMark
      )
  // scalafix:on DisableSyntax.var

  private final class OpenRow(start: Int, attributes: Span):
    val cells: mutable.ArrayBuffer[TableCell] = mutable.ArrayBuffer.empty

    def made(end: Option[Int]): Option[TableRow] =
      cells.lastOption.map: last =>
        val span = Span(lines.place(start), end.getOrElse(last.span.end))
        TableRow(source, span, attributes, cells.toVector)

  /** A cell or a caption that is not closed yet, begun by `tag`. It `isLoose` when the table has a
    * caption already.
    */
  private final class OpenPiece(tag: TableTag.Begin, val isLoose: Boolean):
    val tables: mutable.ArrayBuffer[Table] = mutable.ArrayBuffer.empty

    /** The `|-` lines that do not end it. */
    val rowMarks: mutable.ArrayBuffer[Span] = mutable.ArrayBuffer.empty

    def kind: Kind = tag.kind

    def made(before: Int, end: Option[Int]): TableCell =
      val inside = lines.between(tag.until, before)
      TableCell(
        source,
        Span(lines.place(tag.start), end.getOrElse(inside.end)),
        inside,
        tag.attributes,
        kind == Kind.Header,
        tag.covered,
        tables.toVector,
        rowMarks.toVector
      )

private[wikitext] object TableReader:

  /** `spans` in their order without those that stand in another. */
  def apart(spans: Vector[Span]): Vector[Span] =
    val sorted = spans.sortBy(span => (span.start, -span.end))
    val ends = sorted.scanLeft(0)((end, span) => end.max(span.end))
    sorted.zip(ends).collect { case (span, end) if span.end > end => span }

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

  /** Whether there is a `<table` in `source` or a `{` that may be the first half of a `{|`. Nearly
    * every page without a table is known by that at once.
    */
  private def mayHoldTables(source: String): Boolean =
    HtmlTable.findFirstIn(source).isDefined || mayHoldMarks(source)

  /** What a text with such a tag has; a comment may stand in the name. */
  private val HtmlTable = "(?i)<(?:table|(?:t(?:a(?:bl?)?)?)?<)".r

  private def mayHoldMarks(source: String): Boolean =
    @tailrec def from(at: Int): Boolean =
      val open = source.indexOf('{', at)
      open >= 0 && (isHalf(source, open + 1) || from(open + 1))
    from(0)

  /** Whether a `|`, what may be no text and stand before it, or a `{{!}}` begins at `at`. */
  private def isHalf(source: String, at: Int): Boolean =
    source.startsWith("|", at) || source.startsWith("<", at) || (source.startsWith(Call, at) &&
      source.startsWith("!", source.indexWhere(!Blanks.isBlank(_), at + Call.length)))

  private val Call = "{{"
