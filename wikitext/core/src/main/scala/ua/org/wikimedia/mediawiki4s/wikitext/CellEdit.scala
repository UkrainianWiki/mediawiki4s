package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.Locale

import CellEdit.*

/** Puts `text` in the place of that of `cell`, as [[TableCell.set]] tells. A refusal begins with
  * `what`, a sentence.
  *
  * Whether the text stays one cell is not decided by rules of its own: it is read in a small table
  * with the same mark before and behind it, and [[TableGuard]] compares. That says what is wrong
  * with a text; what it does to the page is looked at when the page is changed.
  */
private[wikitext] final class CellEdit(
    page: Document,
    cell: TableCell,
    content: Part,
    text: String,
    swallowed: Swallowed,
    what: () => String
):

  /** The change, for [[Document.edited]] of `page`. */
  def edit: Edit =
    checkMarks()
    val change = ValuePlace(page).withoutBlanks(content).fold(inEmpty)(replaced)
    checkClosed()
    checkAlone(change)
    checkLines()
    val (before, after) = around(change.span)
    page.surroundings
      .conflict(s"$before${change.text}$after", change.text, content.span.start)
      .foreach(refuse)
    checkLoss(change.span)
    checkOldLines()
    Edit(page.mark, Vector(change), Edit.Part.Cell)

  private def refuse(reason: EditRefusal, why: String): Nothing =
    throw EditRefusedException(reason, s"${what()}: $why")

  // The change

  private def replaced(old: Span): Edit.Change =
    Edit.Change(old, if joinsMarks(old) then Blank else s"${blankAfterMark(old.start)}$text")

  /** Whether nothing would be left between the `|` of the attributes and the next mark of the line.
    * At the beginning of a line `||` is a `|` with no attributes before another one.
    */
  private def joinsMarks(old: Span): Boolean =
    val hasAttributes = mark.length > TableMarks.Cells.length ||
      (mark == TableMarks.Cells && endsLine(cell.span.start - 1))
    text.isEmpty && old == content.span && hasAttributes && mark.endsWith("|") &&
    page.tablePlaces.secondAt(cell.span.end).isDefined

  /** In a cell without a text it stands behind the blanks of its first line, and a blank stays
    * before what follows in the same line. A cell without any has them as the one beside it.
    */
  private def inEmpty: Edit.Change =
    val blanks = Blanks.beforeLineEnd(page.text(content.span)).length
    val inLine = content.span.start + blanks == content.span.end && !endsLine(content.span.end)
    val at = content.span.start + (if inLine && blanks > 1 then blanks - 1 else blanks)
    val beside = Option.when(blanks == 0)(page.tablePlaces.besides(cell)).flatten
    val before = beside.exists(hasBlankBefore) && !text.headOption.exists(Blanks.isBlank)
    val behind = inLine && (blanks == 1 || beside.exists(hasBlankBehind))
    Edit.Change(
      Span(at, at),
      if text.isEmpty then text
      else
        val first = if before then Blank else blankAfterMark(at)
        s"$first$text${if behind then Blank else ""}"
    )

  private def hasBlankBefore(other: TableCell): Boolean =
    page.text(other.content).headOption.contains(' ')

  /** Whether `other` has one before the next mark; the last cell of a line tells nothing of that.
    */
  private def hasBlankBehind(other: TableCell): Boolean =
    val written = page.text(other.content)
    written.lastOption.contains(' ') || (endsLine(other.content.end) && hasBlankBefore(other))

  private def endsLine(place: Int): Boolean =
    page.source.length == place || "\r\n".contains(page.source.charAt(place))

  /** A blank where the text would make another mark of the `|` before it: `|-1` is a row. A call
    * may give such a text.
    */
  private def blankAfterMark(at: Int): String =
    val isRight = content.nodes
      .takeWhile(_.span.start < at)
      .forall:
        case _: (Node.Comment | Node.Ignored) => true
        case _                                => false
    val isMark = shown.startsWith("{{") || shown.headOption.exists(MakesMark.contains(_))
    if isRight && isBar(mark) && isMark then Blank else ""

  private def mark: String = page.text(Span(cell.span.start, content.span.start))

  /** The new text by itself. */
  private lazy val alone: Document = Wikitext.parse(text, page.syntax)

  /** What the page reads of it: without its comments. */
  private lazy val shown: String =
    alone.kept(Part(Span(0, text.length), alone.nodesWithoutLinks))

  /** What stays of the content before and behind `place`. */
  private def around(place: Span): (String, String) = (
    page.text(Span(content.span.start, place.start)),
    page.text(Span(place.end, content.span.end))
  )

  // Checks

  private def checkMarks(): Unit =
    if Surroundings.mayBeMark(text) then
      refuse(EditRefusal.Value, "a mark such as <noinclude> is in the new text")

  private def checkClosed(): Unit =
    val isOpen = alone.all
      .collect { case Node.Text(span) => alone.text(span) }
      .exists(written => written.contains("[[") || written.contains("{{"))
    if isOpen then refuse(EditRefusal.Value, "a bracket in the new text is not closed")
    if hasUnanswered(alone, alone.all) then
      refuse(EditRefusal.Value, "the new text has a call of a name that no page can have")
    val comments = alone.all.collect { case Node.Comment(span) => Blanks.trimmed(alone.text(span)) }
    if !comments.forall(isWhole) then
      refuse(EditRefusal.Value, "a comment in the new text is not closed")

  private def checkAlone(change: Edit.Change): Unit =
    val (before, after) = around(change.span)
    val (start, end) = (s"$beginning$mark$before", s"$after$ending")
    val made = Edit.Change(Span(start.length, start.length + Plain.length), change.text)
    def read(written: String): Document = Wikitext.parse(s"$start$written$end", page.syntax)
    if TableGuard.damage(read(Plain), Vector(made), read(change.text)).isDefined then
      refuse(EditRefusal.Value, "the new text would not be read as that of one cell")

  /** A template gives the ends of lines in its values, and what follows one in the line of the cell
    * is text: a `||` begins no cell there. MediaWiki takes them from the ends of a named value.
    */
  private def checkLines(): Unit =
    if text.contains('\n') && isBeforeCell && hasLines(alone, alone.nodesWithoutLinks) then
      refuse(
        EditRefusal.Value,
        "a call in the new text has the end of a line in a value, and a cell follows in its line"
      )

  /** The same for the old text, without which the next cell, no text any more, would be one. */
  private def checkOldLines(): Unit =
    if page.text(content.span).contains('\n') && isBeforeCell && hasLines(page, content.nodes) then
      refuse(
        EditRefusal.Page,
        "a call in its text has the end of a line in a value, and a cell follows in its line"
      )

  private def isBeforeCell: Boolean =
    val places = page.tablePlaces
    places.isBeforeCell(cell.span.end) ||
    (!isHtml && places.secondAt(cell.span.end).isDefined)

  /** Whether a call in `among`, nodes of `written`, gives the end of a line, and is in no tag. */
  private def hasLines(written: Document, among: Vector[Node]): Boolean =
    val nodes = written.allAmong(among).toVector
    val apart = Places:
      TableReader.apart(nodes.collect { case tag: Node.Extension => tag.span })
    nodes.exists:
      case call: Node.Template =>
        call.arguments.exists(hasLine(written, _)) && !apart.hold(call.span)
      case one: Node.Parameter => one.defaults.exists(hasLine(written, _)) && !apart.hold(one.span)
      case _                   => false

  /** Whether `written` in a cell as this one makes more cells of it or ends its table. A tag is one
    * thing for its line, so the next cell stands on another one.
    */
  private def holdsCells(written: String): Boolean =
    val end = if isHtml then ending else s"\n| $Plain\n|}"
    def tables(written: String): Vector[(Int, Vector[Int])] =
      val read = Wikitext.parse(s"$beginning$mark$written$end", page.syntax)
      read.tables.map(table => (read.source.length - table.span.end, table.rows.map(_.cells.size)))
    val plain = tables(Plain)
    tables(written).take(plain.size) != plain

  private def isInMarks: Boolean = page.tablePlaces.isInMarks(cell.span)
  private def isHtml: Boolean = mark.startsWith("<")

  /** What stands before the mark in the small table: a cell, where the mark is none of a line. */
  private def beginning: String =
    if isHtml then
      val table = if isInMarks then s"{|\n| $Plain\n<table>" else "<table>"
      if isCaption then table else s"$table<tr>"
    else
      val seen = Bar.replaceAllIn(Comment.replaceAllIn(mark, ""), "|")
      val isSecond = TableMarks.Seconds.exists(seen.startsWith)
      s"{|\n${if !isSecond then "" else if cell.isHeader then s"! $Plain " else s"| $Plain "}"

  private def isCaption: Boolean = mark.toLowerCase(Locale.ROOT).startsWith("<caption")

  /** What stands behind the content there: the end and the next mark, as the page has them. */
  private def ending: String =
    val end = page.text(Span(content.span.end, cell.span.end))
    if isHtml then s"$end<td>$Plain</table>${if isInMarks then "\n|}" else ""}"
    else
      val next = page.tablePlaces.secondAt(cell.span.end).getOrElse("\n|")
      s"$end$next $Plain\n|}"

  /** Looks at what would go with the whole cell. */
  def checkLoss(): Unit = checkLoss(content.span)

  private def checkLoss(old: Span): Unit =
    val gone = content.nodes.filter(_.span.start < old.end)
    if hasUnanswered(page, gone.iterator) then
      refuse(EditRefusal.Page, "it has a call of a name that no page can have")
    page.surroundings.loss(old).foreach(refuse(EditRefusal.Page, _))
    if swallowed == Swallowed.Refuse && page.tablePlaces.hasCallLine(old) then
      refuse(
        EditRefusal.OtherCalls,
        "a line of its text begins with a call, which may stand for rows or cells"
      )
    if swallowed == Swallowed.Refuse && gone.exists(hasCells) then
      refuse(EditRefusal.OtherCalls, "a tag in its text has other cells in it")

  /** Whether `node` is a tag such as `<ref>` that has more than the text of one cell in it. */
  private def hasCells(node: Node): Boolean = node match
    case tag: Node.Extension if WikiSyntax.WikitextTags(tag.tag) =>
      tag.content
        .map(page.text)
        .exists(written => written.exists("|!<".contains(_)) && holdsCells(written))
    case _ => false

private[wikitext] object CellEdit:

  private val Blank = " "

  /** A text that is no mark. */
  private val Plain = "x"

  /** What makes a mark of a `|` before it at the beginning of a line. */
  private val MakesMark = "-+}"

  /** Whether `nodes` have a call of a name that no page can have, with a `|`, a `!` or more lines.
    * Its braces are text for MediaWiki, and what is between them may be marks of the table.
    */
  def hasUnanswered(page: Document, nodes: Iterator[Node]): Boolean = nodes.exists:
    case call: Node.Template =>
      page
        .calledBy(call) == CalledName.Impossible && page.text(call.span).exists("|!\n".contains(_))
    case _ => false

  /** Whether the value of `argument` has the end of a line, but for those in calls and tags: the
    * template gives it then, and MediaWiki sees two lines. It takes them from the ends of a named
    * value.
    */
  def hasLine(page: Document, argument: Argument): Boolean =
    val written = Siblings(page.source, argument.value.nodes).text
    (if argument.name.isEmpty then written else Blanks.trimmed(written)).contains('\n')

  private def isWhole(comment: String): Boolean =
    comment.endsWith(TagMarks.CommentEnd) &&
      comment.length >= TagMarks.CommentStart.length + TagMarks.CommentEnd.length

  /** Whether `mark` is one `|` and no more, or a call that gives it. */
  private def isBar(mark: String): Boolean = mark == "|" || Bar.matches(mark)

  private val Bar = """\{\{\s*!\s*\}\}""".r
  private val Comment = "(?s)<!--.*?-->".r
