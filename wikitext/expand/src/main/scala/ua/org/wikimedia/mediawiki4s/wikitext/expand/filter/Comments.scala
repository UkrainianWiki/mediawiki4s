package ua.org.wikimedia.mediawiki4s.wikitext.expand.filter

import java.lang.StringBuilder as Written

import scala.annotation.tailrec

/** Takes the comments of HTML out of a text as `Sanitizer::removeHTMLcomments` does: each with the
  * blanks around it and one end of a line where it has a line to itself. One that is not closed
  * stays, with all that follows it. What is left on both sides of a comment may make another.
  */
private[wikitext] object Comments:

  private val Open = "<!--"
  private val Close = "-->"

  def removed(text: String): String =
    if text.indexOf(Open) < 0 then text else Removal(text).from(0)

  final private class Removal(text: String):
    private val out = Written(text.length)

    // The blanks last counted in `out`, from and to: comments one after another count them once.
    private var blanksFrom: Int = 0 // scalafix:ok DisableSyntax.var
    private var blanksTo: Int = 0 // scalafix:ok DisableSyntax.var

    /** The text without comments, of which `out` has what stands before `at`. */
    @tailrec def from(at: Int): String =
      val joined = (Open.length - 1 to 1 by -1).find: length =>
        endsWith(Open.substring(0, length)) && text.startsWith(Open.substring(length), at)
      val start = joined.fold(text.indexOf(Open, at))(_ => at)
      val content = if start < 0 then -1 else start + Open.length - joined.getOrElse(0)
      val close = if content < 0 then -1 else text.indexOf(Close, content)
      if close < 0 then out.append(text, at, text.length).toString
      else
        out.append(text, at, start)
        out.setLength(out.length - joined.getOrElse(0))
        from(after(close + Close.length))

    private def endsWith(piece: String): Boolean =
      out.length >= piece.length && out.indexOf(piece, out.length - piece.length) >= 0

    /** Where the text goes on after a comment that ends at `end`. */
    private def after(end: Int): Int =
      val line = blanks(end)
      val before = blanksBefore()
      if before > 0 && out.charAt(before - 1) == '\n' && text.startsWith("\n", line) then
        out.setLength(before)
        line + 1
      else end

    @tailrec private def blanks(at: Int): Int =
      if at < text.length && text.charAt(at) == ' ' then blanks(at + 1) else at

    /** Where the blanks at the end of `out` begin. */
    private def blanksBefore(): Int =
      val isKnown = blanksTo <= out.length
      @tailrec def begin(at: Int): Int =
        if isKnown && at == blanksTo then blanksFrom
        else if at > 0 && out.charAt(at - 1) == ' ' then begin(at - 1)
        else at
      blanksFrom = begin(out.length)
      blanksTo = out.length
      blanksFrom
