package ua.org.wikimedia.mediawiki4s.wikitext

import scala.collection.mutable

import EmphasisReader.*
import Quotes.Mark

/** Makes bold and italic texts of the marks of one line. Places are those of the text of `lines`.
  */
private final class EmphasisReader(lines: SourceLines):

  private val found = Vector.newBuilder[Emphasis]

  // scalafix:off DisableSyntax.var
  private var italic = Option.empty[Opened]
  private var bold = Option.empty[Opened]

  /** Five apostrophes of which it is not known yet which begins first. */
  private var both = Option.empty[Opened]
  // scalafix:on DisableSyntax.var

  /** Those of the line that ends at `end`. */
  def read(marks: Vector[Mark], end: Int): Vector[Emphasis] =
    marks.foreach: mark =>
      if mark.isBold && mark.isItalic then atBoth(mark)
      else
        settle(isBoldFirst = mark.isItalic)
        if mark.isBold then atBold(mark.start, mark.end) else atItalic(mark.start, mark.end)
    both.foreach(add(_, end, end, isBold = true, isItalic = true))
    bold.foreach(add(_, end, end, isBold = true, isItalic = false))
    italic.foreach(add(_, end, end, isBold = false, isItalic = true))
    found.result()

  /** The one that begins first is that which ends last. */
  private def settle(isBoldFirst: Boolean): Unit =
    both.foreach: opened =>
      val second = opened.start + (if isBoldFirst then Bold else Italic)
      val (first, inner) = (Opened(opened.start, second), Opened(second, opened.content))
      bold = Some(if isBoldFirst then first else inner)
      italic = Some(if isBoldFirst then inner else first)
      both = None

  private def atBold(start: Int, end: Int): Unit =
    bold.foreach(add(_, start, end, isBold = true, isItalic = false))
    bold = if bold.isEmpty then Some(Opened(start, end)) else None

  private def atItalic(start: Int, end: Int): Unit =
    italic.foreach(add(_, start, end, isBold = false, isItalic = true))
    italic = if italic.isEmpty then Some(Opened(start, end)) else None

  private def atBoth(mark: Mark): Unit =
    both match
      case Some(opened) =>
        add(opened, mark.start, mark.end, isBold = true, isItalic = true)
        both = None
      case None if bold.isEmpty && italic.isEmpty => both = Some(Opened(mark.start, mark.end))
      case None                                   =>
        // What began last ends first, and what begins here does so behind the end.
        if bold.map(_.start).getOrElse(-1) > italic.map(_.start).getOrElse(-1) then
          atBold(mark.start, mark.start + Bold)
          atItalic(mark.start + Bold, mark.end)
        else
          atItalic(mark.start, mark.start + Italic)
          atBold(mark.start + Italic, mark.end)

  /** One whose end mark goes from `start` until `end`. */
  private def add(opened: Opened, start: Int, end: Int, isBold: Boolean, isItalic: Boolean): Unit =
    val content =
      if opened.content < start then
        // Comments before the end mark are in it, and those at the end of a line are not.
        val until = if start < end then lines.place(start) else lines.after(start - 1)
        Span(lines.after(opened.content - 1), until)
      else
        val nowhere = lines.after(opened.content - 1)
        Span(nowhere, nowhere)
    val whole = Span(lines.place(opened.start), lines.after(end - 1))
    found += Emphasis(whole, content, isBold, isItalic)

private[wikitext] object EmphasisReader:

  private val Italic = 2
  private val Bold = 3

  /** The place of a mark that begins a text, and where the text itself begins. */
  private final case class Opened(start: Int, content: Int)

  /** The bold and italic texts of `document` at any depth, in the order of the text, a wider one
    * before those in it.
    */
  def read(document: Document): Vector[Emphasis] =
    val found = Vector.newBuilder[Emphasis]
    foreachLine(document): (row, lines, marks, end) =>
      found ++= EmphasisReader(lines)
        .read(marks, end)
        .filterNot(one => row.hidden.hold(one.span))
    found.result().sortBy(one => (one.span.start, -one.span.end))

  /** Where the apostrophes that mean something stand in `document`, at any depth. */
  def marksIn(document: Document): Places =
    val found = Vector.newBuilder[Span]
    foreachLine(document): (_, lines, marks, _) =>
      found ++= marks.map(mark => Span(lines.place(mark.start), lines.after(mark.end - 1)))
    Places(found.result().sortBy(_.start))

  /** Gives `read` each line of `document` with marks: its row, the text that the places are of, the
    * marks and where the line ends.
    */
  private def foreachLine(document: Document)(
      read: (Row, SourceLines, Vector[Mark], Int) => Unit
  ): Unit =
    if document.source.indexOf('\'') >= 0 then
      // MediaWiki leaves cells in HTML in one line, whatever began their table.
      val borders = Borders.ofMarks(document.source, document.tables)
      val left = mutable.Stack(Row(document.nodes, isOneLine = false, Nowhere))
      while left.nonEmpty do
        val row = left.pop()
        val nodes = SourceLines.flat(row.nodes)
        if hasQuotes(document.source, nodes) then
          val lines = SourceLines(document.source, row.nodes, document.syntax)
          // An angle is a part of a tag by then, or a code.
          val text = Borders
            .cut(lines, row.nodes, borders)
            .replace('<', Siblings.Marker)
            .replace('>', Siblings.Marker)
          Quotes.inEachLine(if row.isOneLine then text.replace('\n', ' ') else text):
            (marks, end) => read(row, lines, marks, end)
        nodes.foreach(node => left.pushAll(inside(document, node)): Unit)

  /** Siblings. The label of a link and the caption of a file are one line; what stands in `hidden`
    * is not shown.
    */
  private final case class Row(nodes: Vector[Node], isOneLine: Boolean, hidden: Places)

  private val Nowhere = Places(Vector.empty)

  private def inside(document: Document, node: Node): Vector[Row] = node match
    case link: Node.Link if WebLinkReader.isFile(document, link) =>
      // MediaWiki reads the marks of all that a file is given before the links in it.
      Vector(Row(opened(partsOf(link)), isOneLine = true, optionsOf(document, link)))
    case link: Node.Link =>
      val target = Siblings(document.source, link.target.nodes).text
      if LinkTarget.category(target, document.syntax.titles).isDefined then Vector.empty
      else SiblingRows.inside(document, node).map(Row(_, isOneLine = true, Nowhere))
    case _ => SiblingRows.inside(document, node).map(Row(_, isOneLine = false, Nowhere))

  /** The texts of `file`, and of the files in its other texts, that the page shows without marks.
    * No depth takes stack.
    */
  private def optionsOf(document: Document, file: Node.Link): Places =
    val found = Vector.newBuilder[Span]
    val left = mutable.Stack(file)
    while left.nonEmpty do
      val link = left.pop()
      val (options, others) =
        if WebLinkReader.isFile(document, link) then
          link.parts.partition(WebLinkReader.isOption(document, _))
        else (Vector.empty, link.parts)
      found ++= options.map(_.span)
      left.pushAll(others.flatMap(_.nodes).collect { case inner: Node.Link => inner }): Unit
    Places(found.result().sortBy(_.start))

  /** What `link` has behind its target, with the `|` between. */
  private def partsOf(link: Node.Link): Vector[Node] =
    link.parts
      .zip(link.target +: link.parts)
      .flatMap((part, before) => Node.Text(Span(before.span.end, part.span.start)) +: part.nodes)

  /** `nodes` with what stands in them in the place of each link. No depth takes stack. */
  private def opened(nodes: Vector[Node]): Vector[Node] =
    val found = Vector.newBuilder[Node]
    val left = mutable.Stack(nodes.iterator)
    while left.nonEmpty do
      if !left.top.hasNext then left.pop(): Unit
      else
        left.top.next() match
          case link: Node.Link =>
            val end = link.parts.lastOption.getOrElse(link.target).span.end
            val all = Node.Text(Span(link.span.start, link.target.span.start)) +:
              (link.target.nodes ++ partsOf(link)) :+ Node.Text(Span(end, link.span.end))
            left.push(all.iterator): Unit
          case node => found += node
    found.result()

  /** Whether there are two apostrophes, which a comment may part. */
  private def hasQuotes(source: String, nodes: Vector[Node]): Boolean =
    nodes.iterator
      .collect { case Node.Text(span) => span }
      .flatMap: span =>
        Iterator
          .iterate(source.indexOf('\'', span.start, span.end))(at =>
            source.indexOf('\'', at + 1, span.end)
          )
          .takeWhile(_ >= 0)
      .take(Italic)
      .size == Italic
