package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

/** Pieces of a page's source, each with the text to put in its place. Only [[TemplateCall.set]],
  * [[TemplateCall.remove]], [[TableCell.set]], [[TableRow.remove]] and [[Table.addRow]] make one,
  * and only [[Document.edited]] of the document whose call or table it was puts it in: any other
  * refuses it, one parsed from the same text too. It does not keep the document. Two edits are
  * equal only when they are the same one.
  *
  * @param part
  *   what of the page it changes
  */
final class Edit private[wikitext] (
    private[wikitext] val madeFor: Document.Mark,
    val changes: Vector[Edit.Change],
    private[wikitext] val part: Edit.Part = Edit.Part.Call
):

  /** Whether the page has to be read again once it is changed. */
  private[wikitext] def isOfTable: Boolean = part != Edit.Part.Call

  /** How many changes it has, and nothing of the page or of the new values. */
  override def toString: String =
    if changes.size == 1 then "Edit(1 change)" else s"Edit(${changes.size} changes)"

object Edit:

  /** `text` in the place of `span`; an empty span adds the text there. */
  final case class Change(span: Span, text: String)

  /** What an edit changes. A row has a `name` for people, for its place is none of a cell. */
  private[wikitext] enum Part:
    case Call, Cell
    case OldRow(name: String)

    /** In the table that begins at `table` of the page; `row` tells how the new text reads. */
    case NewRow(name: String, table: Int, row: RowShape)

  private[wikitext] object Part:

    def isNewRow(part: Part): Boolean = part match
      case _: NewRow => true
      case _         => false

    def isRow(part: Part): Boolean = part match
      case Call | Cell          => false
      case _: (OldRow | NewRow) => true

  /** A change and what it is made in. */
  private[wikitext] final case class Made(change: Change, part: Part)

  /** The source of `page` with all `edits`, as [[Document.edited]] tells. */
  private[wikitext] def applied(page: Document, edits: Iterable[Edit]): String =
    val all = edits.toVector
    if !all.forall(_.madeFor eq page.mark) then
      throw IllegalArgumentException(
        "an edit is of another page: a text that is parsed again is another one"
      )
    val made = inOrder(all)
    overlap(made)
      .orElse(setTwice(made))
      .foreach: (one, next) =>
        val names = Vector(one, next).map(nameOf(page, _)).distinct
        refuse(s"two edits change the same place: ${names.mkString(" and ")}")
    if addTwice(page, made) then refuse("two edits add a parameter of one name to the same call")
    val done = inPlaceOfRemoved(made)
    val edited = put(done.map(_.change), page.source)
    if all.exists(_.isOfTable) then checkTables(page, done, edited)
    edited

  private def checkTables(page: Document, made: Vector[Made], edited: String): Unit =
    TableGuard
      .damageBy(page, made, Wikitext.parse(edited, page.syntax))
      .foreach: what =>
        val (fault, first) = atFault(page, made, what)
        throw EditRefusedException(
          EditRefusal.Page,
          s"the change in ${nameOf(page, fault)} would have the page read otherwise elsewhere, " +
            s"first $first"
        )

  /** The change with which the page is first read otherwise, when those that are `made` are put in
    * one after another, and what is then. All of them do `what`. Few are tried, since each is a
    * reading of the page.
    */
  private def atFault(page: Document, made: Vector[Made], what: String): (Made, String) =
    @tailrec def between(right: Int, wrong: Int, what: String): (Made, String) =
      if wrong - right == 1 then (made(right), what)
      else
        val middle = (right + wrong) >>> 1
        val some = made.take(middle)
        val text = put(some.map(_.change), page.source)
        TableGuard.damageBy(page, some, Wikitext.parse(text, page.syntax)) match
          case Some(found) => between(right, middle, found)
          case None        => between(middle, wrong, what)
    between(0, made.size, what)

  /** Where `made` is, for people. */
  private def nameOf(page: Document, made: Made): String = made.part match
    case Part.OldRow(name)       => name
    case Part.NewRow(name, _, _) => name
    case Part.Call | Part.Cell   =>
      page.tablePlaces.nameAt(made.change.span).getOrElse("a call outside of the tables")

  private def refuse(why: String): Nothing = throw EditRefusedException(EditRefusal.Overlap, why)

  /** A parameter that is added where the last one is removed takes its place, line and all: with a
    * line of its own it would add one to the parameter before it.
    */
  private[wikitext] def inPlaceOfRemoved(all: Vector[Made]): Vector[Made] =
    val before = None +: all.map(Some(_))
    before
      .zip(all)
      .map: (last, made) =>
        val change = made.change
        val isInPlace = last.exists: last =>
          last.change.text.isEmpty && last.change.span.end == change.span.end
        if isInPlace && made.part == Part.Call then
          made.copy(change = change.copy(text = change.text.dropWhile(Blanks.isBlank)))
        else made

  /** The changes of `edits` in the order of the text, those at one place as they were given. */
  private[wikitext] def inOrder(edits: Vector[Edit]): Vector[Made] =
    edits
      .flatMap(edit => edit.changes.map(Made(_, edit.part)))
      .sortBy(made => (made.change.span.start, made.change.span.end))

  /** `source` with `changes`, which are in the order of the text. */
  private[wikitext] def put(changes: Vector[Change], source: String): String =
    val out = StringBuilder()
    val rest = changes.foldLeft(0): (from, change) =>
      out ++= source.substring(from, change.span.start)
      out ++= change.text
      change.span.end
    out ++= source.substring(rest)
    out.result()

  /** Two that are `made` in the order of the text and share a character. Texts added at one place
    * share none.
    */
  private def overlap(made: Vector[Made]): Option[(Made, Made)] =
    made.zip(made.drop(1)).find((one, next) => next.change.span.start < one.change.span.end)

  /** Two that put a text into one cell, which has none, or take one row away. Rows may be added at
    * one place, but not where a text of a cell is, and no text in a cell without one at the very
    * end of a row that goes.
    */
  private def setTwice(made: Vector[Made]): Option[(Made, Made)] =
    val ofTables = made.filter(_.part != Part.Call)
    ofTables
      .zip(ofTables.drop(1))
      .find: (one, next) =>
        val (first, second) = (one.change.span, next.change.span)
        val isInRow = one.part.isInstanceOf[Part.OldRow] && next.part == Part.Cell
        (first == second && !Vector(one, next).map(_.part).forall(Part.isNewRow)) ||
        (isInRow && first.end == second.start)

  /** Whether the parameters added at one place, the end of a call, have a name twice. */
  private def addTwice(page: Document, made: Vector[Made]): Boolean =
    made
      .filter(_.part == Part.Call)
      .map(_.change)
      .filter(change => change.span.start == change.span.end)
      .groupMap(_.span.start)(_.text)
      .values
      .filter(_.size > 1)
      .exists: added =>
        val call = Wikitext.parse(added.mkString("{{t", "", "}}"), page.syntax).templates.headOption
        call.exists(_.repeatsName)
