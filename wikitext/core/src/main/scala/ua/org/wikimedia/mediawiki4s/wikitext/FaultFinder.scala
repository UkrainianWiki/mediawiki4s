package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.collection.mutable

import FaultFinder.*
import TagMarks.CommentEnd

/** Finds what is broken in a page by the tree that the parser made: what never closed is text
  * there. The links are still text in that tree, so a page whose links nobody asks for is read
  * once.
  *
  * It goes over the tree once and over each text once, and remembers only the texts that may have
  * something: this has to cost little beside the reading, as most pages are sound.
  */
private final class FaultFinder(page: Document):

  private val source = page.source
  private val chars = source.toCharArray
  private val brackets = BracketFaults(source, page.syntax)

  /** The lists of siblings that are still to be looked at. */
  private val waiting = mutable.Stack.empty[Row]

  private val marked = Vector.newBuilder[Span]
  private val extensions = Vector.newBuilder[Node.Extension]
  private val comments = Vector.newBuilder[Span]
  private val unpaired = Vector.newBuilder[Unpaired]

  private def find(): Vector[Fault] =
    waiting.push(Row(page.nodesWithoutLinks, None)): Unit
    while waiting.nonEmpty do
      val row = waiting.pop()
      look(row.nodes, row.within)
    val ofTexts = unpaired.result()
    val tags = TagFaults(
      page,
      marked.result().distinct.sortBy(_.start),
      extensions.result(),
      ofTexts.filter(_.endsCall).flatMap(_.within)
    )
    // A tag that took the end of another cuts the calls where it begins and ends, so the brackets
    // in it tell nothing until it is mended.
    val ofBrackets = ofTexts.filterNot(_.within.exists(tags.isUnclosed))
    val found = tags.faults ++
      CommentFaults.in(source, comments.result()) ++ ofBrackets.flatMap(_.faults) ++
      DoubledParameterFaults.in(page)
    found.sortBy(_.span.start)

  private def look(nodes: Vector[Node], within: Option[Node.Extension]): Unit =
    val open = nodes.foldLeft(brackets.none):
      case (open, Node.Text(span))     => read(span, span.start, open)
      case (open, call: Node.Template) => afterCall(call, open.released)
      case (open, node)                =>
        enter(node)
        open
    keep(open.faults, within)

  private def afterCall(call: Node.Template, open: brackets.Open): brackets.Open =
    if endsLink(call, open) then readAsText(call, open)
    else
      enter(call)
      open

  /** Whether the name of `call` has the end of a link that is `open`. No page can have such a name,
    * so MediaWiki shows the call as text, which the link ends in.
    */
  private def endsLink(call: Node.Template, open: brackets.Open): Boolean =
    open.hasLink && TemplateNames.isText(call.name) &&
      page.text(call.name.span).contains("]]") && page.calledBy(call) == CalledName.Impossible

  private def readAsText(call: Node.Template, open: brackets.Open): brackets.Open =
    call.arguments.foreach(await)
    call.name.nodes.foldLeft(open.withCallAsText(call.span)):
      case (open, Node.Text(span)) => read(span, span.start, open)
      case (open, _)               => open

  private def keep(faults: Vector[Fault], within: Option[Node.Extension]): Unit =
    if faults.nonEmpty then unpaired += Unpaired(faults, within)

  /** Reads the rest of the text in `span` from `from` on. */
  @tailrec
  private def read(span: Span, from: Int, open: brackets.Open): brackets.Open =
    val at = nextMark(from, span.end)
    if at >= span.end then open
    else
      chars(at) match
        case '<' | '>' =>
          if isOfTag(at) then marked += span
          read(span, at + 1, open)
        case bracket =>
          val until = runEnd(bracket, at, span.end)
          val closing =
            if bracket == '[' && until - at == Pair then pairEnd(until, span.end) else -1
          // Nearly every link: what is open before it is open behind it.
          if closing >= 0 then read(span, closing, open)
          else read(span, until, brackets.after(open, bracket, Span(at, until)))

  /** The end of the two `]` that are the next mark behind a `[[`, or -1 when another one is. */
  private def pairEnd(from: Int, end: Int): Int =
    val at = nextMark(from, end)
    if at < end && chars(at) == ']' && runEnd(']', at, end) - at == Pair then at + Pair else -1

  private def nextMark(at: Int, end: Int): Int = markIn(chars, Marks, at, end)

  @tailrec
  private def runEnd(bracket: Char, at: Int, end: Int): Int =
    if at < end && chars(at) == bracket then runEnd(bracket, at + 1, end) else at

  /** Whether the `<` at `at` begins a tag of an extension, or the `>` there ends a comment. */
  private def isOfTag(at: Int): Boolean =
    if chars(at) == '>' then source.startsWith(CommentEnd, at + 1 - CommentEnd.length)
    else
      val behind = at + 1
      val name = if source.startsWith("/", behind) then behind + 1 else behind
      page.syntax.words.extensionTags(Stretch.lowerCase(source.substring(name, nameEnd(name))))

  @tailrec
  private def nameEnd(at: Int): Int =
    if at < chars.length && !EndsName.contains(chars(at)) then nameEnd(at + 1) else at

  private def enter(node: Node): Unit = node match
    case Node.Template(_, name, arguments) => await(name, arguments)
    case Node.Parameter(_, name, defaults) => await(name, defaults)
    case Node.Heading(_, _, _, children)   => await(children, None)
    case Node.Comment(span)                => comments += span
    case tag: Node.Extension               =>
      extensions += tag
      await(tag.children, Some(tag))
    case _ => ()

  /** Each name and value is a list of its own. */
  private def await(name: Part, arguments: Vector[Argument]): Unit =
    await(name.nodes, None)
    arguments.foreach(await)

  private def await(argument: Argument): Unit =
    argument.name.foreach(part => await(part.nodes, None))
    await(argument.value.nodes, None)

  private def await(nodes: Vector[Node], within: Option[Node.Extension]): Unit =
    if nodes.sizeIs == 1 then
      nodes.head match
        // Nearly every name and value is one text, which needs no place in the queue.
        case Node.Text(span) => keep(read(span, span.start, brackets.none).faults, within)
        case _               => waiting.push(Row(nodes, within)): Unit
    else if nodes.nonEmpty then waiting.push(Row(nodes, within)): Unit

private[wikitext] object FaultFinder:

  /** The faults of `page`, in the order of the text. */
  def in(page: Document): Vector[Fault] = FaultFinder(page).find()

  /** A list of siblings, `within` a tag when it is the content of one. */
  private final case class Row(nodes: Vector[Node], within: Option[Node.Extension])

  private final case class Unpaired(faults: Vector[Fault], within: Option[Node.Extension]):

    def endsCall: Boolean = faults.exists(_.kind == FaultKind.StrayEnd(PairedMark.Call))

  /** By the character: whether anything that may be broken has it. */
  private val Marks: Array[Boolean] =
    (0 to '}').map(char => "{}[]<>".indexOf(char) >= 0).toArray

  /** The first of `marks` in `chars` from `at` on, or `end`. Most of the work is here, so it reads
    * no field for each character.
    */
  @tailrec
  private def markIn(chars: Array[Char], marks: Array[Boolean], at: Int, end: Int): Int =
    if at >= end then end
    else
      val char = chars(at)
      if char < marks.length && marks(char) then at else markIn(chars, marks, at + 1, end)

  /** So many brackets a link has at each end. */
  private val Pair = 2

  /** What no name of a tag has. */
  private val EndsName = " \t\n\r\f\u000b/<>"
