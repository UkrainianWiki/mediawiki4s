package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import BracketFaults.*

/** Finds the brackets of calls and links that have no other end, in the texts of one list of
  * siblings of the page `source`, whose brackets it is given one after another.
  *
  * What closes is a node already, so two braces that stand together in a text begin no call,
  * whatever follows them. A link is text here, sound or not, so its brackets are put together: an
  * end takes from the innermost ones that are open, single ones too, as the `]]` of
  * `[https://example.org a [b]]` does.
  */
private[wikitext] final class BracketFaults(source: String, syntax: WikiSyntax):

  /** What is open where a list begins. */
  val none: Open = Open(Nil, Nil, Vector.empty)

  /** What is open after `run`, all the equal brackets that stand together there. */
  def after(open: Open, bracket: Char, run: Span): Open = bracket match
    case '{' if beginsTable(run) => open
    case '{'                     => open.withBraces(run)
    case '}'                     =>
      open.withoutBraces(if endsTable(run) then run.copy(start = run.start + 1) else run)
    case '[' => open.withSquares(Run(run, run.length))
    case ']' => open.withoutSquares(run)
    case _   => open

  private def beginsTable(run: Span): Boolean =
    run.length == 1 && source.startsWith("|", run.end) && beginsLine(run.start)

  private def endsTable(run: Span): Boolean =
    run.start > 0 && source.charAt(run.start - 1) == '|' && beginsLine(run.start - 1)

  /** Whether only blanks, or the `:` that move a table in, stand before `at` in its line. */
  @tailrec
  private def beginsLine(at: Int): Boolean =
    at == 0 || (source.charAt(at - 1) match
      case '\n'             => true
      case ' ' | '\t' | ':' => beginsLine(at - 1)
      case _                => false)

  /** Whether `run` is the `[[` of a link to a page. Before an address it is a single bracket and
    * the beginning of a link to the web.
    */
  private def beginsLink(run: Span): Boolean =
    run.length == Shortest && !syntax.protocols.exists: protocol =>
      source.regionMatches(true, run.end, protocol, 0, protocol.length)

  /** Brackets that opened together, of which `left` are not closed. */
  final case class Run(span: Span, left: Int):

    /** Whether a single bracket closed one of the two that a link begins with. */
    def isHalf: Boolean = left < Shortest && beginsLink(span)

    def lacksEnd: Boolean = left >= Shortest || isHalf

  /** The `braces` and `squares` that are open, the innermost first, and the faults `found`. */
  final case class Open(
      braces: List[Run],
      squares: List[Run],
      found: Vector[Fault]
  ):

    def withBraces(run: Span): Open =
      val added = copy(braces = Run(run, run.length) :: braces)
      if run.length >= Shortest then added.and(FaultKind.UnclosedCall, run) else added

    def withSquares(run: Run): Open = copy(squares = run :: squares)

    def withoutBraces(run: Span): Open =
      val closed = Closing(braces, run.length, Vector.empty).done
      copy(braces = closed.open).strayed(PairedMark.Call, run, closed.left)

    def withoutSquares(run: Span): Open =
      val closed = Closing(squares, run.length, Vector.empty).done
      closed.halves
        .foldLeft(copy(squares = closed.open))(_.and(FaultKind.UnclosedLink, _))
        .strayed(PairedMark.Link, run, closed.left)

    def faults: Vector[Fault] = if squares.isEmpty then found else unclosed

    private def unclosed: Vector[Fault] = squares
      .filter(_.lacksEnd)
      .foldLeft(this)((open, run) => open.and(FaultKind.UnclosedLink, run.span))
      .found

    /** Of `run` so many are `left` that closed nothing. One of three is one too many, but one of
      * two is a half of an end.
      */
    private def strayed(mark: PairedMark, run: Span, left: Int): Open =
      if left >= Shortest then and(FaultKind.StrayEnd(mark), Span(run.end - left, run.end))
      else if left > 0 && run.length == Shortest then and(FaultKind.StrayEnd(mark), run)
      else this

    private def and(kind: FaultKind, span: Span): Open =
      copy(found = found :+ Fault(kind, span, Vector.empty))

  /** What is still `open` while brackets close, how many of these are `left`, and the links that
    * only single ones closed.
    */
  private case class Closing(open: List[Run], left: Int, halves: Vector[Span]):

    @tailrec
    final def done: Closing = open match
      case inner :: rest if left > 0 =>
        // In `[[a|(0; 1] b]]` the single one belongs to the label.
        val needed = if inner.isHalf && left >= Shortest then Shortest else inner.left
        if left < needed then Closing(inner.copy(left = inner.left - left) :: rest, 0, halves)
        else
          val found = if inner.isHalf && left < Shortest then halves :+ inner.span else halves
          Closing(rest, left - needed, found).done
      case _ => this

private[wikitext] object BracketFaults:

  /** One bracket alone means nothing. */
  private val Shortest = 2

  extension (span: Span) private def length: Int = span.end - span.start
