package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.lang.StringBuilder as Written

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.Blanks
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.AttributeFilter

/** Reads the tables of a page, `{| … |}`, as tags (`Parser::handleTables`). `unmarked` gives the
  * text of an attribute with what stands behind its marks.
  */
final private[html] class TableMarkup(attributes: AttributeFilter, unmarked: String => String):

  import TableMarkup.*

  def read(text: String): String = if text.contains("{|") then Reading().read(text) else text

  private def written(text: String, element: String): String =
    attributes.written(unmarked(text), element)

  /** The tables of one text. */
  final private class Reading:
    private val out = Written()

    private def write(pieces: String*): Unit = pieces.foreach(out.append)
    private val open = mutable.Stack.empty[Table]

    /** How deep the last table that began stands in a list. */
    private var indent: Int = 0 // scalafix:ok DisableSyntax.var

    def read(text: String): String =
      eachLine(text)
      open
        .popAll()
        .foreach: table =>
          if table.cell.isDefined then write("</td>\n")
          if table.isRowOpen then write("</tr>\n")
          if !table.hasRow then write(EmptyRow, "\n")
          write("</table>\n")
      out.setLength(out.length - 1)
      val whole = out.toString
      if whole == s"<table>\n$EmptyRow\n</table>" then "" else whole

    private def eachLine(text: String): Unit =
      @tailrec def from(at: Int): Unit =
        val end = text.indexOf('\n', at)
        line(text.substring(at, if end < 0 then text.length else end))
        write("\n")
        if end >= 0 then from(end + 1)
      from(0)

    private def line(whole: String): Unit =
      val text = Blanks.trimmed(whole)
      val marks = text.segmentLength(_ == ':')
      val start = text.indexWhere(!isSpace(_), marks)
      if start >= 0 && text.startsWith("{|", start) then
        begin(marks, text.substring(start + "{|".length))
      else
        open.headOption match
          case Some(table) if text.startsWith("|}") => end(table, text.substring("|}".length))
          case Some(table) if text.startsWith("|-") => row(table, text.substring(1))
          case Some(table) if text.startsWith("|+") =>
            cells(table, text.substring("|+".length), "caption")
          case Some(table) if text.startsWith("|") => cells(table, text.substring(1), "td")
          case Some(table) if text.startsWith("!") =>
            cells(table, headed(text.substring(1)), "th")
          case _ => write(whole)

    private def begin(marks: Int, text: String): Unit =
      indent = marks
      write("<dl><dd>".repeat(marks))
      write("<table", written(text, "table"), ">")
      open.push(Table()): Unit

    private def end(table: Table, after: String): Unit =
      closeCell(table)
      if table.isRowOpen then write("</tr>")
      if !table.hasRow then write(EmptyRow)
      write("</table>")
      if indent > 0 then
        // `after` has no blanks at its end.
        write(after, "</dd></dl>".repeat(indent))
      else write(after)
      open.pop(): Unit

    private def row(table: Table, text: String): Unit =
      closeCell(table)
      if table.isRowOpen then write("</tr>")
      table.isRowOpen = false
      table.hasRow = true
      table.ofRow = written(text.dropWhile(_ == '-'), "tr")

    private def closeCell(table: Table): Unit =
      table.cell.foreach(element => write("</", element, ">"))
      table.cell = None

    private def cells(table: Table, text: String, element: String): Unit =
      @tailrec def from(at: Int): Unit =
        val end = text.indexOf("||", at)
        cell(table, text.substring(at, if end < 0 then text.length else end), element)
        if end >= 0 then from(end + "||".length)
      from(0)

    private def cell(table: Table, text: String, element: String): Unit =
      if table.cell.isDefined then
        closeCell(table)
        write("\n")
      if element != "caption" then
        if !table.isRowOpen then write("<tr", table.ofRow, ">\n")
        table.isRowOpen = true
        table.hasRow = true
        table.ofRow = ""
      val bar = text.indexOf('|')
      val before = if bar < 0 then "" else text.substring(0, bar)
      // A `|` in a link or in a text for variants does not end the attributes.
      if bar < 0 || before.contains("[[") || before.contains("-{") then
        write("<", element, ">", Blanks.trimmed(text))
      else
        write("<", element, written(before, element), ">")
        write(Blanks.trimmed(text.substring(bar + 1)))
      table.cell = Some(element)

private[html] object TableMarkup:

  private val EmptyRow = "<tr><td></td></tr>"

  // scalafix:off DisableSyntax.var
  /** A table that is not closed yet: its open cell by the element's name, its row. */
  final private class Table:
    var cell: Option[String] = None
    var isRowOpen: Boolean = false
    var hasRow: Boolean = false

    /** The attributes of the row that has no cell yet. */
    var ofRow: String = ""

  // scalafix:on DisableSyntax.var

  private def isSpace(char: Char): Boolean = " \t\n\u000b\f\r".indexOf(char) >= 0

  /** The text of a line `!…` with each `!!` as `||`, but for those in tags
    * (`StringUtils::replaceMarkup`).
    */
  private def headed(text: String): String =
    val out = Written(text.length)
    @tailrec def from(at: Int): String =
      val open = text.indexOf('<', at)
      val close = if open < 0 then -1 else text.indexOf('>', open)
      if close < 0 then out.append(text.substring(at).replace("!!", "||")).toString
      else
        out.append(text.substring(at, open).replace("!!", "||"))
        out.append(text, open, close + 1)
        from(close + 1)
    if text.contains("!!") then from(0) else text
