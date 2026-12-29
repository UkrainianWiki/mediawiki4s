package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import scala.annotation.tailrec
import scala.collection.mutable

import Tables.*

/** The parts of tables, and the tags in each of them. The tags `<col>` and `<colgroup>` are left
  * out: no page can have them.
  */
final private[tidy] class Tables(builder: TreeBuilder, body: BodyTags) extends HtmlTokens.Reader:

  import builder.{formatting, open}

  // scalafix:off DisableSyntax.var
  private var in = In.Body

  /** A `<pre>` was the last tag: a line's end right after it is not of its text. */
  private var isAfterPre = false
  // scalafix:on DisableSyntax.var

  /** Text in a table outside its cells: what becomes of it goes by all of it. */
  private val loose = mutable.ArrayBuffer.empty[String]

  private def inRows: Boolean = in == In.Table || in == In.Rows || in == In.Row

  def text(text: String): Unit =
    val shown = if isAfterPre then text.stripPrefix("\n") else text
    settled()
    if shown.nonEmpty then
      if !inRows then builder.text(shown)
      else if open.top.tag.isFostering then loose += shown
      else builder.fostering(builder.text(shown))

  private def settled(): Unit = isAfterPre = false

  /** What another token than text needs done before it. */
  private def next(): Unit =
    settled()
    if loose.nonEmpty then
      builder.tableText(loose.toVector)
      loose.clear()

  def comment(text: String): Unit =
    next()
    builder.comment(text)

  def style(attributes: Vector[Attribute], text: String): Unit =
    next()
    builder.insert(Tag("style"), attributes): Unit
    if text.nonEmpty then builder.characters(text)
    builder.pop()

  def start(name: String, attributes: Vector[Attribute]): Unit =
    next()
    begin(Tag(name), attributes)
    isAfterPre = name == "pre"

  def end(name: String): Unit =
    next()
    finish(name)

  def finished(): Unit = next()

  @tailrec private def begin(tag: Tag, attributes: Vector[Attribute]): Unit =
    val name = tag.name
    in match
      case In.Cell if Parts(name) =>
        if open.isInTable("td") || open.isInTable("th") then
          closeCell()
          begin(tag, attributes)
      case In.Caption if Parts(name) =>
        if open.isInTable("caption") then
          closeCaption()
          begin(tag, attributes)
      case In.Body | In.Cell | In.Caption =>
        body.start(tag, attributes)
        if name == "table" then in = In.Table
      case In.Row if name == "td" || name == "th" =>
        backTo(RowEnds)
        builder.insert(tag, attributes): Unit
        in = In.Cell
        formatting.mark()
      case In.Row if Parts(name) =>
        if open.isInTable("tr") then
          closeRow()
          begin(tag, attributes)
      case In.Rows if name == "tr" =>
        backTo(RowsEnds)
        builder.insert(tag, attributes): Unit
        in = In.Row
      case In.Rows if name == "td" || name == "th" =>
        backTo(RowsEnds)
        builder.insert(Tag("tr"), Vector.empty): Unit
        in = In.Row
        begin(tag, attributes)
      case In.Rows if Parts(name) =>
        if Groups.exists(open.isInTable) then
          closeRows()
          begin(tag, attributes)
      case In.Table if name == "caption" =>
        backTo(TableEnds)
        formatting.mark()
        in = In.Caption
        builder.insert(tag, attributes): Unit
      case In.Table if Groups(name) =>
        backTo(TableEnds)
        builder.insert(tag, attributes): Unit
        in = In.Rows
      case In.Table if Parts(name) =>
        backTo(TableEnds)
        builder.insert(Tag("tbody"), Vector.empty): Unit
        in = In.Rows
        begin(tag, attributes)
      case In.Table | In.Rows | In.Row if name == "table" =>
        if open.isInTable(name) then
          closeTable()
          begin(tag, attributes)
      case In.Table | In.Rows | In.Row => builder.fostering(body.start(tag, attributes))

  @tailrec private def finish(name: String): Unit = in match
    case In.Cell if name == "td" || name == "th" =>
      if open.isInTable(name) then
        builder.closeImplied()
        builder.popThrough(name)
        formatting.clear()
        in = In.Row
    case In.Cell if Parts(name) || name == "table" =>
      if name != "caption" && open.isInTable(name) then
        closeCell()
        finish(name)
    case In.Caption if name == "caption" || name == "table" =>
      if open.isInTable("caption") then
        builder.closeImplied()
        closeCaption()
        if name == "table" then finish(name)
    case In.Body | In.Cell | In.Caption            => if !Parts(name) then body.end(name)
    case In.Row if name == "tr"                    => if open.isInTable(name) then closeRow()
    case In.Row if name == "table" || Groups(name) =>
      if open.isInTable("tr") && open.isInTable(name) then
        closeRow()
        finish(name)
    case In.Rows if Groups(name)     => if open.isInTable(name) then closeRows()
    case In.Table | In.Rows | In.Row =>
      if name == "table" then { if open.isInTable(name) then closeTable() }
      else if !Parts(name) then builder.fostering(body.end(name))

  private def backTo(names: Set[String]): Unit = builder.popTo(element => names(element.tag.name))

  private def closeCell(): Unit =
    builder.closeImplied()
    formatting.clear()
    in = In.Row

  private def closeCaption(): Unit =
    builder.popThrough("caption")
    formatting.clear()
    in = In.Table

  private def closeRow(): Unit =
    backTo(RowEnds)
    builder.pop()
    in = In.Rows

  private def closeRows(): Unit =
    backTo(RowsEnds)
    builder.pop()
    in = In.Table

  private def closeTable(): Unit =
    builder.popThrough("table")
    in = open.ofTable.fold(In.Body): element =>
      element.tag.name match
        case "td" | "th" => In.Cell
        case "tr"        => In.Row
        case "caption"   => In.Caption
        case "table"     => In.Table
        case _           => In.Rows

private[tidy] object Tables:

  private enum In:
    case Body, Table, Caption, Rows, Row, Cell

  private val Groups = Set("tbody", "tfoot", "thead")
  private val Parts = Groups ++ Set("caption", "td", "th", "tr")
  private val RowEnds = Set("tr")
  private val RowsEnds = Groups
  private val TableEnds = Set("table")
