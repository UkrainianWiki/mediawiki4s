package ua.org.wikimedia.mediawiki4s.wikitext

import scala.collection.mutable

import SourceLines.Tag
import TagReader.*

/** Finds the tags of HTML in `nodes`, siblings of `document`, and the end that belongs to each. It
  * goes over them once.
  */
private final class TagReader(document: Document, nodes: Vector[Node], cells: Cells):

  private val lines = SourceLines(document.source, nodes, document.syntax)

  def read(): Vector[HtmlTag] =
    val tags = lines.tags
    val ends = endsOf(tags)
    // From the last one on, so that the end of each is there.
    val made = mutable.Map.empty[Int, HtmlTag]
    tags.indices.reverse.foreach: n =>
      val tag = tags(n)
      made(n) = HtmlTag(
        lines.spanOf(tag),
        tag.name,
        tag.isEnd,
        ends.get(n).flatMap(made.get),
        if tag.isEnd then Map.empty else lines.attributesOf(tag)
      )
    tags.indices.map(made).toVector

  /** The place among `tags` of the end of each that has one, by its own. */
  private def endsOf(tags: Vector[Tag]): Map[Int, Int] =
    val found = Map.newBuilder[Int, Int]

    /** Those that are open, by their names and by the cells in which they stand. */
    val open = mutable.Map.empty[(String, Int), mutable.Stack[Int]]
    val inCell = if tags.size > 1 then cells.around(lines, tags) else Vector.fill(tags.size)(0)
    tags
      .zip(inCell)
      .zipWithIndex
      .foreach:
        case ((tag, cell), n) if tag.isEnd =>
          open
            .get((tag.name, cell))
            .filter(_.nonEmpty)
            .foreach: same =>
              val begin = same.pop()
              found += begin -> n
              // What needs no end and began in between has none.
              Ending.flatMap(name => open.get((name, cell))).foreach(_.popWhile(_ > begin))
        case ((tag, cell), n) =>
          if !Empty(tag.name) && !(EmptyWhenClosed(tag.name) && lines.isClosed(tag)) then
            open.getOrElseUpdate((tag.name, cell), mutable.Stack.empty).push(n): Unit
    found.result()

private[wikitext] object TagReader:

  /** The tags of `document` at any depth, in the order of the text. They are read before the links,
    * as MediaWiki does, so one may hold the brackets of a link.
    */
  def read(document: Document): Vector[HtmlTag] =
    if document.source.indexOf('<') < 0 then Vector.empty
    else
      val cells = Cells(document)
      val found = Vector.newBuilder[HtmlTag]
      val left = mutable.Stack(document.nodesWithoutLinks)
      while left.nonEmpty do
        val nodes = SourceLines.flat(left.pop())
        if nodes.exists(hasAngle(document.source, _)) then
          found ++= TagReader(document, nodes, cells).read()
        nodes.foreach(node => left.pushAll(SiblingRows.inside(document, node)): Unit)
      found.result().sortBy(_.span.start)

  private def hasAngle(source: String, node: Node): Boolean = node match
    case Node.Text(span) => source.indexOf('<', span.start, span.end) >= 0
    case _               => false

  /** Elements that have no end, and those that have none when they are written as `<li/>`. */
  private val Empty = Set("br", "hr", "wbr")
  private val EmptyWhenClosed = Set("li", "dt", "dd")

  /** Elements whose end may be left out. */
  private val Ending = Vector("li", "dt", "dd", "p", "tr", "td", "th", "rb", "rp", "rt", "rtc")

  /** The cells and captions of the tables of `document`, which are read when they are needed. */
  final class Cells(document: Document):

    private lazy val contents: Vector[Span] = document.tables
      .flatMap(table => table.caption.toVector ++ table.rows.flatMap(_.cells))
      .map(_.content)
      .filter(span => span.start < span.end)
      .sortBy(span => (span.start, -span.end))
    private lazy val starts = contents.map(_.start).toArray

    /** A number for the innermost cell of `lines` around each of `tags`, 0 for none. */
    def around(lines: SourceLines, tags: Vector[Tag]): Vector[Int] =
      val open = mutable.Stack.empty[Span]
      val first = NodeRow.lastUpTo(starts, lines.place(0) - 1) + 1
      val coming = contents.iterator.drop(first).buffered
      tags.map: tag =>
        val place = lines.place(tag.start)
        while coming.headOption.exists(_.start <= place) do open.push(coming.next()): Unit
        open.popWhile(_.end <= place): Unit
        open.headOption.fold(0)(_.start)
