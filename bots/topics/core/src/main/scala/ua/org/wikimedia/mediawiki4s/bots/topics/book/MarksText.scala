package ua.org.wikimedia.mediawiki4s.bots.topics.book

/** Changes the text of `marks.tsv` by one mark. Every other line, comments and blank ones among
  * them, a byte-order mark and the kind of line breaks stay as they are.
  */
private[topics] object MarksText:

  private val ByteOrderMark = "\uFEFF"
  private val Break = "\n"
  private val Tab = "\t"
  private val CarriageReturn = "\r"

  /** `text` with `mark`: in the place of the line that speaks of the same link or categories, else
    * as the last line. A text that has the mark is given back.
    */
  def withMark(text: String, mark: Mark, wiki: WikiFile): String =
    val end = if text.contains(CarriageReturn + Break) then CarriageReturn + Break else Break
    val held = lines(text)
    val marks = held.map(read(_, wiki))
    if marks.contains(Some(mark)) then text
    else
      val at = marks.indexWhere(_.exists(Rulebook.subject(_) == Rulebook.subject(mark)))
      if at >= 0 then joined(text, held.updated(at, line(mark, wiki) + end))
      else
        val open = held.lastOption.exists(!_.endsWith(Break))
        joined(text, held ++ Option.when(open)(end) :+ (line(mark, wiki) + end))

  /** `text` without the line of `mark`. */
  def without(text: String, mark: Mark, wiki: WikiFile): String =
    joined(text, lines(text).filterNot(read(_, wiki).contains(mark)))

  /** The lines with their breaks, without the byte-order mark. Only a line feed ends one, as for
    * the reader of the file.
    */
  private def lines(text: String): Vector[String] =
    text.stripPrefix(ByteOrderMark).split(s"(?<=$Break)").toVector.filter(_.nonEmpty)

  /** The mark's line, its categories with the wiki's own prefix, as a person writes them. */
  private def line(mark: Mark, wiki: WikiFile): String =
    val canonical = s"${WikiFile.CanonicalPrefix}:"
    val cells = mark.claim.split(Tab, -1).map { cell =>
      if cell.startsWith(canonical) then s"${wiki.prefix}:${cell.stripPrefix(canonical)}"
      else cell
    }
    cells.mkString(Tab) + mark.line.stripPrefix(mark.claim)

  private def joined(text: String, lines: Vector[String]): String =
    val start = if text.startsWith(ByteOrderMark) then ByteOrderMark else ""
    start + lines.mkString

  private def read(line: String, wiki: WikiFile): Option[Mark] =
    Mark.read(line.stripSuffix(Break), wiki).toOption
