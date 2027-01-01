package ua.org.wikimedia.mediawiki4s.wikitext

import scala.util.matching.Regex

/** The tags of extensions and the comments that begin or end in a text, each by itself and wherever
  * it stands: whether one is read as a tag, the tree tells.
  */
private[wikitext] object TagMarks:

  /** An opening or a closing tag, or a mark of a comment, from its first character to its last one,
    * or to the end of the text when it has no `>`.
    */
  final case class Tag(name: String, span: Span, closesItself: Boolean)

  /** The opening tags of `text`, wherever they stand, in order. */
  def openingsIn(text: String, syntax: WikiSyntax): Vector[Tag] =
    TagStart
      .findAllMatchIn(text)
      .map(found => (Stretch.lowerCase(found.group(1)), found.start))
      .filter((name, _) => TreeReader.isTag(name, syntax))
      .foldLeft(Vector.empty[Tag]):
        case (found, (name, start)) =>
          // One `>` ends all tags before it, so it is looked for once.
          val end = found.lastOption.map(_.span.end).filter(_ > start).getOrElse(endOf(text, start))
          found :+ Tag(name, Span(start, end), text.charAt(end - 1) == '/')

  private def endOf(text: String, tag: Int): Int =
    val end = text.indexOf('>', tag)
    if end < 0 then text.length else end

  /** `<` and a name with a blank, a `>` or a `/>` after it, or the end of the text, which may be
    * followed by one.
    */
  private val TagStart = """<([^\s<>]+?)(?=\s|/?>|\z)""".r

  /** The closing tags of `text`, wherever they stand: the end of a tag is looked for in comments
    * and in other tags too.
    */
  def closingsIn(text: String): Vector[Tag] =
    ClosingTag
      .findAllMatchIn(text)
      .map(found => tagOf(Stretch.lowerCase(found.group(1)), found))
      .toVector

  /** Whether a `}}` in `text` ends a call that does not begin there. */
  def endsCall(text: String): Boolean =
    "\\{\\{|\\}\\}".r
      .findAllIn(text)
      .scanLeft(0)((open, mark) => if mark == "{{" then open + 1 else open - 1)
      .exists(_ < 0)

  /** The places of one `mark` of a comment. Each is looked for alone: `<!-->` has both. */
  def marksIn(text: String, mark: String): Vector[Tag] =
    Iterator
      .iterate(text.indexOf(mark))(at => text.indexOf(mark, at + mark.length))
      .takeWhile(_ >= 0)
      .map(at => Tag(mark, Span(at, at + mark.length - 1), closesItself = false))
      .toVector

  private def tagOf(name: String, found: Regex.Match): Tag =
    Tag(name, spanOf(found), closesItself = false)

  def spanOf(found: Regex.Match): Span = Span(found.start, found.end - 1)

  private val ClosingTag = """</([^\s<>]+)\s*+>""".r

  val CommentStart: String = "<!--"
  val CommentEnd: String = "-->"
