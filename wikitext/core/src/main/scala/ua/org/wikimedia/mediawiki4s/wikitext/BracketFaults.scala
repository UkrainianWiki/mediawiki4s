package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import BracketFaults.*

/** Finds the brackets of calls and links that have no other end, in the texts of one list of
  * siblings of `source`.
  *
  * What closes is a node already, so two braces that stand together in a text begin no call,
  * whatever follows them. A link is text here, sound or not, so its brackets are put together: an
  * end takes from the innermost ones that are open, single ones too, as the `]]` of
  * `[https://example.org a [b]]` does.
  */
private final class BracketFaults(source: String):

  private def read(row: Vector[Node]): Vector[Fault] =
    row
      .foldLeft(Open(Nil, Nil, Vector.empty)):
        case (open, Node.Text(span)) => readFrom(span.start, span.end, open)
        case (open, _)               => open
      .faults

  @tailrec
  private def readFrom(at: Int, end: Int, open: Open): Open =
    if at >= end then open
    else
      source.charAt(at) match
        case bracket @ ('{' | '}' | '[' | ']') =>
          val until = runEnd(bracket, at, end)
          readFrom(until, end, readRun(bracket, Span(at, until), open))
        case _ => readFrom(at + 1, end, open)

  @tailrec
  private def runEnd(bracket: Char, at: Int, end: Int): Int =
    if at < end && source.charAt(at) == bracket then runEnd(bracket, at + 1, end) else at

  /** Equal brackets that stand together. */
  private def readRun(bracket: Char, run: Span, open: Open): Open = bracket match
    case '{' if beginsTable(run) => open
    case '{'                     => open.withBraces(run)
    case '}'                     =>
      open.withoutBraces(if endsTable(run) then run.copy(start = run.start + 1) else run)
    case '[' => open.withSquares(run)
    case _   => open.withoutSquares(run)

  private def beginsTable(run: Span): Boolean =
    run.end - run.start == 1 && source.startsWith("|", run.end) && beginsLine(run.start)

  private def endsTable(run: Span): Boolean =
    run.start > 0 && source.charAt(run.start - 1) == '|' && beginsLine(run.start - 1)

  /** Whether only blanks, or the `:` that move a table in, stand before `at` in its line. */
  @tailrec
  private def beginsLine(at: Int): Boolean =
    at == 0 || (source.charAt(at - 1) match
      case '\n'             => true
      case ' ' | '\t' | ':' => beginsLine(at - 1)
      case _                => false)

private[wikitext] object BracketFaults:

  /** Those of `row`, a list of siblings of `source` with its links still text. */
  def in(source: String, row: Vector[Node]): Vector[Fault] = BracketFaults(source).read(row)

  /** One bracket alone means nothing. */
  private val Shortest = 2

  /** Brackets that opened together, of which `left` are not closed. */
  private final case class Run(span: Span, left: Int):

    /** Whether it lacks an end that a link needs. Of `[[[a]]` one is left and the link is whole,
      * while `[[a]` has only a half of its end.
      */
    def lacksEnd: Boolean = left >= Shortest || (left == 1 && span.end - span.start == Shortest)

  /** The `braces` and `squares` that are open, the innermost first, and the faults `found`. */
  private final case class Open(braces: List[Run], squares: List[Run], found: Vector[Fault]):

    def withBraces(run: Span): Open =
      val added = copy(braces = opened(run) :: braces)
      if run.end - run.start >= Shortest then added.and(FaultKind.UnclosedCall, run) else added

    def withSquares(run: Span): Open = copy(squares = opened(run) :: squares)

    def withoutBraces(run: Span): Open =
      val (still, left) = closed(braces, run.end - run.start)
      copy(braces = still).strayed(run.end, left)

    def withoutSquares(run: Span): Open =
      val (still, left) = closed(squares, run.end - run.start)
      copy(squares = still).strayed(run.end, left)

    def faults: Vector[Fault] = squares
      .filter(_.lacksEnd)
      .foldLeft(this)((open, run) => open.and(FaultKind.UnclosedLink, run.span))
      .found

    private def strayed(end: Int, left: Int): Open =
      if left >= Shortest then and(FaultKind.StrayEnd, Span(end - left, end)) else this

    private def and(kind: FaultKind, span: Span): Open =
      copy(found = found :+ Fault(kind, span, Vector.empty))

  private def opened(span: Span): Run = Run(span, span.end - span.start)

  /** What is still open when `count` brackets have closed, and how many of them closed nothing. */
  @tailrec
  private def closed(open: List[Run], count: Int): (List[Run], Int) = open match
    case inner :: rest if count >= inner.left => closed(rest, count - inner.left)
    case inner :: rest                        => (inner.copy(left = inner.left - count) :: rest, 0)
    case Nil                                  => (Nil, count)
