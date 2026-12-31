package ua.org.wikimedia.mediawiki4s.wikitext.html.text

import java.lang.StringBuilder as Written

import scala.collection.mutable.ArrayBuffer

import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.{Element, PlainTree}

/** Writes the text as a browser lays it out: blocks on lines of their own, items with their marks,
  * and blanks as one. A line is begun, and a blank or a mark is written, only when a word follows,
  * so that nothing of what is left out leaves a trace.
  */
final private[text] class ReadingForm(headings: HeadingForm) extends TextForm:

  import ReadingForm.*

  private val introduction = Written()
  private val sections = ArrayBuffer.empty[Begun]
  private val covered = TableGrid.Budget()

  // scalafix:off DisableSyntax.var
  /** What is written now: the introduction, a section or a heading. */
  private var out = introduction

  /** What waits for the next word: line breaks, tabs between cells, blanks, the mark of an item. */
  private var breaks = 0
  private var tabs = 0
  private val blanks = Written()
  private var mark: Option[String] = None

  /** One for each list that is open, and how far their items stand from the margin. */
  private var lists: List[Numbers] = Nil
  private var depth = 0
  private var preformatted = 0

  /** The cells that are open, one in another, and the tables that are not in a cell. */
  private var cells = 0
  private var grids: List[TableGrid] = Nil
  private var heading: Option[Element] = None

  /** The outermost `<sup>` that is open, and whether its digits are raised. */
  private var raised: Option[Element] = None
  private var isPower = false

  /** Whether each `<ruby>` that is open has brackets of its own, the `<rt>` that needs some, and
    * whether its first one is written.
    */
  private var rubies: List[Boolean] = Nil
  private var reading: Option[Element] = None
  private var isBracketOpen = false
  // scalafix:on DisableSyntax.var

  /** Whether all stands on one line, as in a heading and in a cell. */
  private def isOnOneLine: Boolean = heading.nonEmpty || cells > 0

  def opened(element: Element): Unit = element.tag.name match
    case "br"                                 => lineBreak()
    case "q"                                  => put('"')
    case "sup"                                => beginRaised(element)
    case "ruby"                               => rubies = hasBrackets(element) :: rubies
    case "rt"                                 => beginReading(element)
    case _ if isOnOneLine && !isCell(element) => around(element)
    case "ul" | "ol"                          => beginList(element)
    case "li"                                 => beginItem(element)
    case "dd"                                 => indented(1)
    case "pre"                                =>
      around(element)
      preformatted += 1
    case "table" =>
      around(element)
      grids = TableGrid(covered) :: grids
    case "thead" | "tbody" | "tfoot" => grids.headOption.foreach(_.beginPart())
    case "tr"                        =>
      around(element)
      grids.headOption.foreach(_.beginRow())
    case "td" | "th" =>
      beginCell(element)
      cells += 1
    case _ if Heading.levelOf(element).nonEmpty => beginHeading(element)
    case _                                      => around(element)

  def closed(element: Element): Unit = element.tag.name match
    case "q"                               => put('"')
    case "sup"                             => endRaised(element)
    case "ruby"                            => rubies = rubies.drop(1)
    case "rt"                              => endReading(element)
    case _ if heading.exists(_ eq element) => endHeading()
    case "td" | "th" if heading.isEmpty    => cells -= 1
    case _ if isOnOneLine                  => around(element)
    case "ul" | "ol"                       =>
      lists = lists.drop(1)
      depth -= 1
      around(element)
    case "li" =>
      mark = None
      around(element)
    case "table" =>
      grids = grids.drop(1)
      around(element)
    case "dd"  => indented(-1)
    case "pre" =>
      preformatted -= 1
      around(element)
    case _ => around(element)

  /** A cell that is left out has its place, or those after it would stand under a wrong heading,
    * and so have those of a row that is left out.
    */
  override def leftOut(element: Element, isShown: Boolean): Unit =
    if !isCell(element) then
      around(element)
      if isShown && !isOnOneLine && element.tag.name == "tr" then
        grids.headOption.foreach(skip(element, _))
    else if isShown then beginCell(element)

  private def skip(row: Element, grid: TableGrid): Unit =
    grid.beginRow()
    row.children.foreach:
      case cell: Element if isCell(cell) && !Selection.isGone(cell) => grid.place(cell): Unit
      case _                                                        => ()

  def read(text: String): Unit =
    if preformatted > 0 && !isOnOneLine then
      text.foreach:
        case '\n' | '\r'              => lineBreak()
        case one if Blanks.isOne(one) => blanks.append(if one == '\t' then one else ' '): Unit
        case one                      => put(one)
    else text.foreach(one => if Blanks.isOne(one) then blank() else put(one))

  private def isCell(element: Element) =
    heading.isEmpty && (element.tag.name == "td" || element.tag.name == "th")

  /** Parts what stands before a beginning or an end of `element` from what stands after it. */
  private def around(element: Element): Unit =
    val name = element.tag.name
    if StandsApart(name) then break(ApartBreaks)
    else if Block(name) || Styles.Display.of(element).exists(AsBlock) then break(1)

  /** Asks for `count` line breaks; in a list one is enough. */
  private def break(count: Int): Unit =
    if isOnOneLine then blank()
    else
      dropBlanks()
      breaks = breaks.max(if depth > 0 then 1 else count)

  private def lineBreak(): Unit =
    if isOnOneLine then blank()
    else
      dropBlanks()
      breaks = (breaks + 1).min(ApartBreaks)

  private def dropBlanks(): Unit =
    blanks.setLength(0)
    tabs = 0

  /** Any blanks but those of preformatted text are one, and none at the beginning of a line. */
  private def blank(): Unit =
    val isAtBeginning =
      out.isEmpty || breaks > 0 || tabs > 0 || (reading.nonEmpty && !isBracketOpen)
    if !isAtBeginning && blanks.isEmpty then blanks.append(' '): Unit

  private def put(one: Char): Unit =
    if out.isEmpty || breaks > 0 then beginLine()
    if tabs > 0 then out.append("\t".repeat(tabs)): Unit
    out.append(blanks)
    if reading.nonEmpty && !isBracketOpen then
      out.append('(')
      isBracketOpen = true
    out.append(if isPower then Raised.getOrElse(one, one) else one)
    dropBlanks()

  private def beginLine(): Unit =
    if !out.isEmpty then out.append("\n".repeat(breaks)): Unit
    breaks = 0
    if heading.isEmpty then
      val steps = if mark.isEmpty then depth else depth - 1
      out.append(Step.repeat(steps.max(0).min(MostSteps)))
      mark.foreach(out.append)
      mark = None

  private def beginList(list: Element): Unit =
    around(list)
    lists = Numbers.of(list) :: lists
    depth += 1

  private def beginItem(item: Element): Unit =
    around(item)
    // The words above a gallery are in an item of its list.
    if !Selectors.classesOf(item).contains("gallerycaption") then
      mark = Some(lists.headOption.flatMap(_.next(item)).fold(Bullet)(number => s"$number. "))

  private def indented(by: Int): Unit =
    break(1)
    depth += by

  private def beginCell(cell: Element): Unit =
    if cells == 0 then
      blanks.setLength(0)
      grids.headOption.foreach(grid => tabs += grid.place(cell))
    else blank()

  /** Digits and signs are raised where nothing else is, or `XIX<sup>e</sup>` would be half raised;
    * and where nothing is raised further, which no character is.
    */
  private def beginRaised(element: Element): Unit =
    if raised.isEmpty then
      raised = Some(element)
      isPower = PlainTree.text(element).forall(one => Raised.contains(one) || Blanks.isOne(one)) &&
        !PlainTree
          .elements(element)
          .exists(one => (one ne element) && (one.tag.name == "sup" || one.tag.name == "sub"))

  private def endRaised(element: Element): Unit =
    if raised.exists(_ eq element) then
      raised = None
      isPower = false

  private def hasBrackets(ruby: Element): Boolean = ruby.children.exists:
    case element: Element => element.tag.name == "rp"
    case _                => false

  private def beginReading(element: Element): Unit =
    if reading.isEmpty && rubies.headOption.contains(false) then
      blanks.setLength(0)
      reading = Some(element)

  private def endReading(element: Element): Unit =
    if reading.exists(_ eq element) then
      reading = None
      if isBracketOpen then
        blanks.setLength(0)
        put(')')
      isBracketOpen = false

  private def beginHeading(element: Element): Unit =
    val begun = Begun(Heading.levelOf(element).getOrElse(1), Written(), Written())
    dropBlanks()
    sections += begun
    heading = Some(element)
    out = begun.heading

  private def endHeading(): Unit =
    dropBlanks()
    heading = None
    // One without words is none, and what follows it goes on with what stands before it.
    if out.isEmpty then sections.dropRightInPlace(1)
    out = sections.lastOption.fold(introduction)(_.text)
    breaks = ApartBreaks

  /** The text with all its headings. */
  private[text] def whole: ArticleText = articleOf(sections.toVector)

  def result: ArticleText = articleOf(sections.foldRight(Vector.empty[Begun]): (one, after) =>
    val hasSections = after.headOption.exists(_.level > one.level)
    if hasSections || !one.text.isEmpty then one +: after else after)

  private def articleOf(shown: Vector[Begun]): ArticleText =
    val before = introduction.toString
    val all = Written(before)
    for one <- shown do
      if !all.isEmpty then all.append(Apart): Unit
      all.append(headings.written(one.level, one.heading.toString))
      if !one.text.isEmpty then all.append('\n').append(one.text): Unit
    val parts = shown.map(one => TextSection(one.level, one.heading.toString, one.text.toString))
    ArticleText(all.toString, before, parts)

private object ReadingForm:

  final private case class Begun(level: Int, heading: Written, text: Written)

  /** An empty line parts what stands apart. */
  private val Apart = "\n\n"
  private val ApartBreaks = Apart.length
  private val StandsApart =
    Set("p", "ul", "ol", "dl", "blockquote", "pre", "table", "hr", "figure", "figcaption") ++
      Set("h1", "h2", "h3", "h4", "h5", "h6")
  private val Block = Set("div", "center", "li", "dt", "dd", "tr", "caption", "td", "th")
  private val AsBlock = Set("block", "flex", "grid", "table", "flow-root", "list-item")

  /** Unicode's raised characters. */
  private val Raised: Map[Char, Char] =
    "0123456789+-−".zip("⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁻").toMap

  private val Bullet = "- "

  /** How much further a list stands than the one that it is in, and how often it may: a page of
    * lists in lists would grow by the square of their number.
    */
  private val Step = "  "
  private val MostSteps = 20

  /** Gives the items of a list their numbers. */
  final private class Numbers(first: Option[Int], step: Int):

    // scalafix:off DisableSyntax.var
    private var number = first
    // scalafix:on DisableSyntax.var

    def next(item: Element): Option[Int] =
      val own = number.map(numberOf(item, "value").getOrElse(_))
      number = own.map(_ + step)
      own

  private object Numbers:

    def of(list: Element): Numbers =
      if list.tag.name == "ul" then Numbers(None, 1)
      else
        val isReversed = PlainTree.attribute(list, "reversed").nonEmpty
        def first = if isReversed then list.children.count(isItem) else 1
        Numbers(Some(numberOf(list, "start").getOrElse(first)), if isReversed then -1 else 1)

    private def isItem(node: Any) = node match
      case element: Element => element.tag.name == "li"
      case _                => false

  private val Number = "[ \\t\\n\\f\\r]*+([+-]?0*[0-9]{1,9})(?![0-9]).*+".r

  private def numberOf(element: Element, attribute: String): Option[Int] =
    PlainTree.attribute(element, attribute).collect { case Number(digits) => digits.toInt }

private object Blanks:

  /** What a browser shows as a blank, or as nothing beside another; one that keeps its words on a
    * line is a blank too.
    */
  def isOne(char: Char): Boolean = char match
    case ' ' | '\n' | '\t' | '\r' | '\f' | '\u00a0' => true
    case _                                          => false
