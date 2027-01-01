package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.collection.{Searching, mutable}

import ListLines.Gone
import ListReader.*
import ListTag.Element

/** Makes the lists that `nodes`, siblings of `document`, hold, as the page has them in MediaWiki
  * 1.47: the marks of lines and the tags of HTML are one sequence of tags, and lists are made of
  * them by the rules that HTML 5 has for tags that lack some.
  *
  * It goes over the tags once. The elements that are open are on a stack, the innermost on top, so
  * no depth takes stack of the thread.
  *
  * @param holder
  *   the extension's tag that holds the nodes, if one does
  * @param colons
  *   finds the ends of terms
  * @param tables
  *   the tables of the document, looked at where the page has tags of HTML
  */
private final class ListReader(
    document: Document,
    nodes: Vector[Node],
    holder: Option[String],
    colons: => TermColons,
    tables: => TablesByStart
):

  private val lines = SourceLines(document.source, nodes, document.syntax)
  private val siblings = SourceLines.flat(nodes)
  private val source = CellSource(document, siblings)
  private val marks = ListLines(document, nodes, siblings, lines, holder, colons)

  import marks.text

  private val open = mutable.ArrayBuffer.empty[Open]

  /** Where in [[open]] those of each element stand, by its number, the innermost last. */
  private val depths = Element.values.map(_ => mutable.ArrayBuffer(Nowhere))

  /** The same of the tables and cells by their ids. */
  private val borders = mutable.Map.empty[Int, Int]
  private val done = Vector.newBuilder[WikiList]

  // scalafix:off DisableSyntax.var
  /** As far as the text has been given to the items. */
  private var read: Int = 0
  // scalafix:on DisableSyntax.var

  def lists(): Vector[WikiList] =
    tags.foreach: tag =>
      textUntil(tag.before)
      tag match
        case one: ListTag.Begin  => begin(one)
        case one: ListTag.End    => end(one)
        case one: ListTag.Border => border(one)
    textUntil(text.length)
    closeTo(0)
    done.result()

  /** Those of the marks, of HTML and of the borders of tables, in the order of the text. */
  private def tags: Vector[ListTag] =
    val html = lines.listTags.filter(tag => text.charAt(tag.before) != Gone)
    if html.isEmpty && lines.tableTags.isEmpty then marks.tags
    else
      val inside = nodes.headOption.toVector
        .flatMap(first => tables.within(first.span.start, lines.end))
      val shown = if inside.forall(_.isHtml) then html else withoutAttributes(html)
      val all =
        marks.tags.map(tag => (tag.before, Rank.Marks, tag)) ++
          bordersOf(inside).map(tag => (tag.before, Rank.of(tag), tag)) ++
          shown.map(tag => (tag.before, Rank.Html, tag))
      all.sortBy((before, rank, _) => (before, rank)).map((_, _, tag) => tag)

  /** `html` without the tags among the attributes of a table's marks: there they are none. */
  private def withoutAttributes(html: Vector[ListTag]): Vector[ListTag] =
    val attributes = TableLines(lines).tags.toArray
    val starts = attributes.map(_.start)
    html.filterNot: tag =>
      val before = NodeRow.lastUpTo(starts, tag.before)
      before >= 0 && tag.before < attributes(before).until

  /** The borders of `tables`, which the nodes hold. Those of a table in an extension's tag stand in
    * the one character of that tag, so they hold nothing.
    */
  private def bordersOf(tables: Vector[Table]): Vector[ListTag.Border] =
    tables
      .flatMap: table =>
        (Element.Table -> table.span) +:
          (table.caption.toVector ++ table.rows.flatMap(_.cells)).map(Element.Cell -> _.content)
      .zipWithIndex
      .map: (part, id) =>
        val (element, span) = part
        Vector(span.start -> false, span.end -> true).map: (place, isEnd) =>
          ListTag.Border(element, lines.at(place), id, span, isEnd)
      .filter(both => both.head.before < both.last.before)
      .flatten
      // At the end of the text all is ended, and a table without an end must not do it too early.
      .filterNot(one => one.isEnd && one.before == text.length)

  /** Gives the text before `until` that no item has to the innermost one. */
  private def textUntil(until: Int): Unit =
    if read < until then
      holderOf match
        case Some(item: OpenItem) => item.read(read, until)
        case _                    => ()
      read = until

  private def begin(tag: ListTag.Begin): Unit =
    if Element.Items(tag.element) then
      closeTo(itemBefore(tag.element).getOrElse(open.size))
      val item = holderOf.collect:
        case list: OpenList => list.begin(tag)
      push(tag.element, item.orElse(holderOf))
    else
      // A heading ends another one right around it.
      if tag.element == Element.Heading && open.lastOption.exists(_.element == Element.Heading) then
        closeTo(open.size - 1)
      val list = Element.Lists.get(tag.element).map(OpenList(tag, _, holderOf))
      push(tag.element, list.orElse(holderOf))
    if isOfLists(tag.element) then read = read.max(tag.until)

  /** An end without its beginning does nothing. */
  private def end(tag: ListTag.End): Unit =
    depthOf(tag.element).foreach: depth =>
      closeTo(depth + 1)
      close(Option.when(tag.isHtml)(lines.after(tag.until - 1)))
    if isOfLists(tag.element) then read = read.max(tag.until)

  private def border(tag: ListTag.Border): Unit =
    if tag.isEnd then borders.get(tag.id).foreach(closeTo)
    else
      // A cell ends what began in its table and in none of its cells.
      if tag.element == Element.Cell then closeTo(innermost(Element.Table) + 1)
      if tag.element == Element.Table then holderOf.foreach(_.hold(tag.span))
      borders(tag.id) = open.size
      // What begins in a cell is no item of the list around its table.
      val holder = holderOf.filter:
        case _: OpenList => tag.element == Element.Table
        case _: OpenItem => true
      push(tag.element, holder, Some(tag.id))

  /** The innermost open `element` that an end tag ends. A cell keeps in what is in it, and a list
    * its `<li>`s.
    */
  private def depthOf(element: Element): Option[Int] =
    val depth = innermost(element)
    val keepers = if element == Element.Entry then KeepersOfEntries else KeepersOfAll
    Option.when(depth > Nowhere && keepers.forall(innermost(_) < depth))(depth)

  /** The innermost open item that one of `element` ends. Any element but a `<div>` keeps its item
    * open.
    */
  private def itemBefore(element: Element): Option[Int] =
    if element == Element.Entry then endedBy(Entries) else endedBy(Definitions)

  private def endedBy(items: ItemsEnded): Option[Int] =
    val depth = items.same.foldLeft(Nowhere)((last, one) => last.max(innermost(one)))
    Option.when(depth > Nowhere && items.keepers.forall(innermost(_) < depth))(depth)

  /** Where the innermost open `element` stands, or [[Nowhere]]. */
  private def innermost(element: Element): Int = depths(element.ordinal).last

  /** The innermost list or item in which a text would stand now. */
  private def holderOf: Option[Holder] = open.lastOption.flatMap(_.holder)

  private def push(element: Element, holder: Option[Holder], border: Option[Int] = None): Unit =
    depths(element.ordinal) += open.size
    open += Open(element, holder, border)

  @tailrec private def closeTo(size: Int): Unit =
    if open.size > size then
      close(None)
      closeTo(size)

  /** Ends the innermost element, at `end` of the source if a tag of its own ends it. */
  private def close(end: Option[Int]): Unit =
    val closed = open.remove(open.size - 1)
    depths(closed.element.ordinal).dropRightInPlace(1): Unit
    closed.border.foreach(borders.remove)
    // An item in no list has the holder of what is around it.
    if closed.holder != holderOf then
      closed.holder.foreach:
        case item: OpenItem => item.close(end)
        case list: OpenList => closeList(list, end)

  private def closeList(list: OpenList, end: Option[Int]): Unit =
    val made = list.made(end)
    list.outer match
      case Some(item: OpenItem) => item.add(made)
      // One that stands right in another list is in no item of it.
      case outer =>
        done += made
        outer.foreach:
          case around: OpenList => around.goesOnTo(made.span.end)
          case _                => ()

  /** What is open: an `element`, and the list or the item that has the text in it. */
  private final class Open(
      val element: Element,
      val holder: Option[Holder],
      val border: Option[Int]
  )

  private sealed trait Holder:
    /** A `table` stands in it. */
    def hold(table: Span): Unit

  // scalafix:off DisableSyntax.var
  /** A list that is not closed yet, begun by `tag` in `outer`. */
  private final class OpenList(tag: ListTag.Begin, kind: ListKind, val outer: Option[Holder])
      extends Holder:
    private val items = Vector.newBuilder[ListItem]
    private var last = if tag.isHtml then lines.after(tag.until - 1) else lines.place(tag.start)

    def begin(item: ListTag.Begin): OpenItem = OpenItem(item, this)

    def add(item: ListItem): Unit =
      items += item
      goesOnTo(item.span.end)

    def hold(table: Span): Unit = goesOnTo(table.end)

    def goesOnTo(end: Int): Unit = last = last.max(end)

    def made(end: Option[Int]): WikiList =
      val span = Span(lines.place(tag.start), end.filter(_ => tag.isHtml).getOrElse(last))
      WikiList(span, kind, items.result(), tag.isHtml)

  /** An item of `list` that is not closed yet, begun by `tag`. */
  private final class OpenItem(tag: ListTag.Begin, list: OpenList) extends Holder:
    private val lists = Vector.newBuilder[WikiList]
    private val tables = Vector.newBuilder[Span]
    private val start = lines.after(tag.until - 1)
    private var textEnd = start
    private var last = start

    /** Its text goes on from `from` until `until`, without the blanks at the end and what is gone
      * there: the categories of the page stand behind its last item.
      */
    def read(from: Int, until: Int): Unit =
      val end = (until - 1 to from by -1).find(at => !Blanks.isBlank(text.charAt(at)))
      end.foreach: at =>
        textEnd = lines.after(at)
        last = textEnd

    def add(one: WikiList): Unit =
      lists += one
      last = last.max(one.span.end)

    def hold(table: Span): Unit = tables += table

    def close(end: Option[Int]): Unit =
      list.add(
        ListItem(
          source,
          Span(lines.place(tag.start), end.filter(_ => tag.isHtml).getOrElse(last)),
          Span(start, textEnd),
          tag.element == Element.Term,
          lists.result(),
          tables.result()
        )
      )
  // scalafix:on DisableSyntax.var

/** `tables` in the order in which they begin. */
private final class TablesByStart(tables: Vector[Table]):
  private val starts = tables.map(_.span.start)

  /** Those that begin from `from` until `until`. */
  def within(from: Int, until: Int): Vector[Table] =
    tables.slice(placeOf(from), placeOf(until))

  private def placeOf(start: Int): Int = starts.search(start) match
    case Searching.Found(at)          => at
    case Searching.InsertionPoint(at) => at

private[wikitext] object ListReader:

  /** The place of an element that is not open. */
  private val Nowhere = -1

  /** What keeps in all that is in it, and what keeps in its `<li>`s. */
  private val KeepersOfAll = Vector(Element.Table, Element.Cell)
  private val KeepersOfEntries = KeepersOfAll ++ Vector(Element.Bullets, Element.Numbers)

  /** The items that a new one ends, `same` as it, and what keeps them open around it: any other
    * element but a `<div>`.
    */
  private final class ItemsEnded(val same: Vector[Element]):
    val keepers: Vector[Element] =
      Element.values.toVector.filterNot(one => one == Element.Division || same.contains(one))

  private val Entries = ItemsEnded(Vector(Element.Entry))
  private val Definitions = ItemsEnded(Vector(Element.Term, Element.Description))

  /** Whether a tag of `element` is no text of the item in which it stands. */
  private def isOfLists(element: Element): Boolean =
    Element.Items(element) || Element.Lists.contains(element)

  /** In which order tags at one place are taken. The line of a mark ends what the line above began
    * before the cell around it ends, but behind a table that ended there.
    */
  private object Rank:
    private val TableEnd = 0
    private val Begin = 1
    val Marks: Int = 2
    private val CellEnd = 3
    val Html: Int = 4

    def of(tag: ListTag.Border): Int =
      if !tag.isEnd then Begin else if tag.element == Element.Table then TableEnd else CellEnd

  /** The lists of `document` that stand in no item of another one, in the order of the text, also
    * those in tags that hold wikitext. A list in an argument of a call is none of them: only the
    * call knows what it does with it.
    */
  def read(document: Document): Vector[WikiList] =
    if !ListLines.mayHoldMarks(document.source) && HtmlList.findFirstIn(document.source).isEmpty
    then Vector.empty
    else
      val found = Vector.newBuilder[WikiList]
      lazy val colons = TermColons(document.syntax.protocols)
      lazy val tables = TablesByStart(document.tables)
      val left = mutable.Stack((document.nodesWithoutLinks, Option.empty[String]))
      while left.nonEmpty do
        val (nodes, holder) = left.pop()
        found ++= ListReader(document, nodes, holder, colons, tables).lists()
        SourceLines
          .flat(nodes)
          .foreach:
            case Node.Extension(_, tag, _, children) if children.nonEmpty =>
              left.push((children, Some(tag))): Unit
            case _ => ()
      found.result().sortBy(_.span.start)

  /** What a text with a tag of a list has; a comment may stand in the name. */
  private val HtmlList = "(?i)<(?:[uod]l|[uod]?<)".r
