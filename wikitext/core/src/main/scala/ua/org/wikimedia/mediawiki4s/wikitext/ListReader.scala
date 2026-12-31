package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.collection.mutable

import ListReader.*

/** Reads the lists that `nodes`, siblings of `document`, have in their lines, as `BlockLevelPass`
  * of MediaWiki 1.47 makes them.
  *
  * It goes over the lines once. The lists that are open are on a stack, the innermost on top, so no
  * depth takes stack of the thread.
  *
  * @param holder
  *   the extension's tag that holds the nodes, if one does
  * @param colons
  *   finds the ends of terms
  */
private final class ListReader(
    document: Document,
    nodes: Vector[Node],
    holder: Option[String],
    colons: => TermColons
):

  private val lines = SourceLines(document.source, nodes, document.syntax)
  private val siblings = SourceLines.flat(nodes)
  private val source = CellSource(document, siblings)
  private val text = withoutLinks

  private val open = mutable.Stack.empty[OpenList]
  private val done = Vector.newBuilder[WikiList]

  // scalafix:off DisableSyntax.var
  /** The marks of the list that is open, with `:` for each `;`. */
  private var last: String = ""
  private var isTermOpen: Boolean = false

  /** Whether the lines stand in a `<pre>` that is not closed. */
  private var isInPre: Boolean = false
  // scalafix:on DisableSyntax.var

  def read(): Vector[WikiList] =
    @tailrec def from(at: Int): Unit =
      val end = text.indexOf('\n', at)
      val until = if end < 0 then text.length else end
      if at > 0 || !holder.contains(InLine) then line(at, until)
      if end >= 0 then from(end + 1)
    from(0)
    closeTo(0)
    done.result()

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
      val opened = item(marks, until)
      // A list that begins ends the paragraph before it, and with it MediaWiki forgets the <pre>.
      isInPre = pre.opens && !pre.closes && !opened
      if (afterMarks until until).exists(at => lines.extensionAt(at).exists(isOnLines)) then end()
    else
      end()
      isInPre = (isInPre || pre.opens) && !pre.closes

  /** No line that follows goes on with the lists that are open. */
  private def end(): Unit =
    closeTo(0)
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

  /** Reads the line with marks at `places`, and tells whether a list begins in it. */
  private def item(places: IndexedSeq[Int], until: Int): Boolean =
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

    /** Begins the text of the item on top at `at`, up to the `:` of a term, and gives what is left.
      */
    def term(at: Int): Int =
      if colonsLeft.hasNext then
        val colon = colonsLeft.next()
        open.top.item.text(at, colon)
        next(':', colon)
        colon + 1
      else at

    closeTo(common)
    if common > 0 && marks.length == common then next(marks.last, places(common - 1))
    if !isSame && common > 0 && isTermOpen && marks.charAt(common - 1) == ':' then
      next(':', places(common - 1))
    val first = if isSame && marks.last == ';' then term(from) else from
    val left = (common until marks.length).foldLeft(first): (at, n) =>
      begin(marks.charAt(n), places(n))
      if marks.charAt(n) == ';' then term(at) else at
    open.top.item.text(left, until)
    last = marks.replace(';', ':')
    marks.length > common

  private def begin(mark: Char, at: Int): Unit =
    isTermOpen = isTermOpen || mark == ';'
    open.push(OpenList(kindOf(mark), OpenItem(at, mark == ';'))): Unit

  /** Ends the item of the innermost list, and begins the next one with the `mark` at `at`. */
  private def next(mark: Char, at: Int): Unit =
    if mark == ':' || mark == ';' then isTermOpen = mark == ';'
    open.top.next(OpenItem(at, mark == ';'))

  /** Ends the innermost lists until `size` are left. */
  @tailrec private def closeTo(size: Int): Unit =
    if open.size > size then
      val closed = open.pop()
      if closed.kind == ListKind.Definitions then isTermOpen = false
      val list = closed.made
      open.headOption match
        case Some(outer) => outer.item.add(list)
        case None        => done += list
      closeTo(size)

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

  // scalafix:off DisableSyntax.var
  private final class OpenList(val kind: ListKind, first: OpenItem):
    private val items = Vector.newBuilder[ListItem]
    var item: OpenItem = first

    def next(following: OpenItem): Unit =
      items += item.made
      item = following

    def made: WikiList =
      val end = item.made
      items += end
      WikiList(Span(first.place, end.span.end), kind, items.result())

  /** An item that is not closed yet, whose mark stands at `start`. */
  private final class OpenItem(start: Int, isTerm: Boolean):
    val place: Int = lines.place(start)
    private val lists = Vector.newBuilder[WikiList]
    private var content = Span(lines.after(start), lines.after(start))
    private var end = content.end

    /** Its text is what stands from `from` until `until`, without the blanks at the end and what is
      * gone there: the categories of the page stand behind its last item.
      */
    def text(from: Int, until: Int): Unit =
      val last = ListReader.this.text.lastIndexWhere(
        char => char != Gone && !Blanks.isBlank(char),
        until - 1
      )
      val start = lines.after(from - 1)
      content = Span(start, if last < from then start else lines.after(last))
      end = content.end

    def add(list: WikiList): Unit =
      lists += list
      end = list.span.end

    def made: ListItem = ListItem(source, Span(place, end), content, isTerm, lists.result())
  // scalafix:on DisableSyntax.var

private[wikitext] object ListReader:

  private val Marks = "*#:;"
  private val PreName = "pre"

  /** Stands for what MediaWiki has taken out of the text by then. No page has this character. */
  private val Gone = '\u0000'

  private final case class Pre(opens: Boolean, closes: Boolean)

  private def isSpace(char: Char): Boolean = " \t\n\r\f\u000b".indexOf(char) >= 0

  private def kindOf(mark: Char): ListKind = mark match
    case '*' => ListKind.Bullets
    case '#' => ListKind.Numbers
    case _   => ListKind.Definitions

  /** Tags whose HTML has several lines whatever they hold. */
  private val OnLines = Set("gallery", "references")

  private val Poem = "poem"
  private val Compact = "compact"

  /** Tags that show nothing where they stand. `abschnitt` is the German name of `section`. */
  private val Silent = Set("section", "abschnitt", "indicator")

  /** The tag whose text is put into the lines of another one, so that its first line begins none.
    */
  private val InLine = "ref"

  /** The lists of `document` that stand in no other list, in the order of the text, also those in
    * tags that hold wikitext. A list in an argument of a call is none of them: only the call knows
    * what it does with it.
    */
  def read(document: Document): Vector[WikiList] =
    if !document.source.exists(Marks.contains(_)) then Vector.empty
    else
      val found = Vector.newBuilder[WikiList]
      lazy val colons = TermColons(document.syntax.protocols)
      val left = mutable.Stack((document.nodesWithoutLinks, Option.empty[String]))
      while left.nonEmpty do
        val (nodes, holder) = left.pop()
        found ++= ListReader(document, nodes, holder, colons).read()
        SourceLines
          .flat(nodes)
          .foreach:
            case Node.Extension(_, tag, _, children) if children.nonEmpty =>
              left.push((children, Some(tag))): Unit
            case _ => ()
      found.result().sortBy(_.span.start)
