package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import scala.util.matching.Regex

/** Reads the comments of one sheet as their texts alone. A file has them as notes, and may have the
  * threads of newer programs beside these, for which the notes are only placeholders.
  */
private[published] object SheetComments:

  /** The comments of the sheet that is `part`, a cell's in the file's order, one below the other.
    */
  def read(parts: WorkbookParts, part: String): Map[CellRef, String] =
    val links = parts.links(part)
    val notes = links.filter(_.kind == "comments").flatMap { link =>
      PartXml.read(parts.take(link.part), "comments")(notesOf(_, parts.things))
    }
    val threads = links.filter(_.kind == "threadedComment").flatMap { link =>
      PartXml.read(parts.take(link.part), "ThreadedComments")(threadsOf(_, parts.things))
    }
    byCell(notes) ++ byCell(threads)

  private final case class Comment(at: CellRef, text: String)

  /** A note as the file has it, `author` its author's number among the file's. */
  private final case class Note(at: CellRef, author: Option[Int], text: String)

  private final case class Notes(authors: Vector[String], all: Vector[Note])

  private def byCell(comments: Vector[Comment]): Map[CellRef, String] =
    comments.filter(_.text.nonEmpty).groupMap(_.at)(_.text).view.mapValues(_.mkString("\n")).toMap

  private def notesOf(xml: PartXml, things: Allowance): Vector[Comment] =
    val read = xml.children(Notes(Vector.empty, Vector.empty)) {
      case (before, "authors") =>
        before.copy(authors = xml.children(before.authors) { (authors, _) =>
          things.take(1)
          authors :+ xml.text()
        })
      case (before, "commentList") =>
        before.copy(all = xml.children(before.all) { (notes, _) =>
          things.take(1)
          notes :+ note(xml)
        })
      case (before, _) =>
        xml.skip()
        before
    }
    read.all.map { note =>
      val author = note.author.flatMap(read.authors.lift).map(_.trim).filter(_.nonEmpty)
      Comment(note.at, withoutProgram(author.fold(note.text)(withoutAuthor(note.text, _))))
    }

  private def note(xml: PartXml): Note =
    val at = place(xml)
    val author = xml.attribute("authorId").flatMap(_.toIntOption)
    Note(at, author, textOf(xml)(_.richText()))

  private def threadsOf(xml: PartXml, things: Allowance): Vector[Comment] =
    xml.children(Vector.empty[Comment]) { (before, _) =>
      things.take(1)
      before :+ Comment(place(xml), textOf(xml)(_.text()).trim)
    }

  private def place(xml: PartXml): CellRef =
    CellRef.read(xml.required("ref")).getOrElse(throw Refusal(WorkbookError.Damaged))

  private def textOf(xml: PartXml)(read: PartXml => String): String =
    xml.children("") {
      case (before, "text") => before + read(xml)
      case (before, _)      =>
        xml.skip()
        before
    }

  /** Excel begins a note with its author's name. */
  private def withoutAuthor(text: String, author: String): String =
    text.trim.stripPrefix(s"$author:")

  private val Placeholder = "[Threaded comment]"
  private val PlaceholderEnd = "Comment:"
  private val Reply = "Reply:"

  /** Google Sheets ends each comment of a thread with its author's name, and has a line between
    * two.
    */
  private val Signature = """\n\t-[^\n]*(?=\n----\n|\z)""".r
  private val Between = "\n----\n"

  /** Without what the program that saved the comment wrote into it. */
  private def withoutProgram(text: String): String =
    val typed = text.replace("\r\n", "\n").trim
    val own = typed.indexOf(PlaceholderEnd)
    if typed.startsWith(Placeholder) && own >= 0 then
      typed
        .drop(own + PlaceholderEnd.length)
        .linesIterator
        .map(_.trim)
        .filter(line => line.nonEmpty && line != Reply)
        .mkString("\n")
    else if Signature.findFirstIn(typed).isDefined then
      Signature.replaceAllIn(typed, Regex.quoteReplacement("")).replace(Between, "\n").trim
    else typed
