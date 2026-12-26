package ua.org.wikimedia.mediawiki4s.wikitext

import Surroundings.*

/** What a new argument could change outside its call, though it reads well alone: a tag before it
  * that is still open, which it could close, and the number of brackets that MediaWiki reads. It is
  * made once for a page and then asked about each change.
  */
private[wikitext] final class Surroundings(page: Document):

  private val looseTags = looseTagsIn(page)

  /** Where each tag first stands as text, since nothing closes it. */
  private val firstLoose: Map[String, Int] =
    looseTags.groupMapReduce(_.name)(_.start)((first, _) => first)

  /** The contents of the tags that hold wikitext. A tag cannot hold itself, so those of one tag
    * never overlap.
    */
  private val contents: Map[String, Places] =
    page.all
      .collect {
        case Node.Extension(_, tag, Some(content), children) if children.nonEmpty =>
          tag -> content
      }
      .toVector
      .groupMap((tag, _) => tag)((_, content) => content)
      .view
      .mapValues(Places(_))
      .toMap

  /** From each loose tag to the next `>`, which would end it. */
  private val unfinished: Places = Places:
    looseTags.foldLeft(Vector.empty[Span]): (found, tag) =>
      if found.lastOption.exists(tag.start < _.end) then found
      else
        val end = page.source.indexOf('>', tag.start)
        found :+ Span(tag.start, if end < 0 then page.source.length else end)

  /** How many more brackets may be open at once anywhere in the page, at least. */
  private val room: Int = TreeReader.MostOpen - deepest(page) - textsOf(page).map(openings).sum

  /** Why `argument` cannot be put at `at`, or `None` when it can. */
  def conflict(argument: String, at: Int): Option[String] =
    if mayOpenTag(Wikitext.parse(argument, page.syntax)) then
      Some("a tag in it is not closed, so it could take what follows the call")
    else if closedIn(argument).exists(isOpen(_, at)) then
      Some("it closes a tag that is open before it")
    else if argument.contains('>') && unfinished.hold(at) then
      Some("its > ends a tag that begins before it")
    else if openings(argument) >= room then Some("too many brackets are open")
    else None

  private def isOpen(tag: String, at: Int): Boolean =
    firstLoose.get(tag).exists(_ < at) || contents.get(tag).exists(_.hold(at))

private[wikitext] object Surroundings:

  /** An opening tag that is text at `start`. */
  private final case class LooseTag(name: String, start: Int)

  /** Whether `page` has an opening tag as text, which a text after it could make a tag. */
  def mayOpenTag(page: Document): Boolean = looseTagsIn(page).nonEmpty

  private def looseTagsIn(page: Document): Vector[LooseTag] =
    for
      span <- textSpansOf(page).toVector
      found <- TagStart.findAllMatchIn(page.text(span)).toVector
      name = Stretch.lowerCase(found.group(1))
      if TreeReader.isTag(name, page.syntax)
    yield LooseTag(name, span.start + found.start)

  private def textSpansOf(page: Document): Iterator[Span] =
    page.all.collect { case Node.Text(span) => span }

  private def textsOf(page: Document): Iterator[String] = textSpansOf(page).map(page.text)

  /** `<` and a name with a blank, a `>` or a `/>` after it, or the end of the text, which may be
    * followed by one.
    */
  private val TagStart = """<([^\s<>]+?)(?=\s|/?>|\z)""".r

  /** The names in the closing tags of `text`, wherever they stand: the end of a tag is looked for
    * in comments and in other tags too.
    */
  private def closedIn(text: String): Iterator[String] =
    ClosingTag.findAllMatchIn(text).map(found => Stretch.lowerCase(found.group(1)))

  private val ClosingTag = """</([^\s<>]+)""".r

  /** How many brackets may open in `text`. */
  private def openings(text: String): Int = Opening.findAllMatchIn(text).size

  private val Opening = """\{\{+|\[\[+|-\{""".r

  /** How many calls, parameters and links of `page` stand in one another, at most. */
  private def deepest(page: Document): Int =
    page.all
      .collect { case node: (Node.Template | Node.Parameter | Node.Link) => node.span }
      .foldLeft(Nesting(Nil, 0, 0))(_.enter(_))
      .deepest

  /** The `ends` of the brackets around a place, the innermost first, and how many they are. */
  private final case class Nesting(ends: List[Int], depth: Int, deepest: Int):

    def enter(span: Span): Nesting =
      val (closed, around) = ends.span(_ <= span.start)
      val now = depth - closed.size + 1
      Nesting(span.end :: around, now, math.max(deepest, now))

  /** Spans in the order of the text, none in another. */
  private final class Places(spans: Vector[Span]):

    private val starts = spans.map(_.start).toArray

    /** Whether one of the spans has `at` in it. */
    def hold(at: Int): Boolean =
      val n = Siblings.lastUpTo(starts, at)
      n >= 0 && at <= spans(n).end
