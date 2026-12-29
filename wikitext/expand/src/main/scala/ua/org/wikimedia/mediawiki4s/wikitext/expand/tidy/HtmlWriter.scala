package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import java.lang.StringBuilder as Written

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Codes

/** The HTML of a tree, as `RemexCompatFormatter` writes it, each text changed by `ofText`. */
final private[tidy] class HtmlWriter(root: Element, ofText: String => String):

  private val out = Written()

  /** Where the contents of the open tags begin, the innermost last. */
  private val contents = mutable.ArrayBuffer.empty[Int]

  /** After a `<pre>`, whose first line's end a browser leaves out. */
  private var afterPre = -1 // scalafix:ok DisableSyntax.var

  def written: String =
    root.first.foreach(write)
    out.toString

  /** Writes `node` and all after it in the tree, without taking stack. */
  @tailrec private def write(node: Node): Unit =
    val inside = node match
      case element: Element =>
        begin(element)
        if element.first.isEmpty then finish(element)
        element.first
      case text: Text =>
        writeText(text)
        None
      case comment: Comment =>
        out.append("<!--").append(comment.text).append("-->")
        None
    inside.orElse(after(node)) match
      case Some(next) => write(next)
      case None       => ()

  /** The next node outside of `node`, with the end tags that stand before it. */
  @tailrec private def after(node: Node): Option[Node] = node.next match
    case None =>
      node.parent.filterNot(_ eq root) match
        case Some(parent) =>
          finish(parent)
          after(parent)
        case None => None
    case next => next

  private def isBare(element: Element) =
    element.wrapping.isParagraph && element.wrapping.nonblank == 0

  private def begin(element: Element): Unit =
    val name = element.tag.name
    if !isBare(element) then
      out.append('<').append(name)
      for Attribute(name, value) <- element.attributes do
        val escaped = value.replace("\u00a0", "&#160;").replace("\"", "&quot;")
        out.append(' ').append(name).append("=\"").append(Codes.normal(escaped)).append('"')
      out.append(if element.tag.isVoid then " />" else ">")
      if name == "pre" then afterPre = out.length
    contents += out.length

  private def finish(element: Element): Unit =
    val start = contents.remove(contents.length - 1)
    val tag = element.tag
    if !isBare(element) && !tag.isVoid then
      if tag.isMarkedEmpty && element.attributes.isEmpty && !element.wrapping.isParagraph &&
        isBlank(start)
      then out.insert(start - 1, " class=\"mw-empty-elt\""): Unit
      out.append("</").append(tag.name).append('>'): Unit

  @tailrec private def isBlank(from: Int): Boolean =
    from == out.length || (Paragraphs.isBlank(out.charAt(from)) && isBlank(from + 1))

  private def writeText(node: Text): Unit =
    val text = node.text
    if text.startsWith("\n") && afterPre == out.length then out.append('\n'): Unit
    if node.parent.exists(_.tag.name == "style") then out.append(text): Unit
    else out.append(Codes.normal(ofText(escaped(text)))): Unit

  private def escaped(text: String): String =
    if text.exists(one => one == '<' || one == '>' || one == '\u00a0' || one == '\u0338') then
      text
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\u00a0", "&#160;")
        .replace("\u0338", "&#x338;")
    else text
