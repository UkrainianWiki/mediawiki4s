package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.util.matching.Regex

/** Finds what the calls in a text are of by their braces alone, those included that do not end in
  * it. Braces close as in MediaWiki's preprocessor: the innermost first, three at once when there
  * are as many on both sides, which makes a parameter, `{{{a}}}`, and no call.
  */
private[wikitext] object CallNames:

  /** Stands in a text for a comment: it is in no name, but parts the braces beside it. */
  val Gone: Char = '\u0000'

  /** A call's `name` and where its two braces begin. */
  final case class Called(name: String, start: Int)

  /** The calls, their names each as written up to the first `|` or the `}}`. One without either is
    * no name, and one with a call or a parameter in it is left out, as only the wiki can tell it.
    *
    * Of braces that do not close here nobody can tell what they are, so three of them count as a
    * call too.
    */
  def in(text: String): Vector[Called] =
    val read = Mark.findAllMatchIn(text).foldLeft(Braces(Nil, Vector.empty))(_.read(text, _))
    read.calls ++ read.open.flatMap(bracket => bracket.name.map(bracket.called))

  private val Mark = """\{\{++|\}\}++|\|""".r

  private val Call = 2
  private val Parameter = 3

  /** `count` braces that opened and may still close. What they hold begins at `start`; `name` is
    * known after the first `|`, and `isPlain` tells whether the name has no braces so far.
    */
  private final case class Open(count: Int, start: Int, name: Option[String], isPlain: Boolean):

    def nameTo(text: String, end: Int): Option[String] =
      name.orElse(Option.when(isPlain)(text.substring(start, end).filterNot(_ == Gone)))

    def called(name: String): Called = Called(name, start - Call)

  /** The braces that are `open`, the innermost first, and the `calls` that closed. */
  private final case class Braces(open: List[Open], calls: Vector[Called]):

    def read(text: String, mark: Regex.Match): Braces = mark.matched.head match
      case '{' => opened(Open(mark.end - mark.start, mark.end, None, isPlain = true))
      case '}' => closed(this, text, mark.start, mark.end - mark.start)
      case _   => piped(text, mark.start)

    /** What opens stands in the name of what is around it, unless that has a `|` already. */
    private def opened(bracket: Open): Braces =
      val around = open match
        case outer :: rest if outer.name.isEmpty => outer.copy(isPlain = false) :: rest
        case _                                   => open
      copy(open = bracket :: around)

    private def piped(text: String, at: Int): Braces = open match
      case inner :: rest => copy(open = inner.copy(name = inner.nameTo(text, at)) :: rest)
      case Nil           => this

  @tailrec
  private def closed(braces: Braces, text: String, at: Int, count: Int): Braces =
    braces.open match
      case inner :: rest if count >= Call =>
        val taken = math.min(Parameter, math.min(count, inner.count))
        val call =
          Option.when(taken == Call)(inner).flatMap(_.nameTo(text, at)).map(inner.called)
        val left = inner.count - taken
        // What has closed is in the name of what the braces left over open.
        val still = if left >= Call then Open(left, at, None, isPlain = false) :: rest else rest
        closed(Braces(still, braces.calls ++ call), text, at, count - taken)
      case _ => braces
