package ua.org.wikimedia.mediawiki4s.cli

/** Text layout of a help screen: two columns wrapped to a width, and titled sections. */
object HelpLayout:

  private val Gap = 2
  private val LeftShare = 3

  /** The width of the indent of a section's lines. */
  val IndentWidth: Int = 2
  private val Indent = " " * IndentWidth

  /** `rows` as a left column padded to the longest left cell (at most `width / 3`) and a right
    * column wrapped at word boundaries to the rest of `width`, continuation lines under the first.
    * A left cell wider than the column stands on a line of its own, its text below.
    */
  def columns(rows: Vector[(String, String)], width: Int): Vector[String] =
    val longest = rows.map { case (cell, _) => cell.length }.maxOption.getOrElse(0)
    val left = math.min(longest, width / LeftShare)
    val rightWidth = math.max(1, width - left - Gap)
    val pad = " " * (left + Gap)
    rows
      .flatMap { case (cell, text) =>
        val lines = wrap(text, rightWidth)
        if cell.length > left then cell +: lines.map(pad + _)
        else
          lines.headOption.fold(Vector(cell)) { first =>
            (cell.padTo(left, ' ') + " " * Gap + first) +: lines.tail.map(pad + _)
          }
      }
      .map(_.stripTrailing)

  /** The words of `text` in lines of at most `width`; a longer word has a line of its own. */
  def wrap(text: String, width: Int): Vector[String] =
    text.split("\\s+").toVector.filter(_.nonEmpty).foldLeft(Vector.empty[String]) { (lines, word) =>
      lines.lastOption match
        case Some(last) if last.length + 1 + word.length <= width =>
          lines.init :+ s"$last $word"
        case _ => lines :+ word
    }

  /** A title line followed by the lines, indented. */
  def section(title: String, lines: Vector[String]): Vector[String] =
    title +: lines.map(line => if line.isEmpty then line else Indent + line)
