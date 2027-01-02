package ua.org.wikimedia.mediawiki4s.wikitext

import scala.util.{Failure, Random, Success, Try}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

/** Sets cells of made-up pages to made-up texts, both full of marks that do not match, and reads
  * the pages again. What has to stay is looked for here, without [[TableGuard]].
  */
class TableEditPropertySpec extends AnyFlatSpec with Matchers:

  private val Pages = 5_000
  private val Seed = 20270102L

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  private def parse(source: String): Document = Wikitext.parse(source, syntax)

  private val plain =
    Vector("x", "y z", "", "1", "[[b|c]]", "{{b|c=d}}", "''i''", "<b>k</b>", "-2", "a<!--c-->")

  /** What pages and texts are made of besides whole cells. */
  private val pieces = Vector(
    "|",
    "||",
    "!",
    "!!",
    "\n|",
    "\n!",
    "\n|-\n",
    "\n|}\n",
    "\n{|\n",
    "\n:{|\n",
    "\n|+",
    "{{!}}",
    "+",
    "}",
    "-",
    "\n",
    "\n\n",
    "\n ",
    "\n* l",
    "\n== h ==\n",
    "[[",
    "]]",
    "[",
    "]",
    "[//b.org c]",
    "{{",
    "}}",
    "{{b\n|c=",
    "''",
    "'''",
    "<td>",
    "</td>",
    "<tr>",
    "</tr>",
    "<th>",
    "<caption>",
    "<table>",
    "</table>",
    "<table><tr><td>t</td></tr></table>",
    "\n{|\n| n\n|}\n",
    "\n{{b}} c",
    "<ref>",
    "</ref>",
    "<ref>f</ref>",
    "<nowiki>",
    "<nowiki>|</nowiki>",
    "<!--",
    "-->",
    "<!--c-->",
    "\n<!--c-->\n",
    "<noinclude>",
    "<includeonly>|</includeonly>",
    "<onlyinclude>",
    "<blockquote>",
    "<div>",
    "</div>",
    "<",
    "\r\n",
    "class=a |",
    "rowspan=2 |"
  )

  private final class Maker(random: Random):

    def oneOf[A](from: Vector[A]): A = from(random.nextInt(from.size))

    private def chance(of: Int): Boolean = random.nextInt(of) == 0

    private def blank: String = oneOf(Vector("", " ", " ", "  ", "\n"))

    private def content: String =
      s"$blank${if chance(12) then oneOf(pieces) else oneOf(plain)}$blank"

    private def row: String =
      val mark = oneOf(Vector("|", "|", "!"))
      val next =
        if mark == "!" then oneOf(Vector("!!", "||", "\n!")) else oneOf(Vector("||", "\n|"))
      val first = oneOf(Vector("", "", "", " class=\"a\" |", "colspan=2|"))
      s"$mark$first${Vector.fill(1 + random.nextInt(3))(content).mkString(next)}"

    private def marked(depth: Int): String =
      val nested = if depth > 0 && chance(3) then s"\n${table(depth - 1)}" else ""
      val caption = if chance(4) then s"|+$content\n" else ""
      val rows = Vector.fill(1 + random.nextInt(3))(row).mkString("\n|-\n")
      s"${oneOf(Vector("", "", "", ":"))}{|${oneOf(Vector("", " class=\"b\""))}\n$caption$rows$nested\n|}"

    private def html(depth: Int): String =
      def cell = s"<td>$content${if depth > 0 && chance(4) then table(depth - 1) else ""}</td>"
      val rows = Vector.fill(1 + random.nextInt(2))(s"<tr>$cell$cell</tr>")
      s"<table>${rows.mkString(oneOf(Vector("", "\n")))}</table>"

    private def table(depth: Int): String = if chance(3) then html(depth) else marked(depth)

    private def around: String = if chance(3) then oneOf(pieces) else oneOf(plain)

    def page: String =
      val tables = s"$around\n${table(1)}\n$around\n${table(0)}$around"
      if chance(6) then s"<ref>$tables</ref>" else tables

    def text: String = random.nextInt(4) match
      case 0 => oneOf(plain)
      case 1 => s"${oneOf(plain)}${oneOf(pieces)}"
      case 2 => oneOf(pieces)
      case _ => Vector.fill(1 + random.nextInt(4))(oneOf(pieces ++ plain)).mkString

  private def cells(page: Document): Vector[TableCell] =
    page.tables.flatMap(table => table.caption ++ table.rows.flatMap(_.cells))

  /** What a page has: a word for what it is, and how far from the beginning and from the end of the
    * page it stands. What stands before the only change keeps the first, what stands behind it the
    * second, and what is around it both of its borders.
    */
  private final case class Mark(what: String, before: Int, behind: Int)

  /** Where the change is: so many characters stand before it and behind it. */
  private final case class Hole(before: Int, behind: Int)

  /** Each thing of the page outside of `hole`, its place told by what does not change. */
  private def marks(page: Document, hole: Hole): Vector[Mark] =
    val length = page.source.length

    /** A cell may end where the hole is, with the text that is to come in it, and a node not. */
    def mark(what: String, span: Span, isNode: Boolean = false): Option[Mark] =
      val isFirst = span.end < hole.before || (isNode && span.end == hole.before)
      val isLast = length - span.start <= hole.behind
      val isInside = span.start >= hole.before && length - span.end >= hole.behind
      if isInside && span.start < span.end then None
      else if isFirst then Some(Mark(what, span.start, -span.end))
      else if isLast then Some(Mark(what, -(length - span.start), length - span.end))
      else Some(Mark(s"$what around", span.start, length - span.end))
    val tables = page.tables.flatMap: table =>
      mark("table", table.span) ++ table.rows.flatMap: row =>
        mark("row", row.span) ++ row.cells.flatMap: cell =>
          val covered = s"${cell.isHeader} ${cell.rowspan} ${cell.colspan}"
          mark(s"cell $covered ${page.text(cell.attributes)}", cell.span)
    val nodes = page.all.toVector.flatMap:
      case node: (Node.Template | Node.Parameter) => mark("call", node.span, isNode = true)
      case node: Node.Link                        => mark("link", node.span, isNode = true)
      case node: Node.Extension                   => mark(node.tag, node.span, isNode = true)
      case node: Node.Heading                     => mark("heading", node.span, isNode = true)
      case _                                      => None
    tables ++ nodes

  /** What the text is once the comments of its own are gone. */
  private def read(text: String): String =
    val alone = parse(text)
    Blanks.trimmed(alone.kept(Part(Span(0, text.length), alone.nodesWithoutLinks)))

  /** The cells of each row of the tables outside of the rows `without`, known by where they begin:
    * what they are and what they have.
    */
  private def rowsOf(page: Document, without: Set[Int]): Vector[Vector[String]] =
    def isGone(span: Span): Boolean = page.tables
      .flatMap(_.rows)
      .filter(row => without(row.span.start))
      .exists(row => row.span.start <= span.start && span.end <= row.span.end)
    page.tables
      .filterNot(table => isGone(table.span))
      .map: table =>
        table.rows
          .filterNot(row => isGone(row.span))
          .map: row =>
            val cells = row.cells.map: cell =>
              // what is in a table of a cell is told with that table
              val own = if cell.tables.isEmpty then cell.text else "with tables"
              s"${cell.isHeader} ${cell.rowspan} ${cell.colspan} ${page.text(cell.attributes)}: $own"
            s"row ${page.text(row.attributes)} $cells"

  /** The calls, links and tags of `page` outside of `hole`, as they are written. */
  private def others(page: Document, hole: Span): Vector[String] = page.all.toVector.collect:
    case node: (Node.Template | Node.Link | Node.Extension | Node.Heading)
        if node.span.end <= hole.start || node.span.start >= hole.end =>
      page.text(node.span)

  /** Whether `row` of `table` could be removed, or `cells` be added below it. */
  private def checkRow(source: String, n: Int, cells: Option[Vector[String]]): Boolean =
    val page = parse(source)
    val all = page.tables.flatMap(table => table.rows.map(table -> _))
    val (table, row) = all(n % all.size)
    val columns = table.grid.rows.map(_.size).max
    val made = Try:
      val edit = cells.fold(row.remove(Swallowed.Drop)): cells =>
        table.addRow(cells.take(columns), row)
      edit -> page.edited(Vector(edit))
    made match
      case Failure(error) =>
        error shouldBe an[EditRefusedException]
        false
      case Success((edit, changed)) =>
        val change = edit.changes.head
        val after = parse(changed)
        val now = Span(change.span.start, change.span.start + change.text.length)
        changed.patch(now.start, page.text(change.span), change.text.length) shouldBe source
        val added = after.tables
          .flatMap(_.rows)
          .filter(row => now.start <= row.span.start && row.span.end <= now.end)
          .take(cells.size)
        added.size shouldBe cells.size
        cells.foreach: cells =>
          added.head.cells.map(_.text) shouldBe cells.take(columns).map(read)
        val gone = if cells.isEmpty then Set(row.span.start) else Set.empty[Int]
        rowsOf(after, added.map(_.span.start).toSet) shouldBe rowsOf(page, gone)
        others(after, now) shouldBe others(page, change.span)
        true

  private final case class Counts(made: Int, refused: Int)

  private def check(source: String, n: Int, text: String): Boolean =
    val page = parse(source)
    val all = cells(page)
    val cell = all(n % all.size)
    Try(page.edited(Vector(cell.set(text, Swallowed.Drop)))) match
      case Failure(error) =>
        error shouldBe an[EditRefusedException]
        false
      case Success(changed) =>
        val edit = cell.set(text, Swallowed.Drop).changes.head.span
        val hole = Hole(edit.start, source.length - edit.end)
        changed.take(hole.before) shouldBe source.take(hole.before)
        changed.takeRight(hole.behind) shouldBe source.takeRight(hole.behind)
        val after = parse(changed)
        cells(after).find(_.content.start == cell.content.start).map(_.text) shouldBe
          Some(read(text))
        marks(after, hole) shouldBe marks(page, hole)
        true

  behavior of "TableCell.set"

  it should s"do what it says or refuse, on $Pages pages made by chance" in {
    val maker = Maker(Random(Seed))
    val random = Random(Seed + 1)
    val done = Iterator
      .continually(maker.page)
      .filter(source => cells(parse(source)).nonEmpty)
      .take(Pages)
      .map: source =>
        val (n, text) = (random.nextInt(1000), maker.text)
        withClue(s"$source\n-- $n: $text\n")(check(source, n, text))
      .toVector
    val counts = Counts(done.count(identity), done.count(!_))
    info(s"$counts")
    counts.made should be > Pages / 4
    counts.refused should be > Pages / 4
  }

  behavior of "TableRow.remove and Table.addRow"

  it should s"do what they say or refuse, on $Pages pages made by chance" in {
    val maker = Maker(Random(Seed + 2))
    val random = Random(Seed + 3)
    val done = Iterator
      .continually(maker.page)
      .filter(source => parse(source).tables.exists(_.rows.nonEmpty))
      .take(Pages)
      .map: source =>
        val n = random.nextInt(1000)
        val isAdded = random.nextBoolean()
        def text = if random.nextInt(4) == 0 then maker.text else maker.oneOf(plain)
        val cells = Option.when(isAdded)(Vector.fill(20)(text))
        withClue(s"$source\n-- $n: $cells\n"):
          isAdded -> checkRow(source, n, cells)
      .toVector
    Vector(true, false).foreach: isAdded =>
      val some = done.filter(_ == (isAdded, true)).size
      info(s"${if isAdded then "added" else "removed"} $some")
      some should be > Pages / 10
  }
