package ua.org.wikimedia.mediawiki4s.wikitext

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.title.PageTitle

import Surroundings.*

/** What a changed argument could do outside its call, though it reads well alone: end a tag or a
  * comment that began before it, or open more brackets than MediaWiki reads. It is made once for a
  * page and then asked about each change. What it knows of the page is found when a change needs
  * it: most values have no markup, and most pages no marks.
  *
  * A page that others transclude is read in two ways: they do not see its `<noinclude>`, but what
  * is in its `<includeonly>`. So the beginnings and ends of tags are looked for in the source
  * itself, wherever they stand, and hold for both.
  */
private[wikitext] final class Surroundings(page: Document):

  private lazy val openings: Vector[Tag] = openingsIn(page.source, page.syntax)

  /** The opening tags that do not close themselves, and the closing ones, each up to its `>`. */
  private lazy val begins: Map[String, Places] =
    placesByName(openings.filterNot(_.closesItself) ++ marksIn(page.source, CommentStart))

  private lazy val ends: Map[String, Places] =
    placesByName(closingsIn(page.source) ++ marksIn(page.source, CommentEnd))

  /** From each opening tag to the next `>`, which ends it. */
  private lazy val unfinished: Places = Places:
    openings.foldLeft(Vector.empty[Span]): (found, tag) =>
      if found.lastOption.exists(_.end == tag.span.end) then found else found :+ tag.span

  /** Where an opening tag begins that is read as text. The end of a text may end the tag's name,
    * but the name of a parameter goes on with its `=`.
    */
  private lazy val openedInText: Places =
    val names = page.templates.flatMap(_.plain.arguments).flatMap(_.name).map(_.span.end).toSet
    Places:
      page.all
        .collect { case Node.Text(span) => span }
        .flatMap: span =>
          val text = if names(span.end) then s"${page.text(span)}=" else page.text(span)
          openingsIn(text, page.syntax).map: tag =>
            val start = span.start + tag.span.start
            Span(start, start)
        .toVector

  private lazy val doubleBraces: Places =
    Places("\\{\\{".r.findAllMatchIn(page.source).map(spanOf).toVector)

  /** Where calls begin, by the template: those of the page, and those that a tag hides. */
  private lazy val calls: Map[PageTitle, Places] =
    placesByTitle(page.templates.flatMap(call => call.title.map(_ -> call.plain.span.start)))

  private lazy val hiddenCalls: Map[PageTitle, Places] =
    placesByTitle(HiddenCalls.in(page).map(hidden => hidden.title -> hidden.at).toVector)

  private lazy val lessThanSigns: Places =
    Places("<".r.findAllMatchIn(page.source).map(spanOf).toVector)

  /** How many more brackets may be open at once anywhere in the page, at least. */
  private lazy val room: Int = roomBeside(allTextsOf(page))

  /** The same without what is not read, which opens nothing in a page without [[marks]]: such a
    * page is read in one way only.
    */
  private lazy val roomWhereRead: Int = if marks.nonEmpty then room else roomBeside(textsOf(page))

  private def roomBeside(texts: Iterator[String]): Int =
    TreeReader.MostOpen - deepest(page) - texts.map(openBrackets).sum

  /** No more than [[room]], but found without reading the links of the page: every bracket has a
    * character of its own.
    */
  private lazy val leastRoom: Int =
    TreeReader.MostOpen - page.source.count(char => char == '{' || char == '[')

  /** The marks of transclusion, each up to its last character. */
  private lazy val marks: Places =
    Places(InclusionMark.findAllMatchIn(page.source).map(spanOf).toVector)

  /** Why `argument` cannot be put at `at`, in kind and in words, or `None` when it can. Its name
    * and the comments in it may be the page's own; `added` is what is new.
    */
  def conflict(argument: String, added: String, at: Int): Option[(EditRefusal, String)] =
    if mayOpenTag(argument, page.syntax) then
      Some(EditRefusal.Value -> "a tag in it is not closed, so it could take what follows the call")
    else if endsWhatIsOpen(added, at) then
      Some(EditRefusal.Value -> "it ends a tag that is open before it")
    else if endsWhatIsOpen(argument, at) then
      Some(EditRefusal.Page -> "a comment beside it ends a tag that is open before it")
    else if openBrackets(added) > 0 && hasNoRoomFor(argument) then
      Some(EditRefusal.Page -> TooManyOpen)
    else None

  /** Why the source in `span` cannot be taken away, or `None` when it can. */
  def loss(span: Span): Option[String] =
    if marks.isIn(span) then Some("the old value has a mark such as <noinclude>")
    else if marks.nonEmpty && (endsWhatIsOpenBefore(span) || hasOpenTag(span)) then
      Some("the old value has a part of a tag, which may count where the page is transcluded")
    else None

  /** Whether a call of `template` begins in `span`, one that a tag hides too. */
  def holdsCallOf(template: PageTitle, span: Span): Boolean =
    doubleBraces.isIn(span) &&
      Vector(calls, hiddenCalls).exists(_.get(template).exists(_.isIn(span)))

  /** Whether an opening tag in `span` is read as text, which a text after it could make a tag. The
    * links of the page are only read when there is a `<`.
    */
  def hasOpenTag(span: Span): Boolean = lessThanSigns.isIn(span) && openedInText.isIn(span)

  /** Whether the call in `span` may be no call, or another one, where the page is transcluded. */
  def isCut(span: Span): Boolean =
    marks.nonEmpty && (marks.isIn(span) || endsWhatIsOpenBefore(span))

  /** Whether a `|` that a call does not have yet may be text there: in the last bracket that may
    * open it is. The `|` of an argument that is there has shown that it is none.
    */
  def mayTakePipeAsText: Boolean = leastRoom <= 0 && roomWhereRead <= 0

  private def hasNoRoomFor(argument: String): Boolean =
    val brackets = openBrackets(argument)
    brackets >= leastRoom && brackets >= room

  /** Whether `text`, put at `at`, ends a tag or a comment that is open there. */
  private def endsWhatIsOpen(text: String, at: Int): Boolean =
    text.contains('>') && (
      closingsIn(text).exists(closing => isOpen(closing.name, closing.name, at)) ||
        (text.contains(CommentEnd) && isOpen(CommentStart, CommentEnd, at)) ||
        unfinished.lastBefore(at).exists(at <= _.end)
    )

  /** The same for the source in `span`, which is not read again: calls stand in one another, and
    * each is asked about.
    */
  private def endsWhatIsOpenBefore(span: Span): Boolean =
    val at = span.start
    begins.keys.exists(name => isOpen(name, name, at) && ends.get(name).exists(_.isIn(span))) ||
    (isOpen(CommentStart, CommentEnd, at) && ends.get(CommentEnd).exists(_.isIn(span))) ||
    unfinished.lastBefore(at).exists(tag => at <= tag.end && tag.end < span.end)

  /** Whether the last `begin` before `at` has no `end` after it. An `end` inside the tag that
    * begins does not count.
    */
  private def isOpen(begin: String, end: String, at: Int): Boolean =
    lastBefore(begins, begin, at).exists: opened =>
      !lastBefore(ends, end, at).exists(_.start > opened.end)

  private def lastBefore(places: Map[String, Places], name: String, at: Int): Option[Span] =
    places.get(name).flatMap(_.lastBefore(at))

private[wikitext] object Surroundings:

  /** Why a change is refused where MediaWiki may read no further bracket or `|`. */
  val TooManyOpen: String = "too many brackets are open"

  /** An opening or a closing tag, or a mark of a comment, from its first character to its last one,
    * or to the end of the text when it has no `>`.
    */
  private final case class Tag(name: String, span: Span, closesItself: Boolean)

  /** Whether `text` has a mark that decides what is seen where a page is transcluded. */
  def mayBeMark(text: String): Boolean = InclusionMark.findFirstIn(text).isDefined

  private val InclusionMark = "(?i)</?(?:noinclude|onlyinclude|includeonly)".r

  /** Whether `text` has an opening tag that is read as text, which a text after it could make a
    * tag.
    */
  def mayOpenTag(text: String, syntax: WikiSyntax): Boolean =
    text.contains('<') &&
      textsOf(Wikitext.parse(text, syntax)).exists(openingsIn(_, syntax).nonEmpty)

  private def textsOf(page: Document): Iterator[String] =
    page.all.collect { case Node.Text(span) => page.text(span) }

  /** The texts, and what is not read as wikitext but may be where the page is transcluded. */
  private def allTextsOf(page: Document): Iterator[String] =
    textsOf(page) ++ page.all.collect:
      case Node.Comment(span)                                       => page.text(span)
      case Node.Ignored(span)                                       => page.text(span)
      case Node.Extension(span, _, _, children) if children.isEmpty => page.text(span)

  /** The opening tags of `text`, wherever they stand, in order. */
  private def openingsIn(text: String, syntax: WikiSyntax): Vector[Tag] =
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

  private def placesByTitle(starts: Vector[(PageTitle, Int)]): Map[PageTitle, Places] =
    starts
      .groupMap((title, _) => title)((_, start) => start)
      .view
      .mapValues(starts => Places(starts.sorted.map(start => Span(start, start))))
      .toMap

  private def placesByName(tags: Vector[Tag]): Map[String, Places] =
    tags.groupMap(_.name)(_.span).view.mapValues(Places(_)).toMap

  /** `<` and a name with a blank, a `>` or a `/>` after it, or the end of the text, which may be
    * followed by one.
    */
  private val TagStart = """<([^\s<>]+?)(?=\s|/?>|\z)""".r

  /** The closing tags of `text`, wherever they stand: the end of a tag is looked for in comments
    * and in other tags too.
    */
  private def closingsIn(text: String): Vector[Tag] =
    ClosingTag
      .findAllMatchIn(text)
      .map(found => tagOf(Stretch.lowerCase(found.group(1)), found))
      .toVector

  /** The places of one `mark` of a comment. Each is looked for alone: `<!-->` has both. */
  private def marksIn(text: String, mark: String): Vector[Tag] =
    Regex.quote(mark).r.findAllMatchIn(text).map(tagOf(mark, _)).toVector

  private def tagOf(name: String, found: Regex.Match): Tag =
    Tag(name, spanOf(found), closesItself = false)

  private def spanOf(found: Regex.Match): Span = Span(found.start, found.end - 1)

  private val ClosingTag = """</([^\s<>]+)\s*+>""".r

  private val CommentStart = "<!--"
  private val CommentEnd = "-->"

  /** How many brackets may open in `text`. */
  private def openBrackets(text: String): Int = Bracket.findAllMatchIn(text).size

  private val Bracket = """\{\{+|\[\[+|-\{""".r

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

  /** Spans in the order of the text, none in another, each without the last character of what it
    * stands for.
    */
  private final class Places(spans: Vector[Span]):

    private val starts = spans.map(_.start).toArray

    def nonEmpty: Boolean = spans.nonEmpty

    /** Whether one of them is whole in `span`. */
    def isIn(span: Span): Boolean =
      spans.lift(NodeRow.lastUpTo(starts, span.start - 1) + 1).exists(_.end < span.end)

    /** The last span that begins before `at`. */
    def lastBefore(at: Int): Option[Span] =
      val n = NodeRow.lastUpTo(starts, at - 1)
      Option.when(n >= 0)(spans(n))
