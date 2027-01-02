package ua.org.wikimedia.mediawiki4s.wikitext

/** Holds the promise of an edit of a table: outside of the new texts the page reads as before. It
  * knows nothing of the code that makes the edits, only what they put where.
  */
private[wikitext] object TableGuard:

  /** What of `before` reads otherwise in `after`, outside of `changes`; the first is enough. The
    * changes are in the order of the text and share no character. It is told by its sort and place,
    * never by its text.
    */
  def damage(before: Document, changes: Vector[Edit.Change], after: Document): Option[String] =
    val places = ChangedPlaces(changes)
    val isInLine = isInHtml(places, before)
    val readings =
      Vector[Document => Iterator[Seen]](tables, nodes) ++ Option.when(isInLine)(inLines)
    readings.iterator
      .flatMap(read => difference(places, read(before), read(after)))
      .nextOption()
      .orElse:
        val changed = places.replaced.zip(places.written).map(Changed(before, _, after, _))
        val rest = Vector(
          Option.when(isInLine && markGoesOn(changed))(EmphasisName),
          Option.when(isInLine && webLinkGoesOn(before, after, changed))(WebLinkName),
          Option.when(hasNoEnd(changed))("a table without its end"),
          Option.when(endsInLine(before, changed))("a table that ends in HTML"),
          Option.when(isInLine)(looseBehind(before, changed)).flatten,
          Option.when(isInLine && hasOtherLists(before, changed))(ListName),
          Option.when(isIndentOther(before, after, changed))("the indent of a table"),
          Option.when(quotationGoesOn(before, after, changed))("a quotation")
        )
        rest.flatten.headOption

  /** A change with the text that goes, at `old` of `before`, and the new one, at `now` of `after`.
    */
  private final case class Changed(before: Document, old: Span, after: Document, now: Span):

    /** Whether one of the two is as `isMeant` asks. */
    def has(isMeant: String => Boolean): Boolean =
      isMeant(before.text(old)) || isMeant(after.text(now))

  /** A part of a page: its sort, all its places and what else it says. Its `name` is for people. */
  private final case class Seen(sort: Sort, span: Span, inside: Vector[Place], says: Vector[Any])(
      val name: String
  )

  /** A place in a part. What is put in right there stands behind it when the text `begins` there,
    * and else before it.
    */
  private final case class Place(at: Int, begins: Boolean)

  private enum Sort:
    case Table, Loose, Row, Cell, Call, Link, Tag, Heading, Emphasis, WebLink, List, Item

    /** What is put in right at the end of a part of a table is in it, as in `||||`. */
    def takesAtEnd: Boolean = this match
      case Table | Row | Cell => true
      case _                  => false

  private def difference(
      places: ChangedPlaces,
      before: Iterator[Seen],
      after: Iterator[Seen]
  ): Option[String] =
    val was = before.filterNot(isGone(_, places))
    val now = after.filterNot(isBrought(_, places))
    was
      .map(Some(_))
      .zipAll(now.map(Some(_)), None, None)
      .collectFirst:
        case (Some(old), found) if found.isEmpty || moved(old, places) != found => old.name
        case (None, Some(found))                                                => found.name

  /** Whether `seen` goes with a text that is replaced. A line with a call is no part of its own but
    * a piece of a cell, so it may go in part. So may a bold or italic text whose mark goes: without
    * an end it reaches to the end of the line, and [[markGoesOn]] looks at the rest of that.
    */
  private def isGone(seen: Seen, places: ChangedPlaces): Boolean = seen.sort match
    case Sort.Loose    => places.isTouched(seen.span)
    case Sort.Emphasis => places.isReplaced(firstOf(seen.span))
    case _             => places.isReplaced(seen.span)

  private def isBrought(seen: Seen, places: ChangedPlaces): Boolean = seen.sort match
    case Sort.Loose    => places.hasNew(seen.span)
    case Sort.Emphasis => places.isNew(firstOf(seen.span))
    case _             => places.isNew(seen.span)

  private def firstOf(span: Span): Span = Span(span.start, span.start + 1)

  /** `seen` with its places as they are after the changes, `None` when one of them is cut. */
  private def moved(seen: Seen, places: ChangedPlaces): Option[Seen] =
    val points = seen.inside.map(_.at) :+ seen.span.start :+ seen.span.end
    Option.unless(points.exists(places.isCut)):
      val end = if seen.sort.takesAtEnd then places.behind else places.before
      val inside = seen.inside.map: place =>
        place.copy(at = (if place.begins then places.before else places.behind) (place.at))
      seen.copy(span = Span(places.behind(seen.span.start), end(seen.span.end)), inside = inside)(
        seen.name
      )

  // Tables

  private def tables(page: Document): Iterator[Seen] =
    page.tables.iterator.zipWithIndex.flatMap: (table, n) =>
      val name = TablePlaces.table(n)
      val whole =
        Seen(Sort.Table, table.span, attributes(table.attributes), Vector(table.isHtml))(name)
      val caption = table.caption.map(cell(_, TablePlaces.caption(name)))
      val loose = table.loose.iterator.map: span =>
        Seen(Sort.Loose, span, Vector.empty, Vector.empty)(looseIn(name))
      Iterator.single(whole) ++ caption ++ rows(table, name) ++ loose

  private def looseIn(table: String): String = s"a text in no cell of $table"

  private def rows(table: Table, name: String): Iterator[Seen] =
    table.rows.iterator.zipWithIndex.flatMap: (row, r) =>
      val place = TablePlaces.row(r)
      Iterator.single(
        Seen(Sort.Row, row.span, attributes(row.attributes), Vector.empty)(s"$place of $name")
      ) ++ row.cells.iterator.zipWithIndex.map: (one, c) =>
        cell(one, TablePlaces.cell(place, c, name))

  private def cell(cell: TableCell, name: String): Seen =
    val content =
      Vector(Place(cell.content.start, begins = true), Place(cell.content.end, begins = false))
    Seen(
      Sort.Cell,
      cell.span,
      attributes(cell.attributes) ++ content,
      Vector(cell.isHeader, cell.covered)
    )(name)

  /** Those that are not there stand where the text begins. */
  private def attributes(span: Span): Vector[Place] =
    Vector(Place(span.start, begins = true), Place(span.end, begins = true))

  // What stands in the text

  private def nodes(page: Document): Iterator[Seen] = page.all.collect:
    case call: (Node.Template | Node.Parameter) => part(Sort.Call, call.span, "a call")
    case link: Node.Link                        => part(Sort.Link, link.span, "a link")
    case tag: Node.Extension                    => part(Sort.Tag, tag.span, "a tag", tag.tag)
    case one: Node.Heading => part(Sort.Heading, one.span, "a heading", one.level)

  private def part(sort: Sort, span: Span, name: String, says: Any*): Seen =
    Seen(sort, span, Vector.empty, says.toVector)(name)

  // What reaches over the cells of a line

  /** Whether a change is in a cell in HTML, or in one with a tag right behind it. MediaWiki gives
    * each cell with a mark lines of its own, but those in HTML may stand on one line, which it
    * reads as a whole for some marks.
    */
  private def isInHtml(places: ChangedPlaces, page: Document): Boolean =
    page.tables.exists: table =>
      (table.caption ++ table.rows.flatMap(_.cells)).exists: cell =>
        places.isHolder(cell.content) &&
          Vector(cell.span.start, cell.content.end).exists(page.source.startsWith("<", _))

  private def inLines(page: Document): Iterator[Seen] =
    page.emphasis.iterator.map: one =>
      part(Sort.Emphasis, one.span, EmphasisName, one.isBold, one.isItalic)
    ++ page.webLinks.iterator.map(link => part(Sort.WebLink, link.span, WebLinkName))
      ++ lists(page)

  private def lists(page: Document): Iterator[Seen] = allLists(page).flatMap: list =>
    part(Sort.List, list.span, ListName, list.kind, list.isHtml) +:
      list.items.map(item => part(Sort.Item, item.span, "an item of a list", item.isTerm))

  /** Lists in one another may be as many as a line has marks, so no depth takes stack. */
  private def allLists(page: Document): Iterator[WikiList] =
    Iterator.unfold(page.lists.toList):
      case list :: left => Some((list, list.items.flatMap(_.lists).toList ::: left))
      case Nil          => None

  private def hasOtherLists(before: Document, changed: Vector[Changed]): Boolean =
    listGoesOn(changed) || captionGoesOn(changed) || itemGoesOn(before, changed)

  /** Whether a list of marks in a changed text has what stands behind its cell in its last line,
    * where that changes the page. MediaWiki ends the list behind that line: one with a `:` or `;`
    * then ends an indent that is open before it. And in the line of a list it looks for no tag: it
    * does not see that a cell begins behind a caption, and makes no paragraphs there, nor that a
    * quotation begins or ends.
    */
  private def listGoesOn(changed: Vector[Changed]): Boolean =
    def goesOn(page: Document, spans: Vector[Span]): Boolean =
      val starts = spans.map(_.start).toArray
      val open = Indents(page).firstOpen
      val captions = captionsInHtml(page)
      def isMeant(list: WikiList, rest: String): Boolean =
        val at = list.span.start
        captions.hold(Span(at, at)) || Quotation.findFirstIn(rest).isDefined ||
        (list.kind == ListKind.Definitions && open.exists(_ <= at))
      allLists(page)
        .filterNot(_.isHtml)
        .exists: list =>
          spans
            .lift(NodeRow.lastUpTo(starts, list.span.start))
            .filter(list.span.start < _.end)
            .flatMap(behindList(page, list, _))
            .exists(isMeant(list, _))
    changed.headOption.exists: one =>
      goesOn(one.before, changed.map(_.old)) || goesOn(one.after, changed.map(_.now))

  private def captionsInHtml(page: Document): Places = Places:
    TableReader.apart:
      page.tables
        .flatMap(_.caption)
        .map(_.span)
        .filter(at => page.source.charAt(at.start) == '<')

  /** Whether the line of a list in a caption in HTML before it ends in a changed text, and would go
    * on behind it with the other one: as in [[listGoesOn]], the paragraphs of the next cells change
    * with that.
    */
  private def captionGoesOn(changed: Vector[Changed]): Boolean =
    def endsIn(page: Document, spans: Vector[Span]): Boolean =
      val captions = captionsInHtml(page)
      val places = Places(spans)
      page.lists
        .filterNot(_.isHtml)
        .map(_.span)
        .filter: list =>
          val at = Span(list.start, list.start + 1)
          captions.hold(at) && !places.hold(at)
        .map(list => page.source.indexOf('\n', list.end))
        .exists(end => end >= 0 && places.hold(Span(end, end + 1)))
    val (parted, joined) = changed
      .filter(one => hasLineEnd(one.before, one.old) != hasLineEnd(one.after, one.now))
      .partition(one => hasLineEnd(one.after, one.now))
    parted.headOption.exists(one => endsIn(one.after, parted.map(_.now))) ||
    joined.headOption.exists(one => endsIn(one.before, joined.map(_.old)))

  /** Whether a text in a table in HTML in the line of an item gets or loses the end of a line, or
    * other lists: MediaWiki ends the item there, but the HTML goes on with it behind the table.
    */
  private def itemGoesOn(before: Document, changed: Vector[Changed]): Boolean =
    def linesOf(page: Document, span: Span): (Boolean, Vector[String]) =
      val marks = page.text(span).split('\n').drop(1).map(_.takeWhile(ListMarks.contains(_)))
      (hasLineEnd(page, span), marks.filter(_.nonEmpty).toVector)
    def withBlanks(page: Document, span: Span): Span =
      val behind = page.source.lastIndexWhere(!_.isWhitespace, span.start - 1) + 1
      span.copy(start = behind)
    val meant = changed
      .filter: one =>
        linesOf(one.before, withBlanks(one.before, one.old)) !=
          linesOf(one.after, withBlanks(one.after, one.now))
      .map(one => withBlanks(one.before, one.old).start)
    meant.nonEmpty && {
      val ends = before.source.indices.filter(before.source.charAt(_) == '\n').toArray
      def firstLine(item: Span): Span =
        val end = ends.lift(NodeRow.lastUpTo(ends, item.start) + 1)
        Span(item.start, end.fold(item.end)(math.min(_, item.end)))
      val items = allLists(before).filterNot(_.isHtml).flatMap(_.items)
      val lines = Places(TableReader.apart(items.map(item => firstLine(item.span)).toVector))
      meant.exists(at => lines.hold(Span(at - 1, at)))
    }

  private def hasLineEnd(page: Document, span: Span): Boolean = page.text(span).contains('\n')

  /** What stands behind `span` in the last line of `list`, which begins there, if that line goes on
    * behind it.
    */
  private def behindList(page: Document, list: WikiList, span: Span): Option[String] =
    val isWhole = list.span.end <= span.end && page.source.startsWith("\n", list.span.end)
    Option.unless(isWhole):
      val end = page.source.indexOf('\n', span.end)
      page.text(Span(span.end, if end < 0 then page.source.length else end))

  /** Whether a mark of bold or italic text without an end in a changed text has others behind it in
    * its line, or a tag for the same: then the HTML ends and begins texts there otherwise, as it
    * ends such a text at the end of the line.
    */
  private def markGoesOn(changed: Vector[Changed]): Boolean =
    def goesOn(page: Document, spans: Vector[Span]): Boolean =
      val starts = spans.map(_.start).toArray
      val (italic, bold) = (beginsOf(page, "i"), beginsOf(page, "b"))
      page.emphasis.exists: one =>
        spans
          .lift(NodeRow.lastUpTo(starts, one.span.start))
          .exists: span =>
            one.span.start < span.end && span.end < one.span.end &&
              (Vector(page.marks) ++ Option.when(one.isItalic)(italic) ++ Option.when(one.isBold)(
                bold
              ))
                .exists(_.in(span.end, one.span.end).nonEmpty)
    changed.headOption.exists: one =>
      goesOn(one.before, changed.map(_.old)) || goesOn(one.after, changed.map(_.now))

  private def beginsOf(page: Document, tag: String): Places =
    Places(page.tags.filter(one => one.name == tag && !one.isEnd).map(_.span))

  /** Whether a link to the web that one cell of a line begins has another end in the next ones. */
  private def webLinkGoesOn(
      before: Document,
      after: Document,
      changed: Vector[Changed]
  ): Boolean =
    val meant = changed.filter(_.has(_.exists("[]\n".contains(_))))
    meant.nonEmpty && {
      val (was, is) = (OpenWebLinks(before), OpenWebLinks(after))
      meant.exists: one =>
        val isOtherEnd = was.isOpen(one.old.start) &&
          before.text(one.old).contains(']') != after.text(one.now).contains(']')
        val goesOn = was.isOpen(one.old.end) != is.isOpen(one.now.end)
        isOtherEnd || (goesOn && was.hasEndBehind(one.old.end))
    }

  /** The text in no cell of a table in HTML, or its caption where that stands behind cells, that
    * has other lines before it than it had. In a line with a tag of a cell or a block MediaWiki
    * begins or ends the paragraphs of the next ones.
    */
  private def looseBehind(before: Document, changed: Vector[Changed]): Option[String] =
    def isList(text: String): Boolean = text.headOption.exists(ListMarks.contains(_))
    def isMeant(one: Changed): Boolean =
      one.has(_.exists(char => char == '\n' || char == '<')) ||
        isList(one.before.text(one.old)) != isList(one.after.text(one.now))
    val meant = changed.filter(isMeant).map(_.old.end)
    val ends = meant.toArray
    def nameOf(table: Table, n: Int): Option[String] =
      val name = TablePlaces.table(n)
      val cells = table.rows.flatMap(_.cells).map(_.span.start).toArray
      // behind a change in the table, with no cell between the two
      def isNext(place: Int): Boolean = meant
        .lift(NodeRow.lastUpTo(ends, place))
        .exists: from =>
          from > table.span.start &&
            cells.lift(NodeRow.lastUpTo(cells, place - 1)).forall(_ < from)
      table.loose
        .collectFirst { case span if isNext(span.start) => looseIn(name) }
        .orElse:
          table.caption.collect:
            case caption if isNext(caption.span.start) => s"a caption behind the cells of $name"
    before.tables.iterator.zipWithIndex
      .filter((table, _) => table.isHtml && (table.loose.nonEmpty || table.caption.nonEmpty))
      .flatMap(nameOf)
      .nextOption()

  /** Whether a change puts a line's end before the `</table>` that ends a table of marks, or takes
    * one: in the line of a mark MediaWiki splits the text behind that tag too.
    */
  private def endsInLine(before: Document, changed: Vector[Changed]): Boolean =
    val meant = changed.filter(_.has(_.contains('\n'))).map(_.old.end)
    val starts = meant.toArray
    meant.nonEmpty && before.tables.exists: table =>
      !table.isHtml && before.tablePlaces.endsWithTag(table.span) &&
        meant
          .lift(NodeRow.lastUpTo(starts, table.span.end))
          .exists: from =>
            from > table.span.start &&
              !before.tablePlaces.hasLineEnd(Span(from, table.span.end))

  // What holds for the rest of the page

  /** Whether a table without its end goes or comes: what ends the one around it ends it too, and
    * MediaWiki then gives that one a row more.
    */
  private def hasNoEnd(changed: Vector[Changed]): Boolean =
    def isOpen(page: Document, spans: Vector[Span]): Boolean =
      val starts = spans.map(_.start).toArray
      page.tables.exists: table =>
        !hasEnd(page, table) &&
          spans.lift(NodeRow.lastUpTo(starts, table.span.start)).exists(table.span.start < _.end)
    changed.headOption.exists: one =>
      isOpen(one.before, changed.map(_.old)) || isOpen(one.after, changed.map(_.now))

  /** Whether the last `{|` before the end of a changed text has another indent than before. By it
    * MediaWiki ends the indent of the table around the text too.
    */
  private def isIndentOther(
      before: Document,
      after: Document,
      changed: Vector[Changed]
  ): Boolean =
    val (was, is) = (Indents(before), Indents(after))
    changed.exists(one => was.at(one.old.end) != is.at(one.now.end))

  private def hasEnd(page: Document, table: Table): Boolean =
    if table.isHtml then page.tablePlaces.endsWithTag(table.span)
    else page.source.charAt(table.span.end - 1) == '}'

  private final class Indents(page: Document):
    private val tables = page.tables.filterNot(_.isHtml)
    private val starts = tables.map(_.span.start).toArray

    def at(place: Int): Int = tables.lift(NodeRow.lastUpTo(starts, place - 1)).fold(0)(of)

    /** Where the first table ends that leaves a part of its indent open. */
    def firstOpen: Option[Int] = tables
      .filter(table => of(table) > (if hasEnd(page, table) then at(table.span.end) else 0))
      .map(_.span.end)
      .minOption

    private def of(table: Table): Int =
      page.text(Span(table.withIndent.start, table.span.start)).count(_ == ':')

  /** Whether other lines than before stand behind a `<blockquote>` without its end: MediaWiki makes
    * no `<pre>` of those among them that begin with a blank, whatever is around the tag.
    */
  private def quotationGoesOn(
      before: Document,
      after: Document,
      changed: Vector[Changed]
  ): Boolean =
    val meant = changed.filter(_.has(Quotation.findFirstIn(_).isDefined))
    meant.nonEmpty && {
      val (was, is) = (Quotations(before), Quotations(after))
      meant.exists(one => was.isOpen(one.old.end) != is.isOpen(one.now.end))
    }

  private final class Quotations(page: Document):
    private val tags = page.tags.filter(_.name == "blockquote")
    private val starts = tags.map(_.span.start).toArray

    def isOpen(place: Int): Boolean =
      tags.lift(NodeRow.lastUpTo(starts, place - 1)).exists(!_.isEnd)

  private val EmphasisName = "a bold or italic text"
  private val ListName = "a list"

  private val ListMarks = "*#:;"
  private val WebLinkName = "a link to the web"
  private val Quotation = "(?i)</?blockquote".r
