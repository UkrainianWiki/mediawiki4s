package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import ListLines.*
import ListTag.Element

/** Turns the marks of the lines that `nodes`, siblings of `document`, make into tags, as
  * `BlockLevelPass` of MediaWiki 1.47 does. Like that it goes by the marks alone: what tags of HTML
  * stand between them it does not know.
  *
  * @param lines
  *   the lines of `nodes`
  * @param siblings
  *   the nodes, those of a heading in its place
  * @param holder
  *   the extension's tag that holds the nodes, if one does
  * @param colons
  *   finds the ends of terms
  */
private final class ListLines(
    document: Document,
    nodes: Vector[Node],
    siblings: Vector[Node],
    lines: SourceLines,
    holder: Option[String],
    colons: => TermColons
):

  /** The text of the lines as MediaWiki has it when it makes lists. */
  val text: String = withoutLinks

  private val found = Vector.newBuilder[ListTag]

  // scalafix:off DisableSyntax.var
  /** The marks of the list that is open, with `:` for each `;`. */
  private var last: String = ""
  private var isTermOpen: Boolean = false

  /** Whether the lines stand in a `<pre>` that is not closed. */
  private var isInPre: Boolean = false
  // scalafix:on DisableSyntax.var

  /** The tags in the order of the text. */
  lazy val tags: Vector[ListTag] =
    @tailrec def from(at: Int): Unit =
      val end = text.indexOf('\n', at)
      val until = if end < 0 then text.length else end
      if at > 0 || !holder.contains(InLine) then line(at, until)
      if end >= 0 then from(end + 1)
    from(0)
    end(text.length)
    found.result()

  /** The text of the lines with a mark for each character of a link, which is no text yet when
    * MediaWiki makes lists. A category is not there at all, nor is the end of the line before it,
    * and a tag that shows nothing here is not there either.
    */
  private def withoutLinks: String =
    val links = LinkReader
      .read(document.source, nodes, document.syntax)
      .collect:
        case link: Node.Link => link
    val silent = siblings.collect:
      case Node.Extension(span, tag, _, _) if Silent(tag) => span
    if links.isEmpty && silent.isEmpty then lines.text
    else
      val chars = lines.text.toCharArray
      links.foreach: link =>
        val start = lines.at(link.span.start)
        val end = lines.at(link.span.end)
        val isGone = isCategory(link)
        (start until end).foreach(at => chars(at) = if isGone then Gone else Siblings.Marker)
        if isGone then
          val before = chars.lastIndexWhere(!isSpace(_), start - 1) + 1
          val blanks = before until start
          blanks.dropWhile(chars(_) != '\n').foreach(at => chars(at) = Gone)
      silent.foreach(span => chars(lines.at(span.start)) = Gone)
      String(chars)

  private def isCategory(link: Node.Link): Boolean =
    val target = Siblings(document.source, link.target.nodes).text.replace(Siblings.Unknown, 'x')
    LinkTarget.category(target, document.syntax.titles).isDefined

  private def line(from: Int, until: Int): Unit =
    val start = text.indexWhere(_ != Gone, from) match
      case at if at < 0 || at > until => until
      case at                         => at
    // What is gone parts no marks.
    val afterMarks = text.indexWhere(char => char != Gone && !Marks.contains(char), start) match
      case at if at < 0 || at > until => until
      case at                         => at
    val marks = (start until afterMarks).filter(text.charAt(_) != Gone)
    val isTable = TableMarks.startIn(text, start, until) >= 0
    val hasMarks = !isInPre && marks.nonEmpty && !isTable && !isIndented(start)
    // What follows the mark of a table are its attributes.
    val pre = if isTable then Pre(opens = false, closes = false) else preIn(start, until)
    if hasMarks then
      val opened = item(marks, from - 1, until)
      // A list that begins ends the paragraph before it, and with it MediaWiki forgets the <pre>.
      isInPre = pre.opens && !pre.closes && !opened
      if (afterMarks until until).exists(at => lines.extensionAt(at).exists(isOnLines)) then
        end(until)
    else
      end(from - 1)
      isInPre = (isInPre || pre.opens) && !pre.closes

  /** No line that follows goes on with the lists that are open, whose text ends at `before`. */
  private def end(before: Int): Unit =
    closeTo(0, before)
    last = ""

  /** Whether the line at `start` is one of a poem that begins with a `:` and has more than these.
    * The extension moves it to the right itself, before it takes the comments out.
    */
  private def isIndented(start: Int): Boolean =
    holder.contains(Poem) && text.charAt(start) == ':' && {
      val place = lines.place(start)
      val behind = document.source.indexWhere(_ != ':', place)
      val before = document.source.charAt(place - 1)
      (before == '\n' || place == nodes.head.span.start) &&
      behind >= 0 && behind < lines.end && document.source.charAt(behind) != '\n'
    }

  /** Reads the line with marks at `places`, and tells whether a list begins in it. The text of the
    * line above ends at `before`.
    */
  private def item(places: IndexedSeq[Int], before: Int, until: Int): Boolean =
    val marks = places.map(text.charAt(_)).mkString
    val from = places.last + 1
    val terms = marks.count(_ == ';')
    val colonsLeft =
      if terms == 0 then Iterator.empty
      else
        colons
          .in(text.substring(from, until), terms, at => lines.tagAt(from + at))
          .iterator
          .map(_ + from)
    val isSame = marks.replace(';', ':') == last
    val common = if isSame then marks.length else marks.lazyZip(last).takeWhile(_ == _).size

    /** Where the text of the item with the `n`-th mark begins, if the line has one for it, when the
      * last one ended at `at`.
      */
    def textOf(n: Int, at: Int): Int =
      if n == marks.length - 1 || (marks.charAt(n) == ';' && colonsLeft.hasNext) then at
      else places(n) + 1

    /** Ends the text of a term, which begins at `at`, at its `:`, and gives where the next one
      * begins.
      */
    def term(at: Int): Int =
      if colonsLeft.hasNext then
        val colon = colonsLeft.next()
        next(':', colon, colon, colon + 1)
        colon + 1
      else at

    val above = before.max(0)
    closeTo(common, above)
    if common > 0 && marks.length == common then
      next(marks.last, above, places(common - 1), textOf(common - 1, from))
    if !isSame && common > 0 && isTermOpen && marks.charAt(common - 1) == ':' then
      next(':', above, places(common - 1), places(common - 1) + 1)
    val first = if isSame && marks.last == ';' then term(from) else from
    (common until marks.length).foldLeft(first): (at, n) =>
      begin(marks.charAt(n), if at == from then above else at, places(n), textOf(n, at))
      if marks.charAt(n) == ';' then term(at) else at
    : Unit
    last = marks.replace(';', ':')
    marks.length > common

  private def begin(mark: Char, before: Int, start: Int, until: Int): Unit =
    isTermOpen = isTermOpen || mark == ';'
    found += ListTag.Begin(listOf(mark), before, start, start, isHtml = false)
    found += ListTag.Begin(itemOf(mark), before, start, until, isHtml = false)

  /** Ends the item of the innermost list, and begins the next one with the `mark` at `start`. */
  private def next(mark: Char, before: Int, start: Int, until: Int): Unit =
    endItem(mark, before)
    if isOfTerms(mark) then isTermOpen = mark == ';'
    found += ListTag.Begin(itemOf(mark), before, start, until, isHtml = false)

  /** Ends an item that `mark` began, of `;` and `:` one as a term only while a term is open. */
  private def endItem(mark: Char, before: Int): Unit =
    val item =
      if !isOfTerms(mark) then Element.Entry
      else if isTermOpen then Element.Term
      else Element.Description
    found += ListTag.End(item, before, before, isHtml = false)

  /** Ends the innermost lists until `size` are left. */
  private def closeTo(size: Int, before: Int): Unit =
    last
      .drop(size)
      .reverseIterator
      .foreach: mark =>
        endItem(mark, before)
        if isOfTerms(mark) then isTermOpen = false
        found += ListTag.End(listOf(mark), before, before, isHtml = false)

  /** Whether the HTML of `tag` has several lines, so that no list goes on behind it. */
  private def isOnLines(tag: Node.Extension): Boolean =
    def isOn(written: String => String): Boolean =
      tag.content.exists(span => written(span.in(document.source)).contains('\n'))
    tag.tag match
      case PreName                => isOn(identity)
      case Poem if isCompact(tag) => isOn(Blanks.trimmed)
      case name                   => name == Poem || OnLines(name)

  private def isCompact(poem: Node.Extension): Boolean =
    val attributes = poem.span.start + 1 + Poem.length
    val end = poem.content.fold(poem.span.end)(_.start) - 1
    HtmlTags.attributes(document.source.substring(attributes, end)).contains(Compact)

  /** What a line has of `<pre>`: whether one begins and whether one ends in it. */
  private def preIn(from: Int, until: Int): Pre =
    @tailrec def after(at: Int, found: Pre): Pre =
      val next = lines.text.indexOf('<', at, until)
      if next < 0 then found
      else
        after(
          next + 1,
          lines.tagAt(next).filter(_.name == PreName) match
            case Some(tag) if tag.isEnd => found.copy(closes = true)
            case Some(_)                => found.copy(opens = true)
            case None                   => found
        )
    after(from, Pre(opens = false, closes = false))

private[wikitext] object ListLines:

  private val Marks = "*#:;"
  private val PreName = "pre"

  /** Stands for what MediaWiki has taken out of the text by then. No page has this character. */
  val Gone: Char = '\u0000'

  private final case class Pre(opens: Boolean, closes: Boolean)

  /** Whether a line of `source` may begin with a mark. */
  def mayHoldMarks(source: String): Boolean = source.exists(Marks.contains(_))

  private def isSpace(char: Char): Boolean = " \t\n\r\f\u000b".indexOf(char) >= 0

  private def isOfTerms(mark: Char): Boolean = mark == ':' || mark == ';'

  private def listOf(mark: Char): Element = mark match
    case '*' => Element.Bullets
    case '#' => Element.Numbers
    case _   => Element.Definitions

  private def itemOf(mark: Char): Element = mark match
    case ';' => Element.Term
    case ':' => Element.Description
    case _   => Element.Entry

  /** Tags whose HTML has several lines whatever they hold. */
  private val OnLines = Set("gallery", "references")

  private val Poem = "poem"
  private val Compact = "compact"

  /** Tags that show nothing where they stand. `abschnitt` is the German name of `section`. */
  private val Silent = Set("section", "abschnitt", "indicator")

  /** The tag whose text is put into the lines of another one, so that its first line begins none.
    */
  private val InLine = "ref"
