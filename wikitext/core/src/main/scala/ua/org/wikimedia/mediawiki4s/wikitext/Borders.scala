package ua.org.wikimedia.mediawiki4s.wikitext

import scala.collection.mutable

/** Places that do not overlap, in the order of the text. */
private[wikitext] final class Places(spans: Vector[Span]):
  private val starts = spans.map(_.start).toArray

  def in(from: Int, until: Int): Vector[Span] =
    spans.slice(NodeRow.lastUpTo(starts, from - 1) + 1, NodeRow.lastUpTo(starts, until - 1) + 1)

  /** Whether `span` stands in one of them. */
  def hold(span: Span): Boolean =
    spans.lift(NodeRow.lastUpTo(starts, span.start)).exists(_.end >= span.end)

/** What ends a line of a page besides its ends of lines: by the time that MediaWiki looks for links
  * to the web and for bold and italic, tables and headings are HTML.
  */
private[wikitext] object Borders:

  /** What stands in `tables` and in no cell of them. They are all of a page, those in cells of
    * others too.
    */
  def of(tables: Vector[Table]): Places =
    val spans = tables.flatMap: table =>
      val cells = table.caption.toVector ++ table.rows.flatMap(_.cells)
      (table.attributes +: table.rows.map(_.attributes)) ++
        cells.map(cell => Span(cell.span.start, cell.content.start))
    Places(spans.filter(span => span.start < span.end).sortBy(_.start))

  /** The text of `lines`, which are those of `nodes`, with an end of a line for each character in
    * one of `borders` and for the blanks behind it, which MediaWiki takes from a cell, and for what
    * ends a heading.
    */
  def cut(lines: SourceLines, nodes: Vector[Node], borders: Places): String =
    val cuts = if nodes.isEmpty then Vector.empty else borders.in(nodes.head.span.start, lines.end)
    val headings = headingsIn(nodes)
    if cuts.isEmpty && headings.isEmpty then lines.text
    else
      val chars = lines.text.toCharArray
      cuts.foreach: cut =>
        val start = lines.at(cut.start)
        // One that stands in a tag is cut when that is read.
        if start < chars.length && lines.place(start) == cut.start then
          val end = lines.at(cut.end)
          val behind = chars.indexWhere(char => char != ' ' && char != '\t', end)
          (start until (if behind < 0 then chars.length else behind)).foreach(chars(_) = '\n')
      headings.foreach: heading =>
        val end = lines.beforeBlanks(0, lines.at(heading.span.end))
        val start = (end - heading.level).max(0)
        (start until end).filter(chars(_) == '=').foreach(chars(_) = '\n')
      String(chars)

  /** The headings whose lines [[SourceLines.flat]] gives. No depth takes stack. */
  private def headingsIn(nodes: Vector[Node]): Vector[Node.Heading] =
    val found = Vector.newBuilder[Node.Heading]
    val left = mutable.Stack(nodes)
    while left.nonEmpty do
      left
        .pop()
        .foreach:
          case heading: Node.Heading =>
            found += heading
            left.push(heading.children): Unit
          case _ => ()
    found.result()
