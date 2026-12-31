package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.lang.StringBuilder as Written
import java.util.regex.Pattern

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.{Blanks, DefinitionColon}

/** Makes the lists, the paragraphs and the preformatted lines of a page (`BlockLevelPass`). */
private[html] object Blocks:

  def read(text: String): String = Reading().read(text)

  // scalafix:off DisableSyntax.var
  final private class Reading:
    private val out = Written()

    private def write(pieces: String*): Unit = pieces.foreach(out.append)

    /** The marks of the list that is open, with `:` for each `;`. */
    private var last: String = ""
    private var isTermOpen: Boolean = false
    private var paragraph: Paragraph = Paragraph.None
    private var pending: Pending = Pending.None
    private var isInPre: Boolean = false

    /** Whether a tag has begun after which text is in no paragraph. */
    private var isInBlock: Boolean = false
    private var isInQuotation: Boolean = false

    /** The text of a line in which no other term ends, so that nobody looks again. */
    private var withoutColon: String = ""
    // scalafix:on DisableSyntax.var

    def read(text: String): String =
      @tailrec def from(at: Int): Unit =
        val end = text.indexOf('\n', at)
        line(text.substring(at, if end < 0 then text.length else end), end < 0)
        if end >= 0 then from(end + 1)
      from(0)
      last.reverseIterator.foreach(closeList)
      if last.nonEmpty && paragraph != Paragraph.None then write("\n")
      closeParagraph(isAtEnd = true)
      out.toString

    private def line(whole: String, isLast: Boolean): Unit =
      val hasTags = whole.indexOf('<') >= 0
      val opensPre = hasTags && PreStart.matcher(whole).find()
      val closesPre = hasTags && PreEnd.matcher(whole).find()
      val marks = if isInPre then "" else whole.substring(0, whole.segmentLength(isMark))
      if !isInPre then isInPre = opensPre
      val text = list(marks, whole.substring(marks.length))
      val shown = if marks.isEmpty then block(text, opensPre, closesPre) else text
      if closesPre then isInPre = false
      if pending == Pending.None then
        if marks.isEmpty then
          write(shown)
          if !isLast || paragraph != Paragraph.None then write("\n")
        else write(Blanks.trimmed(shown))

    private def isMark(char: Char): Boolean = "*#:;".indexOf(char) >= 0

    /** Closes and opens what the `marks` of a line ask for, and gives what is left of its `text`.
      */
    private def list(marks: String, text: String): String =
      val plain = marks.replace(';', ':')
      if marks.nonEmpty || last.nonEmpty then pending = Pending.None
      if marks.nonEmpty && plain == last then
        nextItem(marks.last)
        if marks.last == ';' then text.substring(term(text, 0)) else text
      else if marks.nonEmpty || last.nonEmpty then
        val common = marks.lazyZip(last).takeWhile(_ == _).size
        last.substring(common).reverseIterator.foreach(closeList)
        if common > 0 && marks.length <= common then nextItem(marks.charAt(common - 1))
        if common > 0 && isTermOpen && marks.charAt(common - 1) == ':' then nextItem(':')
        if last.nonEmpty && marks.length > common then write("\n")
        val left = marks
          .substring(common)
          .foldLeft(0): (at, mark) =>
            openList(mark)
            if mark == ';' then term(text, at) else at
        if marks.isEmpty then write("\n")
        last = plain
        text.substring(left)
      else text

    /** Writes the term of `; term : text` that begins at `at` when there is one, and tells where
      * the text begins.
      */
    private def term(text: String, at: Int): Int =
      val colon = if withoutColon eq text then -1 else DefinitionColon.in(text, at)
      if colon < 0 then
        withoutColon = text
        at
      else
        write(Blanks.trimmed(text.substring(at, colon)))
        nextItem(':')
        colon + 1

    private def openList(mark: Char): Unit =
      closeParagraph(isAtEnd = false)
      mark match
        case '*' => write("<ul><li>")
        case '#' => write("<ol><li>")
        case ':' => write("<dl><dd>")
        case _   =>
          write("<dl><dt>")
          isTermOpen = true

    private def nextItem(mark: Char): Unit =
      if mark == '*' || mark == '#' then write("</li>\n<li>")
      else
        write(if isTermOpen then "</dt>\n" else "</dd>\n")
        isTermOpen = mark == ';'
        write(if isTermOpen then "<dt>" else "<dd>")

    private def closeList(mark: Char): Unit =
      mark match
        case '*' => write("</li></ul>")
        case '#' => write("</li></ol>")
        case _   =>
          write(if isTermOpen then "</dt></dl>" else "</dd></dl>")
          isTermOpen = false

    private def closeParagraph(isAtEnd: Boolean): Unit =
      if paragraph != Paragraph.None then
        write("</", paragraph.element, ">")
        if !isAtEnd then write("\n")
      isInPre = false
      paragraph = Paragraph.None

    /** Opens and closes the paragraph around a line without marks, and gives what is shown of it.
      */
    private def block(text: String, opensPre: Boolean, closesPre: Boolean): String =
      val hasTags = text.indexOf('<') >= 0
      val startsBlock = hasTags && BlockStart.matcher(text).find()
      val endsBlock = hasTags && BlockEnd.matcher(text).find()
      if startsBlock || endsBlock then
        pending = Pending.None
        // In a `<pre>` only the line that opened it closes the paragraph.
        if !isInPre || opensPre then closeParagraph(isAtEnd = false)
        if opensPre && !closesPre then isInPre = true
        quotation(text)
        isInBlock = !endsBlock
        text
      else if isInBlock || isInPre then text
      else if isPreformatted(text) then
        if paragraph != Paragraph.Pre then
          pending = Pending.None
          closeParagraph(isAtEnd = false)
          write("<pre>")
          paragraph = Paragraph.Pre
        text.substring(1)
      else
        if hasTags && StyleLine.matches(text) then
          if pending != Pending.None then
            closeParagraph(isAtEnd = false)
            pending = Pending.None
        else if Blanks.trimmed(text).isEmpty then emptyLine()
        else if pending != Pending.None then
          write(pending.tags)
          pending = Pending.None
          paragraph = Paragraph.P
        else if paragraph != Paragraph.P then
          closeParagraph(isAtEnd = false)
          write("<p>")
          paragraph = Paragraph.P
        text

    private def isPreformatted(text: String): Boolean =
      text.startsWith(" ") && !isInQuotation &&
        (paragraph == Paragraph.Pre || Blanks.trimmed(text).nonEmpty)

    private def emptyLine(): Unit =
      if pending != Pending.None then
        write(pending.tags, "<br />")
        pending = Pending.None
        paragraph = Paragraph.P
      else if paragraph != Paragraph.P then
        closeParagraph(isAtEnd = false)
        pending = Pending.First
      else pending = Pending.Next

    private def quotation(text: String): Unit =
      val tags = Quotation.matcher(text)
      while tags.find() do isInQuotation = tags.group(1).isEmpty

  /** The element that lines without marks stand in. */
  private enum Paragraph(val element: String):
    case None extends Paragraph("")
    case P extends Paragraph("p")
    case Pre extends Paragraph("pre")

  /** What an empty line has left to be written before the next text. */
  private enum Pending(val tags: String):
    case None extends Pending("")
    case First extends Pending("<p>")
    case Next extends Pending("</p><p>")

  private val PreStart = Pattern.compile("(?i)<pre")
  private val PreEnd = Pattern.compile("(?i)</pre")

  /** Tags after which text is in no paragraph. */
  private val BlockStart = Pattern.compile(
    "(?i)<(?:table|h1|h2|h3|h4|h5|h6|pre|p|ul|ol|dl|/(?:td|th)|/?(?:tr|caption|dt|dd|li))\\b"
  )

  /** Tags after which text is in a paragraph again. */
  private val BlockEnd = Pattern.compile(
    "(?i)<(?:/(?:table|h1|h2|h3|h4|h5|h6|pre|p|ul|ol|dl)|td|th" +
      "|/?(?:center|blockquote|div|hr|mw:|aside|figure)|meta property=\"mw:)\\b"
  )

  private val Quotation = Pattern.compile("(?i)<(/?)blockquote[\\s>]")
