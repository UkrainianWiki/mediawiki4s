package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.collection.mutable

import WebLinkReader.*

/** Finds the links to the web in the text of `nodes`, siblings of `document` with their links read,
  * as `Parser::handleExternalLinks` and `Parser::handleMagicLinks` of MediaWiki 1.47 do. It goes
  * over the text once.
  *
  * @param borders
  *   what ends a link in a table
  */
private final class WebLinkReader(document: Document, nodes: Vector[Node], borders: Places):

  private val lines = SourceLines(document.source, nodes, document.syntax)
  private lazy val source = CellSource(document, SourceLines.flat(nodes))

  /** The text of the lines with a mark for each `''`, and an end of a line for what ends a link in
    * a table and in a heading.
    */
  private val text: String =
    val cut = Borders.cut(lines, nodes, borders)
    if !cut.contains("''") then cut
    else
      val chars = cut.toCharArray
      val words = WordsOfAddresses(cut)
      Words.Quotes
        .findAllMatchIn(cut)
        .foreach: run =>
          val length = run.end - run.start
          val marked =
            // What these mean the whole line tells, and it takes reading it. No other address ends.
            if MaybeShifted(length) && words.hasAddress(run.start) then isMark
            else (at: Int) => at >= run.start + Words.shownOf(length)
          (run.start until run.end).filter(marked).foreach(chars(_) = Siblings.Marker)
      String(chars)

  /** Whether the apostrophe at `at` is one of a mark. */
  private def isMark(at: Int): Boolean =
    val place = lines.place(at)
    document.marks.hold(Span(place, place + 1))

  def read(): Vector[WebLink] =
    val found = Vector.newBuilder[WebLink]
    val opening = document.syntax.webAddresses.matcher(text)

    /** `close` is the first end of a label that was found from a place before `at`. */
    @tailrec def from(at: Int, close: Int): Unit =
      if opening.find(at) then
        val start = opening.start
        if text.charAt(start) == '[' then
          val behind = text.indexWhere(!isSpace(_), opening.end) match
            case none if none < 0 => text.length
            case place            => place
          val end = if close >= behind then close else endOfLabel(behind)
          if end < text.length && text.charAt(end) == ']' then
            found += inBrackets(start, opening.end, behind, end)
            from(end + 1, end)
          else from(start + 1, end)
        else
          val length = AddressRules.freeEnd(opening.group)
          if goesOnWithLink(start) then from(start + 1, close)
          else
            if length > opening.end(Protocol) - start then
              val address = lines.span(start, start + length)
              val whole = Span(address.start, lines.after(start + length - 1))
              found += WebLink(source, whole, whole, None)
            from(behindAngles(opening.end), close)
    from(0, -1)
    found.result()

  /** `behind` is where the blanks after the address end. */
  private def inBrackets(start: Int, addressEnd: Int, behind: Int, end: Int): WebLink =
    val address = start + 1
    val length = AddressRules.bracketEnd(text.substring(address, addressEnd))
    val isWhole = address + length == addressEnd
    val label = lines.trimmed(if isWhole then behind else address + length, end)
    WebLink(
      source,
      Span(lines.place(start), lines.after(end)),
      Span(lines.place(address), lines.after(address + length - 1)),
      Option.when(label.start < label.end)(label)
    )

  /** Behind what MediaWiki has in the same address as the text before `at`, and then cuts off: an
    * angle that is no tag is a code by then, and what follows it goes on with the address.
    */
  @tailrec private def behindAngles(at: Int): Int =
    val isTag = at < text.length && (text.charAt(at) match
      case '<' => at + 1 < text.length && text.charAt(at + 1) == Siblings.Marker
      case _   => text.charAt(at - 1) == Siblings.Marker)
    val angle = AfterAngle.matcher(text).region(at, text.length)
    if isTag || !angle.lookingAt() then at else behindAngles(angle.end)

  private def endOfLabel(from: Int): Int =
    text.indexWhere(endsLabel, from) match
      case none if none < 0 => text.length
      case end              => end

  /** Whether the letters at `at` belong to a link to a page before them: `[[a]]s`. A file and a
    * category take none.
    */
  private def goesOnWithLink(at: Int): Boolean =
    at > 0 && lines
      .linkAt(at - 1)
      .exists: link =>
        !isFile(document, link) &&
          LinkTarget.category(targetOf(document, link), document.syntax.titles).isEmpty

private[wikitext] object WebLinkReader:

  /** So many apostrophes may have one more that is text than their number tells. */
  private val MaybeShifted = Set(3, 4)

  /** Tells of places in `text`, each behind the one before, whether an address may reach there. */
  private final class WordsOfAddresses(text: String):

    // scalafix:off DisableSyntax.var
    private var at = 0
    private var isIn = false
    // scalafix:on DisableSyntax.var

    def hasAddress(until: Int): Boolean =
      while at < until do
        val char = text.charAt(at)
        if char <= ' ' then isIn = false
        else if char == ':' || char == '/' then isIn = true
        at += 1
      isIn

  private val Nowhere = Places(Vector.empty)

  /** Siblings whose links are to be read, but for those within `wider` ones. In a label the text
    * makes no link, and only the footnotes and other tags in it are read.
    */
  private final case class Row(nodes: Vector[Node], wider: Places, isLabel: Boolean)

  /** The group of [[pattern]] that is the protocol of a bare address. */
  private val Protocol = 1

  /** Finds the beginning of a link in brackets with its address, or an address by itself. */
  def pattern(protocols: Vector[String]): Pattern =
    val named = protocols.filterNot(_ == "//")
    Pattern.compile(
      s"\\[(?i:${AnyOf(protocols)})${AddressRules.Rest}|" +
        s"(?i:${AnyOf.startOf(named)})(?<![\\p{L}\\p{N}_])((?i:${AnyOf(named)}))${AddressRules.Rest}"
    )

  private val AfterAngle = Pattern.compile(s"[<>][^${AddressRules.NotInside}]*+")

  /** A blank of Unicode, which stands between an address and its label. */
  private def isSpace(char: Char): Boolean =
    Character.getType(char) == Character.SPACE_SEPARATOR.toInt

  private def endsLabel(char: Char): Boolean =
    char == ']' || char == '\ufffd' || (char < ' ' && char != '\t')

  /** The links to the web of `document` at any depth, in the order of the text. */
  def read(document: Document): Vector[WebLink] =
    if !mayHaveLinks(document.source.indexOf(_) >= 0) then Vector.empty
    else
      val borders = Borders.of(document.tables)
      val found = Vector.newBuilder[WebLink]
      val left = mutable.Stack(Row(document.nodes, Nowhere, isLabel = false))
      while left.nonEmpty do
        val row = left.pop()
        val nodes = SourceLines.flat(row.nodes)
        if !row.isLabel && mayHaveLinks(isIn(document, nodes)) then
          found ++= WebLinkReader(document, row.nodes, borders)
            .read()
            .filterNot(link => row.wider.hold(link.span))
        nodes.foreach:
          case link: Node.Link if !row.isLabel && isFile(document, link) =>
            val (options, captions) = link.parts.partition(isOption(document, _))
            val wide = acrossParts(document, link, Places(options.map(_.span)), borders)
            found ++= wide
            val places = Places(wide.map(_.span))
            left.pushAll(captions.map(part => Row(part.nodes, places, isLabel = false)))
            left.pushAll(options.map(part => Row(part.nodes, Nowhere, isLabel = true))): Unit
          case node => left.pushAll(inside(document, node, row.isLabel)): Unit
      found.result().sortBy(_.span.start)

  /** Whether a text that `has` some characters has what each link has: the `:` of a protocol, or
    * the bracket and the `/` of an address without one. Most values of calls have neither, and need
    * no reading.
    */
  private def mayHaveLinks(has: Char => Boolean): Boolean =
    has(':') || (has('[') && has('/'))

  private def isIn(document: Document, nodes: Vector[Node])(char: Char): Boolean = nodes.exists:
    case Node.Text(span) => document.source.indexOf(char, span.start, span.end) >= 0
    case _               => false

  /** The lists of nodes in `node` whose text the page may show; `inLabel` tells where it stands. */
  private def inside(document: Document, node: Node, inLabel: Boolean): Vector[Row] =
    val isLabel = node match
      case _: Node.Extension => false
      case _: Node.Link      => true
      case _                 => inLabel
    SiblingRows.inside(document, node).map(Row(_, Nowhere, isLabel))

  /** The links in brackets of the whole text of `file` that begin in none of its `options`:
    * MediaWiki reads them before it parts the text at each `|`, and bare addresses later.
    */
  private def acrossParts(
      document: Document,
      file: Node.Link,
      options: Places,
      borders: Places
  ): Vector[WebLink] =
    val pairs = file.parts.zip(file.parts.drop(1))
    val hasBracket = pairs.nonEmpty && file.parts.exists(_.nodes.exists:
      case Node.Text(span) => span.in(document.source).contains('[')
      case _               => false)
    if !hasBracket then Vector.empty
    else
      val nodes = file.parts.head.nodes ++ pairs.flatMap: (part, next) =>
        Node.Text(Span(part.span.end, next.span.start)) +: next.nodes
      WebLinkReader(document, nodes, borders)
        .read()
        .filterNot(link => link.isBare || options.hold(Span(link.span.start, link.span.start)))

  def isFile(document: Document, link: Node.Link): Boolean =
    LinkTarget.of(targetOf(document, link), document.syntax).contains(LinkTarget.File)

  private def targetOf(document: Document, link: Node.Link): String =
    Siblings(document.source, link.target.nodes).text

  /** Whether `part` of a file tells where its picture leads to or what stands for it. */
  def isOption(document: Document, part: Part): Boolean =
    val text = Blanks.trimmed(Siblings(document.source, part.nodes).text)
    Options.exists: (id, word) =>
      text.startsWith(word) || document.syntax.insideWord(id, text).isDefined

  private val Options = Map("img_link" -> "link=", "img_alt" -> "alt=")
