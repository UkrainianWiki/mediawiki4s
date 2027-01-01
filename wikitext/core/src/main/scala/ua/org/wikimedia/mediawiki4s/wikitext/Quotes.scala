package ua.org.wikimedia.mediawiki4s.wikitext

import java.lang.StringBuilder as Written

import scala.annotation.tailrec
import scala.util.matching.Regex

/** The apostrophes of a line that mean bold and italic (`Parser::doQuotes`). */
private[wikitext] object Quotes:

  private val Italic = 2
  private val Bold = 3
  private val Both = 5

  private val Run = "''++".r

  /** `text` with the tags of each of its lines. */
  def inLines(text: String): String =
    if text.contains("''") then text.split("\n", -1).map(html).mkString("\n") else text

  /** Apostrophes that mean something, from `start` until `end`: bold, italic or both. */
  final case class Mark(start: Int, end: Int, isBold: Boolean, isItalic: Boolean)

  /** Those of `line`, in their order. */
  def marksOf(line: String): Vector[Mark] =
    if !line.contains("''") then Vector.empty
    else
      val runs = Run.findAllMatchIn(line).toVector
      val lengths = runs.map(run => meant(run.matched.length))
      val isUneven = isOdd(lengths.count(_ != Italic)) && isOdd(lengths.count(_ != Bold))
      val shifted = if isUneven then italicMeant(before(line, runs, lengths), lengths) else None
      runs
        .zip(lengths)
        .zipWithIndex
        .map:
          case ((run, length), n) =>
            val counting = if shifted.contains(n) then Italic else length
            Mark(run.end - counting, run.end, counting != Italic, counting != Bold)

  /** Gives `read` the marks of each line of `text` that has some, by their places in `text`, and
    * where the line ends.
    */
  def inEachLine(text: String)(read: (Vector[Mark], Int) => Unit): Unit =
    @tailrec def from(at: Int): Unit =
      val next = text.indexOf("''", at)
      if next >= 0 then
        val start = text.lastIndexOf('\n', next) + 1
        val end = text.indexOf('\n', next) match
          case none if none < 0 => text.length
          case place            => place
        val marks = marksOf(text.substring(start, end))
        read(marks.map(it => it.copy(start = it.start + start, end = it.end + start)), end)
        from(end)
    from(0)

  /** `line` with tags in place of the apostrophes that mean something. */
  def html(line: String): String =
    val marks = marksOf(line)
    if marks.isEmpty then line
    else
      val tags = Tags()
      val end = marks.foldLeft(0): (from, mark) =>
        tags.text(line.substring(from, mark.start))
        tags.mark(mark)
        mark.end
      tags.text(line.substring(end))
      tags.finished()

  private def isOdd(count: Int): Boolean = (count & 1) == 1

  /** What stands before each run, with those of its apostrophes that are text. */
  private def before(text: String, runs: Vector[Regex.Match], lengths: Vector[Int]) =
    (0 +: runs.map(_.end))
      .zip(runs.zip(lengths))
      .map:
        case (from, (run, length)) => text.substring(from, run.end - length)

  /** How many of `length` apostrophes in a row mean something. */
  private def meant(length: Int): Int =
    if length == Bold + 1 then Bold else length.min(Both)

  /** With an uneven number of both, one bold is an apostrophe and an italic: the first after a word
    * of one letter, else after a longer one, else after a blank.
    */
  private def italicMeant(before: Vector[String], lengths: Vector[Int]): Option[Int] =
    val bolds = lengths.indices.filter(lengths(_) == Bold)
    def first(isIt: String => Boolean) = bolds.find(n => isIt(before(n)))
    first(isOneLetter)
      .orElse(first(!_.endsWith(" ")))
      .orElse(bolds.headOption)

  /** Whether `text` ends with a word of one letter, a letter that is one byte to MediaWiki. What
    * stands for a node is none.
    */
  private def isOneLetter(text: String): Boolean =
    text.length > 1 && text.init.last == ' ' && text.last != ' ' &&
      text.last < '\u0080' && text.last != Siblings.Marker

  /** What is open: nothing, one, or both, the outer one first. After five apostrophes it is not
    * known yet which is the outer one ([[Unsettled]]).
    */
  private enum Open:
    case None, InItalic, InBold, ItalicBold, BoldItalic, Unsettled

  /** Writes a line with its tags. */
  final private class Tags:
    private val out = Written()
    private val waiting = Written()
    private var open: Open = Open.None // scalafix:ok DisableSyntax.var

    def text(piece: String): Unit =
      (if open == Open.Unsettled then waiting else out).append(piece): Unit

    def mark(mark: Mark): Unit =
      if !mark.isBold then italic()
      else if !mark.isItalic then bold()
      else both()

    private def italic(): Unit =
      open match
        case Open.None       => write("<i>", Open.InItalic)
        case Open.InBold     => write("<i>", Open.BoldItalic)
        case Open.InItalic   => write("</i>", Open.None)
        case Open.BoldItalic => write("</i>", Open.InBold)
        case Open.ItalicBold => write("</b></i><b>", Open.InBold)
        case Open.Unsettled  => write(s"<b><i>$waiting</i>", Open.InBold)

    private def bold(): Unit =
      open match
        case Open.None       => write("<b>", Open.InBold)
        case Open.InItalic   => write("<b>", Open.ItalicBold)
        case Open.InBold     => write("</b>", Open.None)
        case Open.ItalicBold => write("</b>", Open.InItalic)
        case Open.BoldItalic => write("</i></b><i>", Open.InItalic)
        case Open.Unsettled  => write(s"<i><b>$waiting</b>", Open.InItalic)

    private def both(): Unit =
      open match
        case Open.InBold     => write("</b><i>", Open.InItalic)
        case Open.InItalic   => write("</i><b>", Open.InBold)
        case Open.BoldItalic => write("</i></b>", Open.None)
        case Open.ItalicBold => write("</b></i>", Open.None)
        case Open.Unsettled  => write(s"<i><b>$waiting</b></i>", Open.None)
        case Open.None       =>
          waiting.setLength(0)
          open = Open.Unsettled

    private def write(tags: String, next: Open): Unit =
      out.append(tags)
      open = next

    /** The line with what is open closed. */
    def finished(): String =
      open match
        case Open.None       => ()
        case Open.InBold     => out.append("</b>")
        case Open.InItalic   => out.append("</i>")
        case Open.ItalicBold => out.append("</b></i>")
        case Open.BoldItalic => out.append("</i></b>")
        // PHP takes a `0` for nothing, so it is lost.
        case Open.Unsettled if waiting.isEmpty || waiting.toString == "0" => ()
        case Open.Unsettled => out.append(s"<b><i>$waiting</i></b>")
      out.toString
