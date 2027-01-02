package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

/** The marks of tables as `Parser::handleTables` looks for them. */
private[wikitext] object TableMarks:

  val Start: String = "{|"
  val End: String = "|}"
  val Row: String = "|-"
  val Caption: String = "|+"
  val Cells: String = "||"
  val Headers: String = "!!"

  /** The marks of a cell that is not the first of its line, as MediaWiki sees them: each `|` may be
    * written as `{{!}}`, and comments may stand in one.
    */
  val Seconds: Vector[String] = Vector(Cells, Headers)

  private def isSpace(char: Char): Boolean = " \t\n\u000b\f\r".indexOf(char) >= 0

  /** Where the `{|` stands in the line of `text` from `from`, without blanks there, until `until`:
    * `:` and then blanks may stand before it. -1 for none.
    */
  def startIn(text: String, from: Int, until: Int): Int =
    @tailrec def after(at: Int, skips: Char => Boolean): Int =
      if at < until && skips(text.charAt(at)) then after(at + 1, skips) else at
    val start = after(after(from, _ == ':'), isSpace)
    if start < until && text.startsWith(Start, start) then start else -1

  /** Whether what stands before the first `|` of a cell is a part of its text and no attributes: a
    * link, or a text for the variants of a language, begins in it.
    */
  def isText(before: String): Boolean = before.contains("[[") || before.contains("-{")
