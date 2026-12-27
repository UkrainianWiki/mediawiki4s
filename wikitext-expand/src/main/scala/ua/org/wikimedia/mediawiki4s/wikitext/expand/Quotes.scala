package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.util.matching.Regex

/** The apostrophes of a text that mean bold and italic (`Parser::doQuotes`). */
private[expand] object Quotes:

  private val Italic = 2
  private val Bold = 3
  private val Both = 5

  private val Run = "''++".r

  /** `text` with a tag in place of each run of apostrophes that means something. Which tag it would
    * be is not told: this is for a text that is asked for without its tags.
    */
  def asTags(text: String): String =
    val runs = Run.findAllMatchIn(text).toVector
    if runs.isEmpty then text
    else
      val lengths = runs.map(run => meant(run.matched.length))
      val isUneven = isOdd(lengths.count(_ != Italic)) && isOdd(lengths.count(_ != Bold))
      val shifted = if isUneven then italicMeant(before(text, runs, lengths), lengths) else None
      val out = StringBuilder()
      val end = runs
        .zip(lengths)
        .zipWithIndex
        .foldLeft(0):
          case (from, ((run, length), n)) =>
            val kept = run.matched.length - length + (if shifted.contains(n) then 1 else 0)
            out ++= text.substring(from, run.start)
            out ++= "'" * kept
            out ++= "<i>"
            run.end
      out ++= text.substring(end)
      out.toString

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

  /** Whether `text` ends with a word of one letter, a letter that is one byte to MediaWiki. */
  private def isOneLetter(text: String): Boolean =
    text.length > 1 && text.init.last == ' ' && text.last != ' ' &&
      text.last < '\u0080'
