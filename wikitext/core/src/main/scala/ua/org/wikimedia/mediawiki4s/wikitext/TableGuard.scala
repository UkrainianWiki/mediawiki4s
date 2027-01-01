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
      Vector[Document => Iterator[Seen]](tables, nodes) ++ Option.when(isInLine)(marks)
    readings.iterator
      .flatMap(read => difference(places, read(before), read(after)))
      .nextOption()
      .orElse(Option.when(quotationGoesOn(before, places, after))("a quotation"))
      .orElse(Option.when(isInLine && webLinkGoesOn(before, places, after))(WebLinkName))

  /** A part of a page: its sort, all its places and what else it says. Its `name` is for people. */
  private final case class Seen(sort: Sort, span: Span, inside: Vector[Place], says: Vector[Any])(
      val name: String
  )

  /** A place in a part. What is put in right there stands behind it when the text `begins` there,
    * and else before it.
    */
  private final case class Place(at: Int, begins: Boolean)

  private enum Sort:
    case Table, Loose, Row, Cell, Call, Link, Tag, Heading, Emphasis, WebLink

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
    * a piece of a cell, so it may go in part.
    */
  private def isGone(seen: Seen, places: ChangedPlaces): Boolean =
    if seen.sort == Sort.Loose then places.isTouched(seen.span) else places.isReplaced(seen.span)

  private def isBrought(seen: Seen, places: ChangedPlaces): Boolean =
    if seen.sort == Sort.Loose then places.hasNew(seen.span) else places.isNew(seen.span)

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
      val name = s"table ${n + 1}"
      val whole =
        Seen(Sort.Table, table.span, attributes(table.attributes), Vector(table.isHtml))(name)
      val caption = table.caption.map(cell(_, s"the caption of $name"))
      val loose = table.loose.iterator.map: span =>
        Seen(Sort.Loose, span, Vector.empty, Vector.empty)(s"a text in no cell of $name")
      Iterator.single(whole) ++ caption ++ rows(table, name) ++ loose

  private def rows(table: Table, name: String): Iterator[Seen] =
    table.rows.iterator.zipWithIndex.flatMap: (row, r) =>
      val place = s"row ${r + 1}"
      Iterator.single(
        Seen(Sort.Row, row.span, attributes(row.attributes), Vector.empty)(s"$place of $name")
      ) ++ row.cells.iterator.zipWithIndex.map: (one, c) =>
        cell(one, s"$place, column ${c + 1} of $name")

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

  /** Whether a change is in a cell in HTML. MediaWiki gives each cell of a `{|` lines of its own,
    * but those in HTML may stand on one line, which it reads as a whole for some marks.
    */
  private def isInHtml(places: ChangedPlaces, page: Document): Boolean =
    page.tables.exists: table =>
      (table.caption ++ table.rows.flatMap(_.cells)).exists: cell =>
        places.isHolder(cell.content) && page.source.charAt(cell.span.start) == '<'

  private def marks(page: Document): Iterator[Seen] =
    page.emphasis.iterator.map: one =>
      part(Sort.Emphasis, one.span, "a bold or italic text", one.isBold, one.isItalic)
    ++ page.webLinks.iterator.map(link => part(Sort.WebLink, link.span, WebLinkName))

  /** Whether a link to the web that one cell of a line begins has another end in the next ones. */
  private def webLinkGoesOn(before: Document, places: ChangedPlaces, after: Document): Boolean =
    val changed = changedWith(before, places, after)(_.exists(char => char == '[' || char == ']'))
    changed.nonEmpty && {
      val (was, is) = (OpenWebLinks(before.source), OpenWebLinks(after.source))
      changed.exists: (old, now) =>
        val isOtherEnd = was.isOpen(old.start) &&
          before.text(old).contains(']') != after.text(now).contains(']')
        isOtherEnd || (was.isOpen(old.end) != is.isOpen(now.end) && was.hasEndBehind(old.end))
    }

  /** Whether other lines than before stand behind a `<blockquote>` without its end: MediaWiki makes
    * no `<pre>` of those among them that begin with a blank, whatever is around the tag.
    */
  private def quotationGoesOn(before: Document, places: ChangedPlaces, after: Document): Boolean =
    val changed = changedWith(before, places, after)(Quotation.findFirstIn(_).isDefined)
    changed.nonEmpty && {
      val (was, is) = (quotations(before), quotations(after))
      changed.exists((old, now) => isQuotation(was, old.end) != isQuotation(is, now.end))
    }

  /** The changes, each as the old and the new place, of which one text is as `isMeant` asks. */
  private def changedWith(before: Document, places: ChangedPlaces, after: Document)(
      isMeant: String => Boolean
  ): Vector[(Span, Span)] =
    places.replaced
      .zip(places.written)
      .filter((old, now) => isMeant(before.text(old)) || isMeant(after.text(now)))

  private def quotations(page: Document): Vector[HtmlTag] =
    page.tags.filter(_.name == "blockquote")

  private def isQuotation(tags: Vector[HtmlTag], at: Int): Boolean =
    tags.takeWhile(_.span.start < at).lastOption.exists(!_.isEnd)

  private val WebLinkName = "a link to the web"
  private val Quotation = "(?i)</?blockquote".r
