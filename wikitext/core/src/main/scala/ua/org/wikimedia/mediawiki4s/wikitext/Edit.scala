package ua.org.wikimedia.mediawiki4s.wikitext

/** Pieces of a page's source, each with the text to put in its place. Only [[TemplateCall.set]] and
  * [[TemplateCall.remove]] make one, and only [[Document.edited]] of the document whose call it was
  * puts it in: any other refuses it, one parsed from the same text too. It does not keep the
  * document. Two edits are equal only when they are the same one.
  */
final class Edit private[wikitext] (
    private[wikitext] val madeFor: Document.Mark,
    val changes: Vector[Edit.Change]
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
    if overlap(changes) then refuse("two edits change the same place")
    if addTwice(page, changes) then refuse("two edits add a parameter of one name to the same call")
    put(inPlaceOfRemoved(changes), page.source)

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

  /** Whether two of `changes`, which are in the order of the text, share a character. Texts added
    * at one place share none.
    */
  private def overlap(changes: Vector[Change]): Boolean =
    changes.zip(changes.drop(1)).exists((one, next) => next.span.start < one.span.end)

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
