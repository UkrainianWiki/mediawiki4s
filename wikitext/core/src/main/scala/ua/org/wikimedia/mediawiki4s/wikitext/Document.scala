package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.collection.concurrent.TrieMap
import scala.collection.mutable

import Document.*

/** A page's `source`, read by `syntax`; [[Wikitext.parse]] and [[Wikitext.parseTranscluded]] make
  * it. Two documents are equal only when they are the same one.
  *
  * It reads the source when it is first asked, and only as far as it has to: finding calls, their
  * values and changing them seldom needs the links. They are read for a call whose name has a
  * heading's line, or a `[` and another call, and for some changes: beside a `<`, or in a page with
  * thousands of brackets. Asking for [[nodes]], [[all]], [[links]], [[categories]] or a call's
  * `node` as well reads the page a second time, and both readings are kept as long as the document.
  * Several threads may ask one document.
  */
final class Document private[wikitext] (
    val source: String,
    val syntax: WikiSyntax,
    private[wikitext] val reading: Reading
):

  /** By this an [[Edit]] knows its document without keeping it. */
  private[wikitext] val mark: Mark = Mark()

  /** What the page is made of, one after another. */
  lazy val nodes: Vector[Node] =
    val withLinks = LinkReader.read(source, _, syntax)
    read(siblings => withLinks(ShownHeadings.in(source, siblings, withLinks)))

  /** The same with the links still text. */
  private[wikitext] lazy val nodesWithoutLinks: Vector[Node] =
    read(ShownHeadings.in(source, _, identity))

  private def read(finish: Vector[Node] => Vector[Node]): Vector[Node] =
    TreeReader.read(source, whole, syntax, reading, finish)

  private def whole: Span = Span(0, source.length)

  /** Every node at any depth, in the order of the text, a parent before its children. The nodes are
    * found as they are asked for, and no depth of nesting takes stack.
    */
  def all: Iterator[Node] = Walk(nodes, inside)

  /** The same with the links still text. */
  private[wikitext] def allWithoutLinks: Iterator[Node] = allAmong(nodesWithoutLinks)

  /** `nodes` of this document and every node in them. */
  private[wikitext] def allAmong(nodes: Vector[Node]): Iterator[Node] = Walk(nodes, inside)

  /** Every call of `{{…}}` at any depth, in the order of the text: of templates, of parser
    * functions and variables, and those whose name no page can have.
    */
  def templates: Vector[TemplateCall] = calls

  private lazy val calls: Vector[TemplateCall] =
    allWithoutLinks.collect { case node: Node.Template => TemplateCall(this, node) }.toVector

  /** The calls of the template `name` at any depth, in the order of the text. Names are compared as
    * the wiki compares them: with the namespace's name or without it, `_` as a space, the first
    * letter by the namespace's rule. None for a `name` that is no page of this wiki. Calls through
    * a redirect to the template are not among them: ask once more for each redirect's name.
    */
  def templates(name: String): Vector[TemplateCall] =
    TemplateNames
      .title(name, syntax)
      .fold(Vector.empty[TemplateCall])(asked => templates.filter(_.title.contains(asked)))

  /** What the page uses of the wiki's markup, at any depth: its tags, functions and variables, and
    * its switches of the names `switches` (`notoc`), since the wiki's words do not tell which of
    * them are switches. The words are those of [[syntax]], so [[WikiSyntax.wikimedia]] finds
    * English ones only, and no switches.
    *
    * It is what the page's own text has; what the templates that it calls have is found by reading
    * them with [[Wikitext.parseTranscluded]]. It may use less when it is shown: a call in the
    * branch of an `{{#if:}}` that is not taken counts too. Not found is a name that a template or a
    * parameter makes, and what stands in a tag that holds no wikitext here, such as `<gallery>`.
    * Nor is a call with `subst:`, which a page that is shown leaves as written.
    */
  def markupUsed(switches: Set[String]): MarkupUse =
    MarkupUse.of(this, syntax.switches(switches))

  /** Every node at any depth that MediaWiki may look at when it shows the page, the links still
    * text: all but the defaults of a parameter after its first.
    */
  private[wikitext] def readNodes: Iterator[Node] = Walk(
    nodesWithoutLinks,
    {
      case Node.Parameter(_, name, defaults) => ofCall(name, defaults.take(1))
      case node                              => inside(node)
    }
  )

  /** The texts of the page that may be shown: not the name of a template or of a parameter, and not
    * what names a template's argument. In a function what stands after its `:` and before the `=`
    * in an argument are values too.
    */
  private[wikitext] def shownTexts: Iterator[Span] =
    (nodesWithoutLinks.iterator ++ readNodes.flatMap(shownBy)).collect:
      case Node.Text(span) => span

  private def shownBy(node: Node): Iterator[Node] = node match
    case call: Node.Template =>
      val isFunction = TemplateNames.isFunction(source, call, syntax)
      val first = if isFunction then call.name.nodes else Vector.empty
      first.iterator ++ call.arguments.iterator.flatMap(shownIn(_, isFunction))
    case Node.Parameter(_, _, defaults) =>
      defaults.headOption.iterator.flatMap(shownIn(_, withName = true))
    case Node.Extension(_, _, _, children) => children.iterator
    case Node.Heading(_, _, _, children)   => children.iterator
    case _                                 => Iterator.empty

  private def shownIn(argument: Argument, withName: Boolean): Iterator[Node] =
    val name = if withName then argument.name.fold(Vector.empty)(_.nodes) else Vector.empty
    name.iterator ++ argument.value.nodes

  /** Every link at any depth, in the order of the text, a file before the links in its caption. */
  def links: Vector[Node.Link] = all.collect { case link: Node.Link => link }.toVector

  /** The tables of the page, written as `{| … |}` or as `<table>`, in the order in which they
    * begin, one in a cell of another too, cut where MediaWiki cuts them. They are read when they
    * are first asked for.
    *
    * What only a call could tell is not here: a table that a template makes, or one in an argument
    * of a call. [[Table.loose]] tells of the calls that may stand for rows. The text of the page
    * with its templates expanded has these tables too, and is read in the same way. Most tables in
    * HTML are made by templates; [[Table.isHtml]] tells them apart.
    */
  lazy val tables: Vector[Table] = TableReader.read(this)

  /** The lists that lines with `*`, `#`, `:` and `;` make, and those written as `<ul>`, `<ol>` or
    * `<dl>` ([[WikiList.isHtml]]), in the order of the text, as MediaWiki makes them. They are read
    * when they are first asked for. Those under an item are in [[ListItem.lists]]; one that stands
    * right in another list, in no item of it, is given here too.
    *
    * What only a call could tell is not here: a list that a template makes, or one in an argument
    * of a call. The text of the page with its templates expanded has these lists too, and is read
    * in the same way. A `:` before a `{|` makes none. The line of a redirect,
    * `#REDIRECT [[Example]]`, is given as a list though the page shows none: [[Wikitext.redirect]]
    * tells whether a text is one.
    */
  lazy val lists: Vector[WikiList] = ListReader.read(this)

  /** The links to the web, in brackets and bare, at any depth and in the order of the text, as
    * MediaWiki makes them. They are read when they are first asked for.
    *
    * An address in a value of a call, `{{cite web|url=https://example.org}}`, is given though only
    * the call knows whether it makes a link of it. Not found is one in the name of an argument, as
    * in `{{a|https://example.org?b=c}}`, whose value is `c`, one that a call begins, and one in a
    * tag whose content is no wikitext here, such as a caption of `<gallery>`.
    */
  lazy val webLinks: Vector[WebLink] = WebLinkReader.read(this)

  /** The tags of HTML that MediaWiki allows, `<span>`, `</span>` and `<br>` each by itself, at any
    * depth and in the order of the text. They are read when they are first asked for.
    *
    * A tag of an extension, `<ref>`, is none of them but a [[Node.Extension]]. Not found are
    * `<meta>` and `<link>`, and a tag that the name of an argument cuts: in
    * `{{a|<b class="c">d</b>}}` the `=` ends a name, for MediaWiki too, so only the `</b>` is one.
    * `{{a|1=<b class="c">d</b>}}` has both.
    */
  lazy val tags: Vector[HtmlTag] = TagReader.read(this)

  /** The bold and italic texts that `''`, `'''` and `'''''` make, at any depth and in the order of
    * the text, a wider one before those in it. They are read when they are first asked for.
    *
    * MediaWiki reads each line by itself, and so each cell with a mark, each label of a link, each
    * caption and each value of a call, but not each `<td>` of a line. A mark without an end is
    * given too, often with an empty `content`, for which the page shows nothing. `<b>` and `<i>`
    * are among [[tags]].
    */
  lazy val emphasis: Vector[Emphasis] = EmphasisReader.read(this)

  /** Where the apostrophes stand that make these. */
  private[wikitext] lazy val marks: Places = EmphasisReader.marksIn(this)

  /** What is broken in the page, in the order of the text, as [[FaultKind]] has it; `text` of a
    * fault's `span` is the piece to show. They are looked for when they are first asked for.
    *
    * MediaWiki shows any text, so a fault is no error, and nothing here changes the page. They are
    * told as MediaWiki reads the page: where a tag without its end took the rest of a table into
    * one value, the ends in it stand alone. The source of a template may rightly begin what another
    * one ends, so there a fault is often none.
    *
    * In `<nowiki>`, `<math>` and the other tags whose content is no wikitext here it only looks for
    * signs that the tag lacks its own end, and nowhere at a tag of HTML, a table or a mark of bold
    * or italic.
    */
  lazy val faults: Vector[Fault] = FaultFinder.in(this)

  /** What `link`, one of this page's, leads to, as MediaWiki reads it: without comments, and with
    * its characters that are written as codes decoded ([[CharacterReferences.decodedInTarget]]).
    * Blanks, a `:` at its beginning and a part after `#` stay, and so does a call in it, as it is
    * written.
    */
  def target(link: Node.Link): String =
    CharacterReferences.decodedInTarget(kept(link.target))

  /** The links that put the page in a category, at any depth and in the order of the text; a
    * category that is named twice is given twice. A link to a category's page,
    * `[[:Category:Example files]]`, is none of them.
    *
    * These are the ones that the page's own text has. A template that the page calls may add
    * others, and one in a parameter counts only if the template shows it. Left out is a link whose
    * name cannot be told without the wiki: one with a call or a parameter in the name. Not found is
    * one in a tag whose content is no wikitext here, such as a caption of `<gallery>`. The target
    * of a redirect, `#REDIRECT [[Category:Example files]]`, is given though MediaWiki does not put
    * the page there: [[Wikitext.redirect]] tells whether a text is one.
    */
  def categories: Vector[CategoryLink] =
    for
      link <- links
      if TemplateNames.isText(link.target)
      name <- LinkTarget.category(Siblings.readFrom(kept(link.target)), syntax.titles)
    yield CategoryLink(name, link.parts.headOption.map(kept), link)

  /** The source that `span` covers. */
  def text(span: Span): String = span.in(source)

  /** The source with `edits` made and nothing else changed. They have to be of this document's own
    * calls, cells, rows and tables, and may come in any order. An edit of another document is
    * refused with an `IllegalArgumentException`. The page read again is another one, with the same
    * text too: find the calls in it and make the edits anew.
    *
    * Edits that overlap are refused with an [[EditRefusedException]]: two of one parameter, one of
    * a call that stands in the name or the value of a parameter which another sets or removes, and
    * two of parameters without a name when one of them has to write the number of the other.
    * Setting and removing one parameter is refused only where the call has it: where it lacks it,
    * there is nothing to remove and the parameter is added. Several parameters may be added to one
    * call: they come in the order of the edits, and one name twice is refused.
    *
    * So are two of one cell, and one of a call or of a cell in the text of a cell that another sets
    * or that is in a row which another removes, and two that remove one row. Rows added at one
    * place come in the order of the edits. When a table is changed the page is read again, and
    * refused when another cell, row, table, call, link, tag of an extension or heading would not be
    * as before.
    *
    * An edit of a call inside a parameter's name may give it the name of another parameter; of two
    * equal names the last counts.
    */
  def edited(edits: Iterable[Edit]): String = Edit.applied(this, edits)

  /** Adds a row to `table`, one of these, below the row `after` or at the end, as [[Table.addRow]]
    * tells.
    */
  private[wikitext] def addRow(table: Table, cells: Vector[String], after: Option[TableRow]): Edit =
    requireViewed()
    val above = after
      .orElse(table.rows.lastOption)
      .getOrElse:
        throw EditRefusedException(
          EditRefusal.Page,
          "a row cannot be added to a table without one: nothing tells its columns"
        )
    val place = tablePlaces.rowPlaces
      .get(above)
      .filter(_.table.table eq table)
      .getOrElse:
        throw IllegalArgumentException("the row after which one is added is of another table")
    RowAddition(this, place, cells).edit

  /** Refuses a change of a page that is read as others get it. */
  private[wikitext] def requireViewed(): Unit =
    if reading != Reading.Viewed then
      throw IllegalArgumentException(
        "a page that is read as it is transcluded cannot be changed: parse its text as it is viewed"
      )

  /** What changes of this page have to heed. */
  private[wikitext] lazy val surroundings: Surroundings = Surroundings(this)

  /** What edits of its tables have to know of them. */
  private[wikitext] lazy val tablePlaces: TablePlaces = TablePlaces(this)

  /** The footnotes, found when an edit of a table takes one away. */
  private[wikitext] lazy val footnotes: Footnotes = Footnotes(this)

  /** `call`, of [[nodesWithoutLinks]], as it is among [[nodes]]. */
  private[wikitext] def withLinks(call: Node.Template): Node.Template =
    callsWithLinks(call.span.start)

  /** The calls by the place where they begin: no two begin at one place. */
  private lazy val callsWithLinks: Map[Int, Node.Template] =
    all.collect { case call: Node.Template => call.span.start -> call }.toMap

  /** `heading`, of [[nodesWithoutLinks]], as it is among [[nodes]]. */
  private[wikitext] def withLinks(heading: Node.Heading): Node.Heading =
    headingsWithLinks.getOrElse(heading.span.start, heading)

  private lazy val headingsWithLinks: Map[Int, Node.Heading] =
    all.collect { case heading: Node.Heading => heading.span.start -> heading }.toMap

  private val calledNames = TrieMap.empty[WrittenName, CalledName]

  /** What `call`, of [[nodesWithoutLinks]], calls. A page calls few templates many times, so a name
    * is remembered as it is written.
    */
  private[wikitext] def calledBy(call: Node.Template): CalledName =
    def called = TemplateNames.of(source, call, syntax)
    if TemplateNames.mayHoldLinks(source, call.name) then
      TemplateNames.of(source, withLinksInName(call), syntax)
    else if TemplateNames.isText(call.name) then
      calledNames.getOrElseUpdate(WrittenName(kept(call.name), call.arguments.isEmpty), called)
    else called

  /** `call` with the links in its name read. A name that is nothing but text holds no other list of
    * siblings, so it is read alone, and not the whole page again.
    */
  private def withLinksInName(call: Node.Template): Node.Template =
    if TemplateNames.isText(call.name) then
      call.copy(name = call.name.copy(nodes = LinkReader.read(source, call.name.nodes, syntax)))
    else withLinks(call)

  /** The source of `part`, whose links are still text, without what MediaWiki removes from a text:
    * comments, and what is no text in this reading of the page. An extension's tag keeps all that
    * is in it.
    */
  private[wikitext] def kept(part: Part): String = part.nodes match
    // Nearly every name and value.
    case Vector() | Vector(_: Node.Text) => text(part.span)
    case nodes                           =>
      val removed = Walk(nodes, insideKept).collect { case node: (Node.Comment | Node.Ignored) =>
        node.span
      }
      textWithout(removed.toVector, part.span)

  /** The source of `whole` without `removed`, spans in it in the order of the text. */
  private def textWithout(removed: Vector[Span], whole: Span): String =
    val starts = whole.start +: removed.map(_.end)
    val ends = removed.map(_.start) :+ whole.end
    val out = StringBuilder()
    starts.zip(ends).foreach((from, until) => out.underlying.append(source, from, until))
    out.result()

  /** The letters of [[kept]], read as they are asked for: values stand in one another, and the
    * first letters of two mostly tell them apart. What stands before a node has no other one in it
    * that is still to come.
    */
  private[wikitext] def keptLetters(part: Part): Iterator[Char] =
    val end = Node.Comment(Span(part.span.end, part.span.end))
    (Walk(part.nodes, insideKept) ++ Iterator.single(end))
      .scanLeft(Piece(Span(part.span.start, part.span.start), part.span.start)):
        case (Piece(_, from), gone: (Node.Comment | Node.Ignored)) =>
          Piece(Span(from, gone.span.start), gone.span.end)
        case (Piece(_, from), node) => Piece(Span(from, node.span.start), node.span.start)
      .flatMap(piece => (piece.kept.start until piece.kept.end).iterator)
      .map(source.charAt)

object Document:

  /** A piece that is `kept`, and the place where the `next` one begins. */
  private final case class Piece(kept: Span, next: Int)

  /** Stands for one document. Two are never equal. */
  private[wikitext] final class Mark

  /** `first` and every node they hold, each found by `inside`. The siblings still to come at each
    * depth are kept, those of the deepest on top.
    */
  private final class Walk(first: Vector[Node], inside: Node => Iterator[Node])
      extends Iterator[Node]:

    private val left = mutable.Stack(first.iterator)

    def hasNext: Boolean =
      dropEnded()
      left.nonEmpty

    @tailrec
    private def dropEnded(): Unit =
      if left.headOption.exists(!_.hasNext) then
        left.pop(): Unit
        dropEnded()

    def next(): Node =
      val node = if hasNext then left.top.next() else Iterator.empty.next()
      left.push(inside(node)): Unit
      node

  /** The nodes that `node` holds, in the order of the text. */
  private def inside(node: Node): Iterator[Node] = node match
    case Node.Template(_, name, arguments)            => ofCall(name, arguments)
    case Node.Parameter(_, name, defaults)            => ofCall(name, defaults)
    case Node.Extension(_, _, _, children)            => children.iterator
    case Node.Heading(_, _, _, children)              => children.iterator
    case Node.Link(_, target, parts)                  => (target +: parts).iterator.flatMap(_.nodes)
    case _: (Node.Text | Node.Comment | Node.Ignored) => Iterator.empty

  /** The same, but for the content of an extension's tag, which is left as it is. */
  private def insideKept(node: Node): Iterator[Node] = node match
    case _: Node.Extension => Iterator.empty
    case _                 => inside(node)

  private def ofCall(name: Part, arguments: Vector[Argument]): Iterator[Node] =
    name.nodes.iterator ++ arguments.iterator.flatMap(argument =>
      argument.name.fold(argument.value.nodes)(_.nodes ++ argument.value.nodes)
    )
