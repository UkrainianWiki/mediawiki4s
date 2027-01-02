package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

/** Pieces of a page's source, each with the text to put in its place. Only [[TemplateCall.set]],
  * [[TemplateCall.remove]] and [[TableCell.set]] make one, and only [[Document.edited]] of the
  * document whose call or cell it was puts it in: any other refuses it, one parsed from the same
  * text too. It does not keep the document. Two edits are equal only when they are the same one.
  *
  * @param isOfTable
  *   whether the page has to be read again once it is changed
  */
final class Edit private[wikitext] (
    private[wikitext] val madeFor: Document.Mark,
    val changes: Vector[Edit.Change],
    private[wikitext] val isOfTable: Boolean = false
):

  /** How many changes it has, and nothing of the page or of the new values. */
  override def toString: String =
    if changes.size == 1 then "Edit(1 change)" else s"Edit(${changes.size} changes)"

object Edit:

  /** `text` in the place of `span`; an empty span adds the text there. */
  final case class Change(span: Span, text: String)

  /** The source of `page` with all `edits`, as [[Document.edited]] tells. */
  private[wikitext] def applied(page: Document, edits: Iterable[Edit]): String =
    val made = edits.toVector
    if !made.forall(_.madeFor eq page.mark) then
      throw IllegalArgumentException(
        "an edit is of another page: a text that is parsed again is another one"
      )
    val changes = inOrder(made)
    overlap(changes)
      .orElse(setTwice(made))
      .foreach: (one, next) =>
        val names = Vector(one, next).map(nameOf(page, _)).distinct
        refuse(s"two edits change the same place: ${names.mkString(" and ")}")
    if addTwice(page, changes) then refuse("two edits add a parameter of one name to the same call")
    val done = inPlaceOfRemoved(changes)
    val edited = put(done, page.source)
    if made.exists(_.isOfTable) then checkTables(page, done, edited)
    edited

  private def checkTables(page: Document, changes: Vector[Change], edited: String): Unit =
    TableGuard
      .damage(page, changes, Wikitext.parse(edited, page.syntax))
      .foreach: what =>
        val (fault, first) = atFault(page, changes, what)
        throw EditRefusedException(
          EditRefusal.Page,
          s"the change in ${nameOf(page, fault)} would have the page read otherwise elsewhere, " +
            s"first $first"
        )

  /** The change with which the page is first read otherwise, when `changes` are made one after
    * another, and what is then. All of them do `what`. Few are tried, since each is a reading of
    * the page.
    */
  private def atFault(page: Document, changes: Vector[Change], what: String): (Span, String) =
    @tailrec def between(right: Int, wrong: Int, what: String): (Span, String) =
      if wrong - right == 1 then (changes(right).span, what)
      else
        val middle = (right + wrong) >>> 1
        val some = changes.take(middle)
        TableGuard.damage(page, some, Wikitext.parse(put(some, page.source), page.syntax)) match
          case Some(found) => between(right, middle, found)
          case None        => between(middle, wrong, what)
    between(0, changes.size, what)

  /** Where `place` is, for people. */
  private def nameOf(page: Document, place: Span): String =
    page.tablePlaces.nameAt(place).getOrElse("a call outside of the tables")

  private def refuse(why: String): Nothing = throw EditRefusedException(EditRefusal.Overlap, why)

  /** A parameter that is added where the last one is removed takes its place, line and all: with a
    * line of its own it would add one to the parameter before it.
    */
  private[wikitext] def inPlaceOfRemoved(changes: Vector[Change]): Vector[Change] =
    val before = None +: changes.map(Some(_))
    before
      .zip(changes)
      .map: (last, change) =>
        val isInPlace = last.exists(last => last.text.isEmpty && last.span.end == change.span.end)
        if isInPlace then change.copy(text = change.text.dropWhile(Blanks.isBlank)) else change

  /** The changes of `edits` in the order of the text, those at one place as they were given. */
  private[wikitext] def inOrder(edits: Iterable[Edit]): Vector[Change] =
    edits.flatMap(_.changes).toVector.sortBy(change => (change.span.start, change.span.end))

  private def put(changes: Vector[Change], source: String): String =
    val out = StringBuilder()
    val rest = changes.foldLeft(0): (from, change) =>
      out ++= source.substring(from, change.span.start)
      out ++= change.text
      change.span.end
    out ++= source.substring(rest)
    out.result()

  /** The places of two `changes`, which are in the order of the text, that share a character. Texts
    * added at one place share none.
    */
  private def overlap(changes: Vector[Change]): Option[(Span, Span)] =
    val places = changes.map(_.span)
    places.zip(places.drop(1)).find((one, next) => next.start < one.end)

  /** The same for two of `edits` that put a text into one cell, which has none. */
  private def setTwice(edits: Vector[Edit]): Option[(Span, Span)] =
    val places =
      edits.filter(_.isOfTable).flatMap(_.changes).map(_.span).sortBy(at => (at.start, at.end))
    places.zip(places.drop(1)).find(_ == _)

  /** Whether the parameters added at one place, the end of a call, have a name twice. */
  private def addTwice(page: Document, changes: Vector[Change]): Boolean =
    changes
      .filter(change => change.span.start == change.span.end)
      .groupMap(_.span.start)(_.text)
      .values
      .filter(_.size > 1)
      .exists: added =>
        val call = Wikitext.parse(added.mkString("{{t", "", "}}"), page.syntax).templates.headOption
        call.exists(_.repeatsName)
