package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import BracketFaults.*
import TagMarks.{CommentEnd, CommentStart}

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
  val none: Open = Open(OpenRuns(Nil, 0), OpenRuns(Nil, 0), None, Vector.empty)

  /** What is open after `run`, all the equal brackets that stand together there. */
  def after(open: Open, bracket: Char, run: Span): Open = bracket match
    case '{' if beginsTable(run) => open
    case '{'                     => open.withBraces(run)
    case '}'                     =>
      open.withoutBraces(if endsTable(run) then run.copy(start = run.start + 1) else run)
    case '[' => open.released.withSquares(Run(run, run.length))
    case ']' =>
      val (before, ends) = open.joined(Run(run, run.length))
      if source.startsWith(CommentStart, run.end) then before.copy(held = Some(ends))
      else before.withoutSquares(ends)
    case _ => open

  /** Whether nothing but comments stands between `from` and `until`. */
  @tailrec
  private def areComments(from: Int, until: Int): Boolean =
    from == until || (from < until && source.startsWith(CommentStart, from) && {
      val end = source.indexOf(CommentEnd, from + CommentStart.length)
      end >= 0 && areComments(end + CommentEnd.length, until)
    })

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

  /** Brackets that stand together, of which `left` have not met their other end. */
  final case class Run(span: Span, left: Int):

    /** Whether a single bracket closed one of the two that a link begins with. */
    def isHalf: Boolean = left < Shortest && beginsLink(span)

    def lacksEnd: Boolean = isWhole || isHalf

    /** Whether as many are left as a call or a link begins with. */
    def isWhole: Boolean = left >= Shortest

  /** Brackets that are open, the innermost first, and how many of these runs are `whole`: that is
    * asked at every call, so it is not looked for among them.
    */
  final case class OpenRuns(runs: List[Run], whole: Int):

    def and(run: Run): OpenRuns = OpenRuns(run :: runs, whole + wholeIn(run))

    /** `this` without `inner`, its first one, before the `rest`. */
    def without(inner: Run, rest: List[Run]): OpenRuns = OpenRuns(rest, whole - wholeIn(inner))

    private def wholeIn(run: Run): Int = if run.isWhole then 1 else 0

  /** The `braces` and `squares` that are open, and the faults `found`. `held` are ends of links
    * before a comment: MediaWiki leaves that out before it reads links, so those behind it may
    * belong to them.
    */
  final case class Open(
      braces: OpenRuns,
      squares: OpenRuns,
      held: Option[Run],
      found: Vector[Fault]
  ):

    def withBraces(run: Span): Open =
      val added = copy(braces = braces.and(Run(run, run.length)))
      if run.length >= Shortest then added.and(FaultKind.UnclosedCall, run) else added

    /** Whether the beginning of a link is open. What is [[held]] has to be [[released]] before. */
    def hasLink: Boolean = squares.whole > 0

    /** With the braces of the call in `span` as text, which never close and close nothing. */
    def withCallAsText(span: Span): Open =
      and(FaultKind.UnclosedCall, Span(span.start, span.start + Shortest))
        .and(FaultKind.StrayEnd(PairedMark.Call), Span(span.end - Shortest, span.end))

    /** With nothing that is [[held]]. */
    def released: Open = held.fold(this)(ends => copy(held = None).withoutSquares(ends))

    /** What is open before the ends of links `run`, and these with those that are [[held]], if only
      * comments are between them.
      */
    def joined(run: Run): (Open, Run) = held
      .filter(ends => areComments(ends.span.end, run.span.start))
      .fold((released, run)): ends =>
        (copy(held = None), Run(Span(ends.span.start, run.span.end), ends.left + run.left))

    def withSquares(run: Run): Open = copy(squares = squares.and(run))

    def withoutBraces(run: Span): Open =
      val closed = Closing(braces, run.length, Vector.empty).done
      copy(braces = closed.open).strayed(PairedMark.Call, Run(run, run.length), closed.left)

    def withoutSquares(run: Run): Open =
      val closed = Closing(squares, run.left, Vector.empty).done
      closed.halves
        .foldLeft(copy(squares = closed.open))(_.and(FaultKind.UnclosedLink, _))
        .strayed(PairedMark.Link, run, closed.left)

    def faults: Vector[Fault] =
      if held.nonEmpty then released.faults else if squares.runs.isEmpty then found else unclosed

    private def unclosed: Vector[Fault] = squares.runs
      .filter(_.lacksEnd)
      .foldLeft(this)((open, run) => open.and(FaultKind.UnclosedLink, run.span))
      .found

    /** Of `run` so many are `left` that closed nothing. One of three is one too many, but one of
      * two is a half of an end.
      */
    private def strayed(mark: PairedMark, run: Run, left: Int): Open =
      // With a comment among them they are shown from the first to the last.
      val isWhole = run.left < run.span.length || left < Shortest
      val span = if isWhole then run.span else Span(run.span.end - left, run.span.end)
      if left >= Shortest || (left > 0 && run.left == Shortest) then
        and(FaultKind.StrayEnd(mark), span)
      else this

    private def and(kind: FaultKind, span: Span): Open =
      copy(found = found :+ Fault(kind, span, Vector.empty))

  /** What is still `open` while brackets close, how many of these are `left`, and the links that
    * only single ones closed.
    */
  private case class Closing(open: OpenRuns, left: Int, halves: Vector[Span]):

    @tailrec
    final def done: Closing = open.runs match
      case inner :: rest if left > 0 =>
        // In `[[a|(0; 1] b]]` the single one belongs to the label.
        val needed = if inner.isHalf && left >= Shortest then Shortest else inner.left
        val outer = open.without(inner, rest)
        if left < needed then Closing(outer.and(inner.copy(left = inner.left - left)), 0, halves)
        else
          val found = if inner.isHalf && left < Shortest then halves :+ inner.span else halves
          Closing(outer, left - needed, found).done
      case _ => this

private[wikitext] object BracketFaults:

  /** One bracket alone means nothing. */
  private val Shortest = 2

  extension (span: Span) private def length: Int = span.end - span.start
