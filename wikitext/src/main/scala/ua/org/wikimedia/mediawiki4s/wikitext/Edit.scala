package ua.org.wikimedia.mediawiki4s.wikitext

/** Pieces of a page's source, each with the text to put in its place. [[TemplateCall.set]] makes
  * one, and [[Document.edited]] of the same document puts it in. It means nothing in any other
  * document, the same page read again after a change included.
  */
final case class Edit(changes: Vector[Edit.Change])

object Edit:

  /** `text` in the place of `span`; an empty span adds the text there. */
  final case class Change(span: Span, text: String)

  /** The source of `page` with all `edits`, as [[Document.edited]] tells. */
  private[wikitext] def applied(page: Document, edits: Iterable[Edit]): String =
    val changes =
      edits.flatMap(_.changes).toVector.sortBy(change => (change.span.start, change.span.end))
    require(changes.forall(change => isIn(page, change.span)), "a change is outside the page")
    require(!overlap(changes), "two edits change the same place")
    require(!addTwice(page, changes), "two edits add a parameter of one name to the same call")
    put(changes, page.source)

  private def put(changes: Vector[Change], source: String): String =
    val out = StringBuilder()
    val rest = changes.foldLeft(0): (from, change) =>
      out ++= source.substring(from, change.span.start)
      out ++= change.text
      change.span.end
    out ++= source.substring(rest)
    out.result()

  private def isIn(page: Document, span: Span): Boolean =
    0 <= span.start && span.start <= span.end && span.end <= page.source.length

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
