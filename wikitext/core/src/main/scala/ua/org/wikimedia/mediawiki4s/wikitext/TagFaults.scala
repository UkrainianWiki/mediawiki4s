package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import TagFaults.*
import TagMarks.*

/** Finds the tags of extensions of `page` that lack their other end, and the ends of comments that
  * lack a beginning.
  *
  * @param texts
  *   the texts of the tree with a tag of an extension or the end of a comment, in the order of the
  *   page
  * @param extensions
  *   its tags that were read, in any order
  */
private[wikitext] final class TagFaults(
    page: Document,
    texts: Vector[Span],
    extensions: Vector[Node.Extension]
):

  private val source = page.source

  /** The tags that open and are text, each with the place where it begins. */
  private val opened: Vector[(String, Int)] =
    for
      text <- texts
      tag <- openingsIn(page.text(text), page.syntax)
      if isExtension(tag)
    yield tag.name -> (text.start + tag.span.start)

  private val openedByName: Map[String, Array[Int]] =
    opened.groupMap((name, _) => name)((_, at) => at).view.mapValues(_.toArray).toMap

  /** The tags that were read, but lack what ends them: what was taken for it is another's. */
  val unclosed: Vector[Node.Extension] =
    extensions.filter(tag => lacksAngle(tag) || holdsItsOwn(tag)).sortBy(_.span.start)

  private val unclosedStarts: Set[Int] = unclosed.map(_.span.start).toSet

  /** Whether `tag` is one of [[unclosed]]. */
  def isUnclosed(tag: Node.Extension): Boolean = unclosedStarts(tag.span.start)

  def faults: Vector[Fault] =
    val asText = opened.collect:
      case (name, at) if !isTaken(name, at) =>
        Fault(FaultKind.UnclosedTag(name), pieceFrom(at), Vector.empty)
    unclosed.map(tag => Fault(FaultKind.UnclosedTag(tag.tag), opening(tag), Vector.empty)) ++
      asText ++ strayEnds

  /** What shows `tag`, one of [[unclosed]]: its opening tag as far as it is its own. */
  def opening(tag: Node.Extension): Span = pieceFrom(tag.span.start)

  /** Whether an opening tag of the same name is text in the content of `tag`. Of two tags of one
    * name the second never has a content if it stands in the first, so this is right at any depth.
    */
  private def holdsItsOwn(tag: Node.Extension): Boolean =
    tag.content.exists: content =>
      openedByName
        .get(tag.tag)
        .exists: places =>
          places.lift(NodeRow.lastUpTo(places, content.start - 1) + 1).exists(_ < content.end)

  /** What the tags of [[unclosed]] hold, by their names. */
  private lazy val contents: Map[String, Contents] =
    unclosed
      .groupMap(_.tag)(_.content)
      .view
      .mapValues(ofName => Contents(ofName.flatten))
      .toMap

  /** Whether the tag `name` that opens at `at` is in one of its name, where the fault is told. */
  private def isTaken(name: String, at: Int): Boolean = contents.get(name).exists(_.have(at))

  /** Whether another `<` stands in the opening tag, outside quotes: the `>` is that one's then. */
  private def lacksAngle(tag: Node.Extension): Boolean =
    val end = tag.content.fold(tag.span.end)(_.start)
    @tailrec
    def hasAngle(at: Int): Boolean =
      at < end && (source.charAt(at) match
        case '<'                  => true
        case quote @ ('"' | '\'') =>
          val closing = source.indexOf(quote, at + 1, end)
          hasAngle(if closing < 0 then at + 1 else closing + 1)
        case _ => hasAngle(at + 1))
    hasAngle(tag.span.start + 1)

  /** The opening tag at `at`: to its `>`, or without one of its own to the end of the line or to
    * the next tag, without the blanks there.
    */
  private def pieceFrom(at: Int): Span =
    @tailrec
    def end(from: Int): Int =
      if from >= source.length then from
      else
        source.charAt(from) match
          case '>'        => from + 1
          case '<' | '\n' => from
          case _          => end(from + 1)
    val until = end(at + 1)
    Span(at, until - Blanks.trailing(source.substring(at, until)).length)

  private def strayEnds: Vector[Fault] =
    for
      text <- texts
      written = page.text(text)
      mark <- closingsIn(written).filter(isExtension) ++ marksIn(written, CommentEnd)
      // A mark has its last character, and a span the place behind it.
      span = Span(text.start + mark.span.start, text.start + mark.span.end + 1)
      if mark.name != CommentEnd || !isArrow(span)
      ended = if mark.name == CommentEnd then PairedMark.Comment else PairedMark.Tag(mark.name)
    yield Fault(FaultKind.StrayEnd(ended), span, Vector.empty)

  /** Whether the end of a comment at `span` is an arrow of the prose, as in `a --> b`: something
    * stands before and behind it in its line. What is left of a comment is at an end of the line or
    * of a value, or behind another comment.
    */
  private def isArrow(span: Span): Boolean =
    val before = page.source.lastIndexWhere(!isGap(_), span.start - 1)
    val after = page.source.indexWhere(!isGap(_), span.end)
    val isFirst = before < 0 || page.source.charAt(before) == '\n' ||
      page.source.startsWith(CommentEnd, before + 1 - CommentEnd.length)
    val isLast = after < 0 || EndsValue.contains(page.source.charAt(after))
    !isFirst && !isLast

  /** The marks of transclusion are none: a page may begin one and never end it. */
  private def isExtension(tag: Tag): Boolean = page.syntax.words.extensionTags(tag.name)

private[wikitext] object TagFaults:

  /** What ends a line, a value or a link. */
  private val EndsValue = "\n|}]"

  private def isGap(char: Char): Boolean = char == ' ' || char == '\t'

  /** The contents of tags of one name, in the order of the text. None is in another. */
  private final class Contents(spans: Vector[Span]):

    private val starts = spans.map(_.start).toArray

    def have(at: Int): Boolean = spans.lift(NodeRow.lastUpTo(starts, at)).exists(at < _.end)
