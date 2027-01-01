package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.matching.Regex
import scala.util.matching.Regex.Match

import Words.*

/** Writes what a reader sees of siblings of `document`, in one line.
  *
  * The nodes give one text first, in which what is shown as it is stands under a number: a call, or
  * what `<nowiki>` holds. The marks are taken out of that text, and then the kept pieces put back.
  *
  * @param seam
  *   what is written where a mark, a tag, a link's end or something that is not shown was
  * @param without
  *   what is left out, a comment for each among the nodes
  */
private final class Words(document: Document, seam: String, without: Vector[Span]):

  import document.{source, syntax}

  private val isBar = SourceLines.isBar(source, syntax)
  private val left = without.toSet
  private val kept = mutable.ArrayBuffer.empty[String]

  private def of(nodes: Vector[Node]): String =
    val written = marked(LinkReader.read(source, nodes, syntax))
    val seen = withoutQuotes(withoutTags(withoutAddresses(withoutLineMarks(written)), seam), seam)
    val all = betweenKept(seen)(CharacterReferences.decoded): one =>
      kept.lift(one.group(1).toInt).getOrElse("")
    Blank.replaceAllIn(all, " ").trim

  private def keep(text: String): String =
    kept += text
    s"$Mark${kept.size - 1}$Mark"

  // Nodes

  /** Only the tags that hold wikitext nest here, and none holds itself. */
  private def marked(nodes: Vector[Node]): String = nodes.map(marked).mkString

  private def marked(node: Node): String = node match
    case Node.Text(span) =>
      val text = span.in(source)
      if text.contains(Mark) then text.split(Mark.toString, -1).mkString(keep(Mark.toString))
      else text
    case Node.Comment(span) if left(span)          => " "
    case _: (Node.Comment | Node.Ignored)          => ""
    case call: Node.Template if isBar(call)        => "|"
    case Node.Template(span, _, _)                 => keep(textOf(span, node))
    case Node.Parameter(span, _, _)                => keep(textOf(span, node))
    case Node.Heading(_, _, _, children)           => marked(SourceLines.flat(children))
    case link: Node.Link                           => ofLink(link)
    case Node.Extension(_, tag, content, children) =>
      if Shown(tag) then seamed(marked(LinkReader.read(source, children, syntax)))
      else if Plain(tag) then
        seamed(keep(content.fold("")(span => CharacterReferences.decoded(span.in(source)))))
      else seam

  private def seamed(text: String): String = s"$seam$text$seam"

  private def textOf(span: Span, node: Node): String = document.kept(Part(span, Vector(node)))

  private def ofLink(link: Node.Link): String =
    val target = Siblings(source, link.target.nodes).text
    if isFile(target) then seamed(keep("")) // so that the label of an address is not empty
    else if isCategory(target) then seam
    else
      link.parts.headOption match
        case Some(label) => seamed(marked(label.nodes))
        case None        =>
          // A call in it stays; the `:` before a file or a category is no part of its name.
          val name = marked(link.target.nodes)
          // What its codes give is text: `%27%27` makes nothing italic.
          seamed(
            betweenKept(name.dropWhile(_ == ' ').stripPrefix(":"))(text =>
              keep(CharacterReferences.decoded(Escapes.percentDecoded(text)))
            )(_.matched)
          )

  private def isFile(target: String): Boolean =
    LinkTarget.of(target, syntax).contains(LinkTarget.File)

  /** Whether a link to `target` puts the page into a category and shows nothing. */
  private def isCategory(target: String): Boolean =
    LinkTarget.category(target.replace(Siblings.Unknown, 'x'), syntax.titles).isDefined

  // Marks

  /** `[https://example.org label]` as the label, or the address without one. */
  private def withoutAddresses(text: String): String =
    val out = StringBuilder()

    /** `close` is the first `]` or end of a line that was found from a place before `at`. */
    @tailrec def from(at: Int, close: Int): Unit =
      val open = text.indexOf('[', at)
      if open < 0 then out ++= text.substring(at)
      else
        out ++= text.substring(at, open)
        val found = if close > open then close else text.indexWhere(isEnd, open)
        val end = if found < 0 then text.length else found
        val start = open + 1
        val address = text.indexWhere(isNeverInAddress, start) match
          case after if after < 0 => after
          case after              => start + AddressRules.bracketEnd(text.substring(start, after))
        if !text.startsWith("]", end) || !syntax.protocols.exists(one =>
            text.regionMatches(true, start, one, 0, one.length) && address > start + one.length
          )
        then
          out += '['
          from(start, end)
        else
          val label = text.substring(address, end)
          out ++= seamed(
            if label.isBlank then text.substring(start, address) else label.stripLeading
          )
          from(end + 1, end)

    if text.contains('[') then
      from(0, -1)
      out.result()
    else text

private[wikitext] object Words:

  /** What a reader sees of `nodes`, siblings of `document` with their links as text, and with a
    * comment in the place of each of `without`.
    */
  def of(document: Document, nodes: Vector[Node], without: Vector[Span]): String =
    Words(document, "", without).of(nodes)

  /** Whether [[of]] gives a text that stands in the source in one piece, with marks, tags and what
    * is not shown around it only: of `10<sup>6</sup>` it gives `106`, which the page does not say.
    */
  def isTogether(document: Document, nodes: Vector[Node], without: Vector[Span]): Boolean =
    val parted =
      Words(document, Seam.toString, without).of(nodes).split(Seam).map(_.trim).filter(_.nonEmpty)
    parted.sameElements(Array(of(document, nodes, without)))

  /** No page shows this character, and in a number it is none. */
  private val Seam = Siblings.Marker

  /** Stands before and after the number of a piece that is kept. */
  private val Mark = Siblings.Unknown
  private val Kept = s"$Mark([0-9]{1,9})$Mark".r

  /** `text` with its kept pieces as `piece` gives them and what stands between them as `read` does:
    * a code in it may give the mark of a kept piece.
    */
  private def betweenKept(text: String)(read: String => String)(piece: Match => String): String =
    val found = Kept.findAllMatchIn(text).toVector
    val between = (0 +: found.map(_.end)).zip(found.map(_.start) :+ text.length)
    val texts = between.map((from, until) => read(text.substring(from, until)))
    texts.zipAll(found.map(piece), "", "").map(_ + _).mkString

  private val Blank = """[\s\u00a0]++""".r

  /** Tags whose content the page shows, of those that hold wikitext and of the others. */
  private val Shown = Set("poem")
  private val Plain = Set("nowiki", "pre", "syntaxhighlight", "source", "math", "chem", "ce")

  private def isEnd(char: Char): Boolean = char == ']' || char == '\n'

  private val SpaceSeparator = Character.SPACE_SEPARATOR.toInt

  /** The marks that [[AddressRules.NotInside]] has beside these stand here for something else: what
    * is kept, and the seams.
    */
  private def isNeverInAddress(char: Char): Boolean =
    char <= ' ' || "[]<>\"".indexOf(char) >= 0 || Character.getType(char) == SpaceSeparator

  /** The lines after the first without the marks of lists, rules and headings: the first is no line
    * of its own in the page's HTML.
    */
  private def withoutLineMarks(text: String): String =
    if text.contains('\n') then
      val lines = text.split("\n", -1).toVector
      (lines.take(1) ++ lines.drop(1).map(withoutMarks)).mkString("\n")
    else text

  private def withoutMarks(line: String): String =
    if line.startsWith("=") then
      val end = line.stripTrailing
      val opening = end.segmentLength(_ == '=')
      val closing = end.length - 1 - end.lastIndexWhere(_ != '=')
      val level = opening.min(closing).min(MostLevels)
      if opening == end.length then line else end.substring(level, end.length - level)
    else if line.startsWith(Rule) then line.dropWhile(_ == '-')
    else line.dropWhile(ListMarks.contains(_))

  private val MostLevels = 6
  private val Rule = "----"
  private val ListMarks = "*#:;"

  /** `text` without the tags of HTML, a blank for those where a line or a block ends. */
  private def withoutTags(text: String, seam: String): String =
    val out = StringBuilder()
    @tailrec def from(at: Int): Unit =
      val open = text.indexOf('<', at)
      if open < 0 then out ++= text.substring(at)
      else
        out ++= text.substring(at, open)
        if HtmlTags.beginsAt(text, open) then
          val end = text.indexOf('>', open)
          val tag = text.substring(open + 1, end).stripPrefix("/")
          if Parting(Stretch.lowerCase(tag.takeWhile(_.isLetterOrDigit))) then out += ' '
          else out ++= seam
          from(end + 1)
        else
          out += '<'
          from(open + 1)
    if text.contains('<') then
      from(0)
      out.result()
    else text

  private val Parting: Set[String] =
    """blockquote br caption center dd div dl dt h1 h2 h3 h4 h5 h6 hr li ol p pre table td th tr
      |ul""".stripMargin.split("\\s+").toSet

  /** Two `'` begin or end italic text, three bold text and five both; what is more is text. */
  private def withoutQuotes(text: String, seam: String): String =
    if text.contains("''") then
      Quotes.replaceAllIn(text, found => "'".repeat(shownOf(found.matched.length)) + seam)
    else text

  /** How many of so many `'` are text: the first ones. */
  def shownOf(quotes: Int): Int =
    if quotes == BoldWithOne then 1 else (quotes - BoldAndItalic).max(0)

  val Quotes: Regex = "'{2,}+".r
  private val BoldWithOne = 4
  private val BoldAndItalic = 5
