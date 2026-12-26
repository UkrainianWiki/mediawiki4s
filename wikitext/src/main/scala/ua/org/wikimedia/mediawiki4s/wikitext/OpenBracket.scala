package ua.org.wikimedia.mediawiki4s.wikitext

import OpenBracket.*

/** Brackets that have opened and may still close, or a line that may become a heading.
  *
  * @param from
  *   where the first of its characters stands
  * @param count
  *   how many characters opened it; those that close are taken from the right
  * @param mark
  *   the index, among the reader's nodes, of the text of those characters; what they hold follows
  * @param pipes
  *   the `|` found so far
  * @param afterDash
  *   whether a `-` stands before the braces: with one brace left over it opens a variant, `-{`
  * @param comments
  *   on a line, the last comments that follow one another, with the blanks before each
  */
private[wikitext] final case class OpenBracket(
    kind: Kind,
    from: Int,
    count: Int,
    mark: Int,
    pipes: Vector[Pipe],
    afterDash: Boolean,
    comments: Option[Span]
):

  /** Where what it holds begins. */
  def content: Place = Place(from + count, mark + 1)

  /** Only the first `=` after a `|` parts a name from its value. */
  def awaitsEquals: Boolean = pipes.lastOption.exists(_.equals.isEmpty)

  def withPipe(at: Place): OpenBracket = copy(pipes = pipes :+ Pipe(at, None))

  def withEquals(at: Place): OpenBracket =
    copy(pipes = pipes.dropRight(1) ++ pipes.lastOption.map(_.copy(equals = Some(at))))

  /** What stays open after the inner `closed` characters have closed. */
  def without(closed: Int): OpenBracket = copy(count = count - closed, pipes = Vector.empty)

  /** Remembers a comment that ends at `end`, with blanks before it from `blanks` on. */
  def withComment(blanks: Int, end: Int): OpenBracket =
    val start = comments.filter(_.end == blanks).fold(blanks)(_.start)
    copy(comments = Some(Span(start, end)))

private[wikitext] object OpenBracket:

  def apply(kind: Kind, from: Int, count: Int, mark: Int, afterDash: Boolean): OpenBracket =
    OpenBracket(kind, from, count, mark, Vector.empty, afterDash, None)

  /** What opens: `close` is the first character of what closes it, `most` how many characters close
    * at once, and `hasParts` tells whether `|` and `=` mean something in it.
    */
  enum Kind(val close: Char, val most: Int, val hasParts: Boolean):

    /** `{{…}}` and `{{{…}}}`. */
    case Braces extends Kind('}', 3, true)

    /** `[[…]]`. It becomes no node here: only its brackets are kept together. */
    case Squares extends Kind(']', 2, false)

    /** `-{…}-`, a text for the variants of a language, kept together as `[[…]]` is. */
    case Variant extends Kind('}', 2, true)

    /** A line that begins with `=`. */
    case Line extends Kind('\n', 0, false)

  /** The place of a mark, both in the source and among the reader's nodes. */
  final case class Place(at: Int, node: Int):
    def next: Place = Place(at + 1, node + 1)

  /** A `|`, with the `=` that follows it. */
  final case class Pipe(at: Place, equals: Option[Place])
