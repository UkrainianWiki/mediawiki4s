package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import java.lang.StringBuilder as Written

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.CharacterReferences
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Escaping

/** HTML as a tree that an extension of MediaWiki changes and writes again
  * (`DOMUtils::setFragmentInnerHTML` and `getFragmentInnerHTML` of Parsoid). Loose text gets no
  * paragraphs, and what was written by codes of characters is written by the characters.
  */
private[wikitext] object PlainTree:

  /** The tree of `html`, in an element of its own. */
  def of(html: String): Element = Tidy.plainTree(html)

  /** The elements in `root`, in the order of their opening tags. */
  def elements(root: Element): Iterator[Element] =
    nodes(root).collect { case element: Element => element }

  /** The element in which `node` stands. */
  def parent(node: Node): Option[Element] = node.parent

  /** The attribute `name` of `element`, its codes read. */
  def attribute(element: Element, name: String): Option[String] =
    element.attributes.collectFirst:
      case Attribute(`name`, value) => CharacterReferences.decoded(value)

  /** Those of `element`, their codes read. */
  def attributes(element: Element): Vector[Attribute] =
    element.attributes.map(one => one.copy(value = CharacterReferences.decoded(one.value)))

  /** The text in `root` without that of its styles. */
  def text(root: Element): String =
    val out = Written()
    for case text: Text <- nodes(root) if !isStyle(text) do
      out.append(CharacterReferences.decoded(text.text))
    out.toString

  /** Is told of what a tree has, in the order of the page. */
  trait Reader:

    /** An element begins. Unless it is to be read, nothing in it is told, nor its end. */
    def opened(element: Element): Boolean
    def closed(element: Element): Unit

    /** A text, its codes read. */
    def read(text: String): Unit

  /** Tells `reader` of what `root` has, without taking stack. */
  def read(root: Element, reader: Reader): Unit =
    @tailrec def from(node: Node): Unit =
      val inside = node match
        case element: Element =>
          val isRead = reader.opened(element)
          if isRead && element.first.isEmpty then reader.closed(element)
          element.first.filter(_ => isRead)
        case text: Text =>
          reader.read(CharacterReferences.decoded(text.text))
          None
        case _: Comment => None
      inside.orElse(following(node, root)(reader.closed)) match
        case Some(next) => from(next)
        case None       => ()
    root.first.foreach(from)

  /** The HTML of what `root` has. An element for which `instead` gives something is written so, and
    * the others have the attributes that `attributesOf` gives.
    */
  def html(root: Element, attributesOf: Element => Vector[Attribute])(
      instead: Element => Option[String]
  ): String =
    val out = Written()

    /** Writes `node` and all after it without taking stack. */
    @tailrec def write(node: Node): Unit =
      val inside = node match
        case element: Element =>
          instead(element) match
            case Some(other) =>
              out.append(other)
              None
            case None =>
              out.append(opening(element.tag.name, attributesOf(element)))
              if element.first.isEmpty then close(element)
              element.first
        case text: Text =>
          out.append(if isStyle(text) then text.text else escaped(text.text))
          None
        case comment: Comment =>
          out.append("<!--").append(comment.text).append("-->")
          None
      inside.orElse(following(node, root)(close)) match
        case Some(next) => write(next)
        case None       => ()

    def close(element: Element): Unit =
      if !element.tag.isVoid then out.append(closing(element.tag.name)): Unit
    root.first.foreach(write)
    out.toString

  /** The opening tag of the element `name`, the whole of one that has no contents. */
  def opening(name: String, attributes: Vector[Attribute]): String =
    val written = attributes.map(one => s""" ${one.name}="${InAttribute.in(one.value)}"""")
    s"<$name${written.mkString}${if Tag(name).isVoid then " />" else ">"}"

  def closing(name: String): String = s"</$name>"

  private val InAttribute = Escaping.Replacements(
    "&" -> "&amp;",
    "<" -> "&lt;",
    "\"" -> "&quot;",
    "\u0338" -> "&#x338;"
  )
  private val InText = Escaping.Replacements("&" -> "&amp;", "<" -> "&lt;", "\u0338" -> "&#x338;")

  private def escaped(text: String): String = InText.in(CharacterReferences.decoded(text))

  private def isStyle(text: Text): Boolean = text.parent.exists(_.tag.name == "style")

  private def nodes(root: Element): Iterator[Node] =
    Iterator.unfold(root.first): next =>
      next.map(node => (node, inside(node).orElse(following(node, root)(_ => ()))))

  private def inside(node: Node): Option[Node] = node match
    case element: Element => element.first
    case _                => None

  /** The next node of `root` outside of `node`; each element that ends before it is `left`. */
  @tailrec private def following(node: Node, root: Element)(left: Element => Unit): Option[Node] =
    node.next match
      case None =>
        node.parent.filterNot(_ eq root) match
          case Some(parent) =>
            left(parent)
            following(parent, root)(left)
          case None => None
      case next => next
