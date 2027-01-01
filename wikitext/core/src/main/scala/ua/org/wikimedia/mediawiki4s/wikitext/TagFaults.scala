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
  * @param endingCalls
  *   those of them that have the end of a call in their wikitext, but not its beginning
  */
private[wikitext] final class TagFaults(
    page: Document,
    texts: Vector[Span],
    extensions: Vector[Node.Extension],
    endingCalls: Vector[Node.Extension]
):

  private val source = page.source

  /** The tags that open and are text. */
  private val opened: Vector[Opened] =
    for
      text <- texts
      tag <- openingsIn(page.text(text), page.syntax)
      if isExtension(tag)
    yield
      // A mark has its last character, and a span the place behind it.
      val end = math.min(text.start + tag.span.end + 1, text.end)
      Opened(tag.name, Span(text.start + tag.span.start, end), text.end)

  private val openedByName: Map[String, Array[Int]] =
    opened.groupMap(_.name)(_.span.start).view.mapValues(_.toArray).toMap

  /** The tags that were read, but lack what ends them: what was taken for it is another's. */
  private val unclosed: Vector[Node.Extension] =
    extensions.filter(tag => lacksAngle(tag) || (!ShowsMarkup(tag.tag) && holdsItsOwn(tag)))

  /** Tags that show markup and have one of their own name in it. They may be meant so, unless they
    * took calls.
    */
  private val showing: Vector[Node.Extension] =
    extensions.filter(tag => ShowsMarkup(tag.tag) && !isUnclosed(tag) && holdsItsOwn(tag))

  /** Tags with an end of a call that may be that of the call they stand in, or only of a formula.
    */
  private val ending: Vector[Node.Extension] =
    (endingCalls ++ extensions.filter(mayEndCall)).filterNot(isUnclosed)

  private val doubtful: Vector[Node.Extension] = (showing ++ ending).distinct

  private def mayEndCall(tag: Node.Extension): Boolean =
    !WikiSyntax.WikitextTags(tag.tag) && tag.content.exists: content =>
      source.indexOf("}}", content.start, content.end) >= 0 && endsCall(page.text(content))

  private lazy val unclosedStarts: Set[Int] = unclosed.map(_.span.start).toSet

  /** Whether `tag` lacks what ends it. */
  def isUnclosed(tag: Node.Extension): Boolean = unclosedStarts(tag.span.start)

  def faults: Vector[Fault] =
    val likely = (unclosed ++ showing ++ endingCalls).map(_.span) ++ opened.map(_.span)
    val swallowed = SwallowedCallFaults(page, takers, likely.map(_.start).toSet).byTag
    val asText = opened.filter(tag => !isTaken(tag) || swallowed.contains(tag.span.start))
    val told = unclosed ++ doubtful.filter(tag => swallowed.contains(tag.span.start))
    val ofTags = told.map(tag => Broken(tag.tag, pieceOf(tag))) ++
      asText.map(tag => Broken(tag.name, pieceFrom(tag.span.start, tag.textEnd)))
    ofTags.flatMap(tag => tag.fault +: swallowed.get(tag.piece.start).map(tag.taking).toVector) ++
      strayEnds

  /** The tags that may have taken calls. Openings that are text may all end at one `>`, so each is
    * asked only up to the next one.
    */
  private def takers: Vector[Span] =
    val until = opened.drop(1).map(_.span.start) :+ source.length
    val openings = opened
      .zip(until)
      .map: (tag, next) =>
        tag.span.copy(end = math.min(tag.span.end, next))
    ((unclosed ++ doubtful).map(_.span) ++ openings).sortBy(_.start)

  private def pieceOf(tag: Node.Extension): Span = pieceFrom(tag.span.start, tag.span.end)

  /** Whether an opening tag of the same name stands in the content of `tag`. */
  private def holdsItsOwn(tag: Node.Extension): Boolean = tag.content.exists: content =>
    if WikiSyntax.WikitextTags(tag.tag) then holdsAsText(tag.tag, content)
    else opensIn(tag.tag, content)

  /** Whether such a tag is text in `content`, the one of a tag of this name. Of two tags of one
    * name the second never has a content if it stands in the first, so this is right at any depth.
    */
  private def holdsAsText(name: String, content: Span): Boolean =
    openedByName
      .get(name)
      .exists: places =>
        places.lift(NodeRow.lastUpTo(places, content.start - 1) + 1).exists(_ < content.end)

  /** Whether the tag `name` opens in `content`, which is no wikitext. */
  private def opensIn(name: String, content: Span): Boolean =
    @tailrec
    def opens(from: Int): Boolean =
      val at = source.indexOf('<', from)
      if at < 0 || at >= content.end then false
      else if source.regionMatches(true, at + 1, name, 0, name.length) &&
        openingsIn(source.substring(at, nextAngle(at, content.end)), page.syntax)
          .exists(tag => tag.span.start == 0 && tag.name == name && !tag.closesItself)
      then true
      else opens(at + 1)
    opens(content.start)

  /** The place behind the next `>`, or that of the next `<` when this is nearer. */
  @tailrec
  private def nextAngle(at: Int, end: Int, from: Int = 1): Int =
    val place = at + from
    if place >= end || source.charAt(place) == '<' then math.min(place, end)
    else if source.charAt(place) == '>' then place + 1
    else nextAngle(at, end, from + 1)

  /** What the tags of [[unclosed]] hold, by their names. */
  private lazy val contents: Map[String, Contents] =
    unclosed
      .groupMap(_.tag)(_.content)
      .view
      .mapValues(ofName => Contents(ofName.flatten))
      .toMap

  /** Whether `tag` is in one of its name, where the fault is told unless both took calls. */
  private def isTaken(tag: Opened): Boolean = contents.get(tag.name).exists(_.have(tag.span.start))

  /** Whether another `<` stands in the opening tag, outside quotes, or another tag of an extension
    * in them: the `>` is that one's then.
    */
  private def lacksAngle(tag: Node.Extension): Boolean =
    val end = tag.content.fold(tag.span.end)(_.start)
    @tailrec
    def hasAngle(at: Int): Boolean =
      at < end && (source.charAt(at) match
        case '<'                  => true
        case quote @ ('"' | '\'') =>
          val closing = source.indexOf(quote, at + 1, end)
          if closing < 0 then hasAngle(at + 1)
          else if holdsTag(Span(at + 1, closing)) then true
          else hasAngle(closing + 1)
        case _ => hasAngle(at + 1))
    hasAngle(tag.span.start + 1)

  private def holdsTag(quoted: Span): Boolean =
    source.indexOf('<', quoted.start, quoted.end) >= 0 &&
      openingsIn(page.text(quoted), page.syntax).exists(isExtension)

  /** The opening tag at `at`, which stands before `limit`: to its `>`, or without one of its own to
    * the end of the line, to the next tag, or to the end of the value it stands in, without the
    * blanks there.
    */
  private def pieceFrom(at: Int, limit: Int): Span =
    @tailrec
    def end(from: Int): Int =
      if from >= limit then from
      else
        source.charAt(from) match
          case '>'        => from + 1
          case '<' | '\n' => from
          case _          => end(from + 1)
    val until = end(at + 1)
    val piece = source.substring(at, until)
    val own = if piece.endsWith(">") then piece else piece.substring(0, valueEnd(piece))
    Span(at, at + own.length - Blanks.trailing(own).length)

  /** Where a `|` or `}}` in `piece` ends the value that it stands in, unless a call begins before
    * it.
    */
  private def valueEnd(piece: String): Int =
    val ends = Vector(piece.indexOf('|'), piece.indexOf("}}")).filter(_ >= 0)
    ends.minOption.filterNot(end => piece.substring(0, end).contains("{{")).getOrElse(piece.length)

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

  /** Tags whose content the page shows as it is written, a tag of their own name too. */
  private val ShowsMarkup = Set("nowiki", "pre")

  /** An opening tag that is text, up to its `>`, and where this text ends. */
  private final case class Opened(name: String, span: Span, textEnd: Int)

  /** A tag without its end, and the `piece` that shows it. */
  private final case class Broken(name: String, piece: Span):

    def fault: Fault = Fault(FaultKind.UnclosedTag(name), piece, Vector.empty)

    def taking(calls: Vector[Span]): Fault = Fault(FaultKind.SwallowedCalls, piece, calls)

  /** What ends a line, a value or a link. */
  private val EndsValue = "\n|}]"

  private def isGap(char: Char): Boolean = char == ' ' || char == '\t'

  /** The contents of tags of one name, in any order. None is in another. */
  private final class Contents(unordered: Vector[Span]):

    private val spans = unordered.sortBy(_.start)
    private val starts = spans.map(_.start).toArray

    def have(at: Int): Boolean = spans.lift(NodeRow.lastUpTo(starts, at)).exists(at < _.end)
