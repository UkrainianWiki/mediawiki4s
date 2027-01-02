package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.collection.mutable

import TableLines.*
import TableTag.Kind

/** Turns the marks of the `{| … |}`s in `lines` into tags, as `Parser::handleTables` of MediaWiki
  * 1.47 does. Like that it goes by the marks alone: what tags of HTML stand between them it does
  * not know.
  */
private[wikitext] final class TableLines(lines: SourceLines):

  import lines.text

  /** The `{|`s that are open, the innermost on top. */
  private val open = mutable.Stack.empty[Begun]
  private val found = Vector.newBuilder[TableTag]
  private val calls = Vector.newBuilder[CallLine]

  private val gaps = Vector.newBuilder[Int]

  // scalafix:off DisableSyntax.var
  /** Whether the last line is an empty one. */
  private var isAfterEmpty = false
  // scalafix:on DisableSyntax.var

  lines.foreach(line)

  /** The tags in the order of the text. */
  val tags: Vector[TableTag] = found.result()

  /** The lines in a `{|` that begin with a call, but for those that stand before any cell. */
  val callLines: Vector[CallLine] = calls.result()

  /** Where a line begins that is empty for MediaWiki behind another such one. */
  val emptyLines: Vector[Int] = gaps.result()

  private def line(from: Int, until: Int): Unit =
    val start = lines.afterBlanks(from, until)
    val end = lines.beforeBlanks(start, until)
    val isEmpty = start == end || (text.startsWith(TableMarks.Row, start) &&
      open.headOption.exists(begun => begun.piece.isEmpty && !begun.hasRow))
    if isEmpty && isAfterEmpty then gaps += from
    isAfterEmpty = isEmpty
    val table = TableMarks.startIn(text, start, end)
    if table >= 0 then
      val inside = table + TableMarks.Start.length
      found += begin(Kind.Table, start, table, end, lines.trimmed(inside, end), line = start)
      open.push(Begun.Nothing): Unit
    else if open.nonEmpty && start < end then marksOf(from, start, end)

  private def marksOf(from: Int, start: Int, end: Int): Unit =
    // A cell ends before the end of the line above.
    val before = from - 1
    if text.startsWith(TableMarks.End, start) then
      open.pop(): Unit
      found += TableTag.End(Kind.Table, before, start, start + TableMarks.End.length)
    else if text.startsWith(TableMarks.Row, start) then
      val attributes = text.indexWhere(_ != '-', start + 1)
      val inside = lines.trimmed(if attributes < 0 then end else attributes, end)
      val mark = TableTag.RowMark(before, start, end, inside, open.top.piece, open.top.hasRow)
      found += mark
      begun(Begun.Nothing.copy(rowMark = Some(mark)))
    else if text.startsWith(TableMarks.Caption, start) then
      cells(Kind.Caption, before, start, TableMarks.Caption.length, end)
    else if text.charAt(start) == '|' then cells(Kind.Data, before, start, 1, end)
    else if text.charAt(start) == '!' then cells(Kind.Header, before, start, 1, end)
    else if lines.isCall(start) then calls += CallLine(start, end)

  private def begun(now: Begun): Unit =
    open.pop(): Unit
    open.push(now): Unit

  /** The cells or captions of the line whose mark of `length` stands at `start`. */
  private def cells(kind: Kind, before: Int, start: Int, length: Int, end: Int): Unit =
    val from = start + length
    val written = text.substring(from, end)
    // Those in tags are hidden, and MediaWiki has a plain `<` as `&lt;` by now.
    val line =
      if kind == Kind.Header then written.replace(TableMarks.Headers, TableMarks.Cells)
      else written

    @tailrec def next(mark: Int, at: Int, endBefore: Int): Unit =
      val cut = line.indexOf(TableMarks.Cells, at)
      val own = line.substring(at, if cut < 0 then line.length else cut)
      found += cell(kind, endBefore, mark, from + at, own)
      begun(
        if kind == Kind.Caption then open.top.copy(piece = Some(kind))
        else Begun(hasRow = true, Some(kind), None)
      )
      if cut >= 0 then next(from + cut, cut + TableMarks.Cells.length, from + cut)

    next(start, 0, before)

  /** The beginning of a cell whose mark stands at `mark` and whose text `written`, that of its
    * first line, at `at`.
    */
  private def cell(kind: Kind, before: Int, mark: Int, at: Int, written: String): TableTag =
    val bar = written.indexOf('|')
    val hasAttributes = bar >= 0 && !TableMarks.isText(written.take(bar))
    val content = if hasAttributes then at + bar + 1 else at
    val attributes =
      if hasAttributes then lines.trimmed(at, at + bar)
      else
        val inside = lines.after(content - 1)
        Span(inside, inside)
    val covered = if hasAttributes then Covered.of(written.take(bar)) else Covered.One
    begin(
      kind,
      before,
      mark,
      content,
      attributes,
      covered,
      isFirst = !open.top.hasRow,
      rowMark = open.top.rowMark
    )

  private def begin(
      kind: Kind,
      before: Int,
      start: Int,
      until: Int,
      attributes: Span,
      covered: Covered = Covered.One,
      isFirst: Boolean = false,
      line: Int = 0,
      rowMark: Option[TableTag.RowMark] = None
  ): TableTag =
    val isHtml = false
    TableTag
      .Begin(kind, before, start, until, attributes, covered, isHtml, isFirst, line, rowMark)

private[wikitext] object TableLines:

  /** What the marks of a `{|` have begun and not ended: a row, and a cell or a caption. The
    * attributes of the `rowMark` wait for the next cell.
    */
  private final case class Begun(
      hasRow: Boolean,
      piece: Option[Kind],
      rowMark: Option[TableTag.RowMark]
  )

  private object Begun:
    val Nothing: Begun = Begun(hasRow = false, None, None)

  /** A line from its first character that is no blank until after its last. */
  final case class CallLine(start: Int, end: Int)
