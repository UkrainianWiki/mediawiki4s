package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.collection.mutable

import SourceLines.*

/** The text of `nodes`, which stand one after another in `source`, as MediaWiki has it when it
  * looks for tables and lists, line by line. By then comments and ignored marks are gone. A call, a
  * parameter and an extension's tag are one character each, so none is cut and no end of a line in
  * them counts; `{{!}}` is the `|` that it gives, and what stands in an HTML tag is hidden.
  *
  * A position is one in [[text]]; [[span]] and [[place]] turn it into one of the source.
  */
private[wikitext] final class SourceLines(source: String, nodes: Vector[Node], syntax: WikiSyntax):

  private val hasBars = syntax.variableId(Bar).isDefined
  private val siblings = Siblings(source, flat(nodes), isBar)

  /** Where the nodes end in the source. */
  val end: Int = nodes.lastOption.fold(0)(_.span.end)

  val text: String = withoutTags(siblings.text)

  private def isBar(node: Node): Boolean = node match
    case Node.Template(_, Part(_, Vector(Node.Text(name))), Vector()) =>
      hasBars && Blanks.trimmed(name.in(source)) == Bar
    case _ => false

  /** Where in the source the character at `at` stands; behind the last one, where the nodes end. */
  def place(at: Int): Int = if at < text.length then siblings.place(at) else end

  /** Where what stands behind the character at `at` begins. */
  def after(at: Int): Int = siblings.after(at)

  /** The source from behind the character before `from` until the one at `until`, so with the
    * comments at both ends.
    */
  def between(from: Int, until: Int): Span = Span(after(from - 1), place(until))

  /** The source from the character at `from` until that at `until`. */
  def span(from: Int, until: Int): Span = Span(place(from), place(until))

  /** The same without the blanks at its ends; it begins behind the character before `from`. */
  def trimmed(from: Int, until: Int): Span =
    val start = afterBlanks(from, until)
    if start == until then
      val nowhere = after(from - 1)
      Span(nowhere, nowhere)
    else Span(place(start), after(beforeBlanks(start, until) - 1))

  @tailrec def afterBlanks(from: Int, until: Int): Int =
    if from < until && Blanks.isBlank(text.charAt(from)) then afterBlanks(from + 1, until) else from

  @tailrec def beforeBlanks(from: Int, until: Int): Int =
    if until > from && Blanks.isBlank(text.charAt(until - 1)) then beforeBlanks(from, until - 1)
    else until

  /** Whether from `from` until `until` there are calls and parameters, and nothing else but blanks.
    */
  def isOfCalls(from: Int, until: Int): Boolean =
    val shown = (from until until).filterNot(at => Blanks.isBlank(text.charAt(at)))
    shown.nonEmpty && shown.forall(at => isCall(at))

  private def isCall(at: Int): Boolean =
    text.charAt(at) == Siblings.Unknown && (siblings.nodeAt(at) match
      case _: (Node.Template | Node.Parameter) => true
      case _                                   => false)

  /** Gives `read` each line, from its first character until its end. */
  def foreach(read: (Int, Int) => Unit): Unit =
    @tailrec def from(at: Int): Unit =
      val end = text.indexOf('\n', at)
      read(at, if end < 0 then text.length else end)
      if end >= 0 then from(end + 1)
    from(0)

private[wikitext] object SourceLines:

  /** The name of the variable that gives a `|`. */
  private val Bar = "!"

  /** `nodes` with those of a heading's line in the place of the heading. No depth takes stack. */
  def flat(nodes: Vector[Node]): Vector[Node] =
    if !nodes.exists(isHeading) then nodes
    else
      val found = Vector.newBuilder[Node]
      val left = mutable.Stack(nodes.iterator)
      while left.nonEmpty do
        if !left.top.hasNext then left.pop(): Unit
        else
          left.top.next() match
            case Node.Heading(_, _, _, children) => left.push(children.iterator): Unit
            case node                            => found += node
      found.result()

  private def isHeading(node: Node): Boolean = node match
    case _: Node.Heading => true
    case _               => false

  /** `text` with marks for what its HTML tags hold: MediaWiki has written them anew by now, with
    * codes for what would cut a table and without ends of lines.
    */
  private def withoutTags(text: String): String =
    if text.indexOf('<') < 0 then text
    else
      val chars = text.toCharArray
      @tailrec def from(at: Int): Unit =
        if at >= 0 then
          if HtmlTags.beginsAt(text, at) then
            val end = text.indexOf('>', at)
            (at + 1 until end).foreach(n => chars(n) = Siblings.Marker)
            from(text.indexOf('<', end))
          else from(text.indexOf('<', at + 1))
      from(text.indexOf('<'))
      String(chars)
