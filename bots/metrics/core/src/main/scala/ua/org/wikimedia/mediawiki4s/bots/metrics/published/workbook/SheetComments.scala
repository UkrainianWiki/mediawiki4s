package ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook

/** A comment as the file has it. */
private[published] final case class CellComment(at: CellRef, text: String)

/** The comments of one sheet. A file has them as `notes`, by the `authors`, and may have the
  * `threads` of newer programs beside these, for which the notes are only placeholders.
  */
private[published] final case class SheetComments(
    authors: Vector[String],
    notes: Vector[CellComment],
    threads: Vector[CellComment]
):

  /** Everybody whom these comments tell to be an author. */
  def names: Vector[String] =
    authors.filterNot(_.startsWith(SheetComments.ThreadAuthor)) ++
      notes.flatMap(note => CommentText.signers(note.text))

  /** The comments as they are shown, a cell's in the file's order, one below the other. */
  def texts(people: ListedPeople): Map[CellRef, String] =
    def byCell(comments: Vector[CellComment]) =
      comments
        .map(comment => comment.copy(text = CommentText.shown(comment.text, people)))
        .filter(_.text.nonEmpty)
        .groupMap(_.at)(_.text)
        .view
        .mapValues(_.mkString("\n"))
        .toMap
    byCell(notes) ++ byCell(threads)

private[published] object SheetComments:

  /** What the author of a placeholder begins with, before the thread's id. */
  private val ThreadAuthor = "tc="

  def read(parts: WorkbookParts, part: String): SheetComments =
    val links = parts.links(part)
    val notes = links.filter(_.kind == "comments").map { link =>
      PartXml.read(parts.take(link.part), "comments")(notesOf(_, parts.things))
    }
    val threads = links.filter(_.kind == "threadedComment").flatMap { link =>
      PartXml.read(parts.take(link.part), "ThreadedComments")(commentsOf(_, parts.things)(_.text()))
    }
    SheetComments(notes.flatMap(_.authors), notes.flatMap(_.notes), threads)

  /** A name as the file has it, and as it reads where some of its characters are codes: a comment
    * may have either.
    */
  def namesIn(text: String): Vector[String] = Vector(text, PartXml.plain(text)).distinct

  private def notesOf(xml: PartXml, things: Allowance): SheetComments =
    xml.children(SheetComments(Vector.empty, Vector.empty, Vector.empty)) {
      case (before, "authors") =>
        before.copy(authors = xml.children(before.authors) { (authors, _) =>
          things.take(1)
          authors ++ namesIn(xml.text())
        })
      case (before, "commentList") =>
        before.copy(notes = before.notes ++ commentsOf(xml, things)(_.richText()))
      case (before, _) =>
        xml.skip()
        before
    }

  /** The comments in a list of notes or of threads, `text` how a comment's text is read there. */
  private def commentsOf(xml: PartXml, things: Allowance)(
      text: PartXml => String
  ): Vector[CellComment] =
    xml.children(Vector.empty[CellComment])((before, _) => before :+ comment(xml, things)(text))

  /** What a comment has: its one text, and where persons are mentioned in it. */
  private final case class Found(text: Option[String], mentions: Vector[Mention])

  private def comment(xml: PartXml, things: Allowance)(text: PartXml => String): CellComment =
    things.take(1)
    val at = CellRef.read(xml.required("ref")).getOrElse(throw damaged)
    val found = xml.children(Found(None, Vector.empty)) {
      case (before, "text") =>
        if before.text.isDefined then throw damaged
        before.copy(text = Some(text(xml)))
      case (before, "mentions") =>
        before.copy(mentions = xml.children(before.mentions) { (mentions, _) =>
          things.take(1)
          val mention = for
            from <- xml.attribute("startIndex").flatMap(_.toIntOption)
            length <- xml.attribute("length").flatMap(_.toIntOption)
          yield Mention(from, length)
          xml.skip()
          mentions ++ mention
        })
      case (before, _) =>
        xml.skip()
        before
    }
    CellComment(at, Mention.hidden(found.text.getOrElse(""), found.mentions))

  private def damaged: Refusal = Refusal(WorkbookError.Damaged)
