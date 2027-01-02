package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.{Argument, Document, Node, Part, Span}

import Frame.*

/** A text that is being expanded with the arguments it was given: the page, or a template that is
  * called (`PPFrame_Hash` and `PPTemplateFrame_Hash`).
  *
  * @param source
  *   the text that the nodes of this frame stand in
  * @param caller
  *   the frame that the arguments are written in
  * @param opened
  *   the page of this frame and of all that lead to it, which may not be put in again
  * @param title
  *   the page of this frame
  * @param startsLine
  *   whether what this frame gives stands first in its line
  */
private[expand] final class Frame private (
    val run: Run,
    source: String,
    caller: Option[Frame],
    arguments: Arguments,
    opened: Set[PageTitle],
    val title: PageTitle,
    startsLine: Boolean,
    val depth: Int,
    known: Kept
):

  /** Expands the page itself; each of its calls apart from the others. */
  def page(nodes: Vector[Node]): String =
    run.counted:
      val out = StringBuilder()
      outsideHeadings(nodes).foreach:
        case call: (Node.Template | Node.Parameter) =>
          val before = known.bare
          if !run.outermost(call, source, out)(walk(Iterator(call), out)) then known.bare = before
        case text: String => out ++= text
        case node: Node   =>
          run.outside(node)
          walk(Iterator(node), out)
      out.toString

  /** Expands a text that came up in the page, each of its outermost calls apart from the others.
    * `callOf` is asked before each node for the call that it belongs to, and `made` told what the
    * node gave.
    */
  def apart(nodes: Vector[Node], callOf: Node => Span)(made: Piece => Unit): String =
    run.counted:
      val out = StringBuilder()
      outsideHeadings(nodes).foreach:
        case text: String => out ++= text
        case node: Node   =>
          val from = out.length
          val belongsTo = callOf(node)
          val isExpanded = node match
            case call: (Node.Template | Node.Parameter) =>
              val before = known.bare
              val isWhole = run.attempt(call, source, out)(walk(Iterator(call), out))
              if !isWhole then known.bare = before
              isWhole
            case _ =>
              walk(Iterator(node), out)
              true
          made(Piece(belongsTo, Span(from, out.length), isExpanded))
      out.toString

  def expand(nodes: Iterator[Item]): String =
    expand(
      nodes,
      (out, text) =>
        if out.length + text.length > run.limits.mostText then throw Unsupported.TooLong
        out ++= text
    )

  /** The text that a call from outside puts in. One that is too long is not put in, so it is not
    * held either: it is only seen to be too long.
    */
  def called(nodes: Iterator[Item]): String =
    expand(
      nodes,
      (out, text) =>
        val room = run.limits.includeBytes + 1 - out.length
        out ++= (if text.length <= room then text else text.substring(0, room.toInt.max(0)))
    )

  private def expand(nodes: Iterator[Item], add: (StringBuilder, String) => Unit): String =
    run.counted:
      val out = StringBuilder()
      walk(nodes, out, add)
      out.toString

  def expand(part: Part): String = expand(part.nodes.iterator)

  /** The same without its comments, whatever the purpose. */
  private def bare(part: Part): String =
    expand(part.nodes.iterator.filter { case _: Node.Comment => false; case _ => true })

  /** An argument with its name. */
  def expand(argument: Passed): String = argument match
    case written: Argument           => expand(items(written))
    case Ready(name, value, isNamed) => if isNamed then s"$name=$value" else value

  private def walk(nodes: Iterator[Item], out: StringBuilder): Unit = walk(nodes, out, _ ++= _)

  /** Puts the text of `nodes` in `out` by `add`. */
  private def walk(
      nodes: Iterator[Item],
      out: StringBuilder,
      add: (StringBuilder, String) => Unit
  ): Unit =
    val waiting = mutable.Stack(nodes)
    def put(replacement: Replacement): Unit = replacement match
      case Replacement.Text(text)   => add(out, text)
      case Replacement.Items(items) => waiting.push(items)
    while waiting.nonEmpty do
      if !waiting.top.hasNext then waiting.pop(): Unit
      else
        waiting.top.next() match
          case text: String          => add(out, text)
          case Node.Text(span)       => add(out, span.in(source))
          case comment: Node.Comment => add(out, kept(comment))
          case ignored: Node.Ignored =>
            if run.purpose == Purpose.Saving && isPage then add(out, ignored.span.in(source))
          case call: Node.Template       => put(Substitution.of(call, this))
          case parameter: Node.Parameter => put(Substitution.of(parameter, this))
          case tag: Node.Extension       => add(out, mark(tag))
          case heading: Node.Heading     => waiting.push(marked(heading))
          case node: Node                => add(out, node.span.in(source))

  /** What stands for `comment`: MediaWiki sets those of a text to be saved aside, so that nothing
    * is changed in them.
    */
  private def kept(comment: Node.Comment): String = run.purpose match
    case Purpose.Text(true)                 => comment.span.in(source)
    case Purpose.Saving                     => run.marks.item(comment.span.in(source))
    case Purpose.Html | Purpose.Text(false) => ""

  /** Whether this is the frame of the page itself. */
  def isPage: Boolean = caller.isEmpty

  /** The line of `heading`, with a mark after its `=`s when it begins a section and the marks are
    * wanted (`PPFrame_Hash::expand`).
    */
  private def marked(heading: Node.Heading): Iterator[Item] =
    heading.number.filter(_ => (run.purpose == Purpose.Html)) match
      case None         => heading.children.iterator
      case Some(number) =>
        val at = heading.span.start + heading.level
        heading.children.iterator.zipWithIndex.flatMap:
          case (Node.Text(span), 0) =>
            Iterator(
              Node.Text(Span(span.start, at)),
              run.marks.heading(title, number),
              Node.Text(Span(at, span.end))
            )
          case (node, _) => Iterator(node)

  /** The nodes of a page, those of its headings' lines in place of the headings, also of one that
    * stands in the line of another.
    */
  private def outsideHeadings(nodes: Vector[Node]): Iterator[Item] =
    val waiting = mutable.Stack[Iterator[Item]](nodes.iterator)
    def next(): Option[Item] =
      while waiting.nonEmpty && !waiting.top.hasNext do waiting.pop(): Unit
      Option.when(waiting.nonEmpty)(waiting.top.next())
    Iterator
      .continually(next())
      .takeWhile(_.isDefined)
      .flatten
      .flatMap:
        case heading: Node.Heading =>
          waiting.push(marked(heading))
          None
        case item => Some(item)

  /** Whether `call` stands first in its line. */
  def isAtLineStart(call: Node): Boolean =
    if call.span.start == 0 then startsLine else source.charAt(call.span.start - 1) == '\n'

  /** Keeps a tag (`Parser::extensionSubstitution`). */
  private def mark(tag: Node.Extension): String =
    run.hold((tag.span.end - tag.span.start).toLong)
    val whole = read(tag)
    // MediaWiki gives the notice of a limit that was passed at one of them in place of the tag.
    Vector(whole.name, whole.attributeText, whole.close)
      .find(_.startsWith(ErrorStart))
      .getOrElse(markOf(whole))

  /** What `tag` has, whose pieces MediaWiki expands one by one. */
  def read(tag: Node.Extension): Tag = read(written(tag, source))

  /** The same of a tag as it is written. */
  def read(tag: Tag): Tag =
    tag.copy(
      name = piece(tag.name),
      attributeText = piece(tag.attributeText),
      content = tag.content.map(piece),
      close = if tag.content.isEmpty then tag.close else piece(tag.close)
    )

  /** Keeps `tag`, tells its reader and gives its mark. */
  def markOf(tag: Tag): String =
    val added = run.marks.added(tag)
    if run.reads(added.tag, placeOf(tag)) then setVolatile()
    added.mark

  /** That of `tag`, whose attributes have marks. */
  private def placeOf(tag: Tag): TagPlace = new TagPlace:
    def attributes: Vector[(String, String)] = tag.attributes
    def expanded(text: String, tagAt: Int => Option[Tag]): TagPage.Expanded =
      TagPage.expanded(run, text, tagAt)(reading)

  private def setVolatile(): Unit =
    known.isVolatile = true
    caller.foreach(_.setVolatile())

  private def piece(text: String): String = run.counted(text)

  /** The argument called `name`, expanded where it is written when it is first asked for. */
  def argument(name: String): Option[String] =
    arguments
      .get(name)
      .map: written =>
        known.values.getOrElse(
          name, {
            val expanded = written.value match
              case text: String => text
              case part: Part   => caller.fold("")(_.bare(part))
            val value = if written.isNamed then Php.trimmed(expanded) else expanded
            known.values(name) = value
            value
          }
        )

  /** The names of all arguments, see [[Arguments]]. */
  def names: Vector[String] = arguments.names

  def isOpen(page: PageTitle): Boolean = opened.contains(page)

  /** The frame of `document`, the text of `page`, that `call` from here opens. */
  def called(document: Document, page: PageTitle, call: Node.Template): Frame =
    called(document.source, page, call.arguments, isAtLineStart(call))

  /** The same for a text that is no page's. */
  def called(document: Document, call: Node.Template): Frame = called(document, title, call)

  /** The frame of the text `source` of `page`, which is given `arguments`. */
  def called(
      source: String,
      page: PageTitle,
      arguments: Vector[Passed],
      startsLine: Boolean
  ): Frame =
    val unnamed = Iterator.from(1)
    val passed = arguments.map:
      case Ready(name, value, isNamed) => Php.trimmed(name) -> Given(value, isNamed)
      case Argument(Some(name), value) => Php.trimmed(bare(name)) -> Given(value, isNamed = true)
      case Argument(None, value)       => unnamed.next().toString -> Given(value, isNamed = false)
    Frame(
      run,
      source,
      Some(this),
      Arguments(passed),
      opened + page,
      page,
      startsLine,
      depth + 1,
      Kept()
    )

  /** This frame for `document`, a text that has come up in it. */
  def reading(document: Document): Frame =
    Frame(
      run,
      document.source,
      caller,
      arguments,
      opened,
      title,
      startsLine = false,
      depth,
      known
    )

  /** Expands `document`, which this frame was opened for. When it was called by `name` without
    * arguments, as often as it may be, the caller keeps the text.
    */
  def whole(document: Document, name: PageTitle): String =
    def text = called(document.nodesWithoutLinks.iterator)
    caller.filter(_ => arguments.isEmpty) match
      case None        => text
      case Some(frame) =>
        frame.keptBare(name)(text)(isOnce = known.isVolatile)

  /** The text that `name` gives here without arguments. */
  private def keptBare(name: PageTitle)(text: => String)(isOnce: => Boolean): String =
    known.bare.getOrElse(
      name, {
        val expanded = text
        if !isOnce then known.bare += name -> expanded
        expanded
      }
    )

private[expand] object Frame:

  /** What is expanded: a node, or a text that is ready. */
  type Item = Node | String

  /** An argument in a frame; one with a name loses the blanks around its value. */
  private final case class Given(value: Part | String, isNamed: Boolean)

  /** The arguments of a frame, of which the last one of a name counts. */
  private final class Arguments(all: Vector[(String, Given)]):
    private val byName = all.toMap

    def get(name: String): Option[Given] = byName.get(name)
    def isEmpty: Boolean = all.isEmpty

    /** The names, first those of arguments that were given without one, as MediaWiki goes through
      * them.
      */
    def names: Vector[String] =
      val (numbered, named) = (mutable.LinkedHashSet[String](), mutable.LinkedHashSet[String]())
      all.foreach: (name, argument) =>
        val (its, other) = if argument.isNamed then (named, numbered) else (numbered, named)
        its += name
        other -= name
      numbered.toVector ++ named

  /** What a frame has expanded so far. */
  private final class Kept:
    val values: mutable.Map[String, String] = mutable.Map.empty

    /** The texts of templates called from here without arguments, by the names they are called by.
      */
    var bare: Map[PageTitle, String] = Map.empty // scalafix:ok DisableSyntax.var

    /** Whether a tag was read that must be made again at each call of this frame's text. */
    var isVolatile: Boolean = false // scalafix:ok DisableSyntax.var

  private val ErrorStart = "<span class=\"error\">"

  /** What `tag` of `source` has, as it is written there. */
  def written(tag: Node.Extension, source: String): Tag =
    val opening = source.substring(tag.span.start + 1, tag.content.fold(tag.span.end)(_.start))
    val inside = opening.stripSuffix(">").stripSuffix(if tag.content.isEmpty then "/" else "")
    Tag(
      inside.substring(0, tag.tag.length),
      inside.substring(tag.tag.length),
      Vector.empty,
      tag.content.map(_.in(source)),
      tag.content.fold("")(span => source.substring(span.end, tag.span.end))
    )

  def root(run: Run, source: String): Frame =
    val page = run.titles.pageTitle(run.page)
    Frame(
      run,
      source,
      None,
      Arguments(Vector.empty),
      Set.empty,
      page,
      startsLine = false,
      depth = 0,
      Kept()
    )

  /** An argument with its name, as it is written. */
  def items(argument: Argument): Iterator[Item] =
    argument.name.fold(Iterator.empty[Item])(_.nodes.iterator ++ Iterator("=")) ++
      argument.value.nodes.iterator
