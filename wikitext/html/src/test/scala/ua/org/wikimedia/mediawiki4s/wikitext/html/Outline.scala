package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.CharacterReferences

/** The tables and lists of a page's HTML, to be held against those that the parser reads. */
object Outline:

  /** A table, a list or a part of one, by the name of its element; `references` and `gallery` are
    * the lists that these tags make. `words` is the text in it that is in none of its `children`:
    * without files and the marks of footnotes, each run of blanks as one. Text that a table has
    * outside of its cells is in the words of the table.
    */
  final case class Block(kind: String, words: String, children: Vector[Block]):

    /** This block and those in it, a block before its children. No depth takes stack. */
    def all: Iterator[Block] = Iterator.unfold(List(this)):
      case first :: rest => Some(first -> (first.children.toList ++ rest))
      case Nil           => None

    def of(kinds: String*): Vector[Block] = children.filter(one => kinds.contains(one.kind))

  /** The outermost blocks of `html`, as MediaWiki writes it: each tag closed. */
  def ofHtml(html: String): Vector[Block] = Reading(html).read()

  private val Blocks = "table caption tr td th ul ol dl li dt dd".split(' ').toSet

  /** Elements that never close. */
  private val Empty = "br hr img wbr meta link source track col input".split(' ').toSet

  /** Elements after and before which a word ends. */
  private val Parting =
    "br hr p div h1 h2 h3 h4 h5 h6 pre blockquote center figure".split(' ').toSet ++ Blocks

  private val Hidden = "style script figure".split(' ').toSet

  private val HiddenBy =
    """class="[^"]*\b(?:reference|mw-editsection|mw-empty-elt)\b(?!-)|typeof="mw:File""".r.unanchored

  private val NoList = """class="[^"]*\b(references|gallery)\b(?!-)""".r.unanchored

  /** The name of an element, or what a list is that the wiki makes for footnotes or pictures. */
  private def kindOf(name: String, attributes: String): String = attributes match
    case NoList(kind) if name == "ol" || name == "ul" => kind
    case _                                            => name

  private val Tag = """(?s)<(/?)([A-Za-z][A-Za-z0-9]*)([^>]*)>|<!--.*?-->""".r

  private val Blanks = """[\s\u00a0]++""".r

  /** An element that is not closed yet: a block with what is in it so far, or any other. */
  final private class Open(
      val name: String,
      val isHidden: Boolean,
      val isBlock: Boolean,
      kind: String
  ):
    val words: StringBuilder = StringBuilder()
    val children: mutable.ArrayBuffer[Block] = mutable.ArrayBuffer.empty

    def block: Block =
      Block(kind, Blanks.replaceAllIn(words.toString, " ").trim, children.toVector)

  final private class Reading(html: String):
    private val page = Open("", isHidden = false, isBlock = true, "")
    private val open = mutable.Stack(page)

    /** Those of [[open]] that are blocks. */
    private val blocks = mutable.Stack(page)

    def read(): Vector[Block] =
      val end = Tag
        .findAllMatchIn(html)
        .foldLeft(0): (from, tag) =>
          write(html.substring(from, tag.start))
          Option(tag.group(2)).foreach: name =>
            if tag.group(1).nonEmpty then close(name.toLowerCase)
            else begin(name.toLowerCase, tag.group(3))
          tag.end
      write(html.substring(end))
      closeTo(1)
      page.children.toVector

    private def write(text: String): Unit =
      if !open.top.isHidden then blocks.top.words ++= CharacterReferences.decoded(text)

    private def begin(name: String, attributes: String): Unit =
      if Parting(name) then write(" ")
      if !Empty(name) then
        val isHidden =
          open.top.isHidden || Hidden(name) || HiddenBy.findFirstIn(attributes).isDefined
        val element = Open(name, isHidden, Blocks(name) && !isHidden, kindOf(name, attributes))
        open.push(element)
        if element.isBlock then blocks.push(element): Unit

    private def close(name: String): Unit =
      val at = open.indexWhere(_.name == name)
      if at >= 0 then closeTo(open.size - at - 1)
      if Parting(name) then write(" ")

    @tailrec private def closeTo(size: Int): Unit =
      if open.size > size then
        val closed = open.pop()
        if closed.isBlock then
          blocks.pop(): Unit
          blocks.top.children += closed.block
        closeTo(size)
