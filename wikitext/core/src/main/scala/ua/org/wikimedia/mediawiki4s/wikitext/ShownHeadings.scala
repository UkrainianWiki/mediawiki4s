package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

/** Finds the headings that MediaWiki shows though its preprocessor sees none, because their line
  * begins with a comment or a mark of transclusion: when these are taken out it looks for headings
  * again (`Parser::handleHeadings`). They begin no section, so they have no number.
  */
private[wikitext] object ShownHeadings:

  /** `siblings`, a list of the tree, with such lines as headings. `finish` is for the nodes of each
    * line.
    */
  def in(
      source: String,
      siblings: Vector[Node],
      finish: Vector[Node] => Vector[Node]
  ): Vector[Node] =
    val found = Vector.newBuilder[Node]

    /** `isStart` tells whether only what is taken out stands between `left` and its line's start.
      */
    @tailrec def read(left: List[Node], isStart: Boolean): Unit = left match
      case taken :: (text @ Node.Text(span)) :: after
          if isStart && isTakenOut(taken) && source.charAt(span.start) == '=' =>
        found += taken
        val (line, rest) = cut(source, text :: after)
        levelOf(source, line) match
          case 0     => read(text :: after, isStart = false)
          case level =>
            val whole = Span(span.start, line.last.span.end)
            found += Node.Heading(whole, level, None, finish(line))
            read(rest, isStart = false)
      case node :: after =>
        found += node
        read(after, if isTakenOut(node) then isStart else endsLine(source, node))
      case Nil => ()

    if siblings.exists(isTakenOut) then
      read(siblings.toList, siblings.headOption.exists(first => first.span.start == 0))
      found.result()
    else siblings

  private def isTakenOut(node: Node): Boolean = node match
    case _: (Node.Comment | Node.Ignored) => true
    case _                                => false

  private def endsLine(source: String, node: Node): Boolean = node match
    case Node.Text(span) => source.charAt(span.end - 1) == '\n'
    case _               => false

  /** The nodes of the line with which `nodes` begin, and those after it. */
  private def cut(source: String, nodes: List[Node]): (Vector[Node], List[Node]) =
    def lineEnd(node: Node): Int = node match
      case Node.Text(span) => span.in(source).indexOf('\n')
      case _               => -1
    val (line, rest) = nodes.span(lineEnd(_) < 0)
    rest match
      case last :: after =>
        val end = last.span.start + lineEnd(last)
        val before = Option.when(end > last.span.start)(Node.Text(Span(last.span.start, end)))
        (line.toVector ++ before, Node.Text(Span(end, last.span.end)) :: after)
      case Nil => (line.toVector, Nil)

  /** The smaller number of `=` at the two ends of `line`, 0 when it is no heading. */
  private def levelOf(source: String, line: Vector[Node]): Int =
    val text = Blanks.trimmed(
      line
        .filterNot(isTakenOut)
        .map {
          case Node.Text(span) => span.in(source)
          case _               => Other
        }
        .mkString
    )
    val most = TreeReader.MostLevels.min((text.length - 1) / TreeReader.LineEnds)
    most.min(text.segmentLength(_ == '=')).min(text.reverseIterator.takeWhile(_ == '=').size)

  /** Stands for a call or a tag in a line. */
  private val Other = "x"
