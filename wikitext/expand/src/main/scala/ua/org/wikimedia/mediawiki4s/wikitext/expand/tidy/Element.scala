package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import scala.annotation.tailrec

/** A part of a tree of HTML that is still being changed. */
sealed abstract private[wikitext] class Node:

  // scalafix:off DisableSyntax.var
  private[tidy] var parent: Option[Element] = None
  private[tidy] var previous: Option[Node] = None
  private[tidy] var next: Option[Node] = None
  // scalafix:on DisableSyntax.var

/** Text as it stands in the HTML, with its codes of characters. */
final private[wikitext] class Text(val text: String) extends Node

final private[wikitext] class Comment(val text: String) extends Node

final private[wikitext] case class Attribute(name: String, value: String)

final private[wikitext] class Element(val tag: Tag, val attributes: Vector[Attribute]) extends Node:

  // scalafix:off DisableSyntax.var
  private[tidy] var first: Option[Node] = None
  private[tidy] var last: Option[Node] = None

  /** Where it is among the open elements, and among those that format text. */
  private[tidy] var open: Option[OpenElements.Place] = None
  private[tidy] var formatting: Option[FormattingElements.Entry] = None
  // scalafix:on DisableSyntax.var

  /** Whether it holds a file. The text there is not formatted by what stands around it
    * (`RemexCompatBuilder`).
    */
  private[tidy] lazy val isFile: Boolean =
    tag.name == "figure" &&
      attributes.exists(one => one.name == "typeof" && OfFile.matches(one.value))

  /** What the wrapping of loose text knows of it. */
  private[tidy] val wrapping = Wrapping()

  def children: Iterator[Node] = Iterator.unfold(first)(_.map(node => (node, node.next)))

  /** An empty element of the same tag. */
  private[tidy] def copy: Element = Element(tag, attributes)

  private[tidy] def append(node: Node): Unit =
    leave(node)
    link(last, Some(node))
    link(Some(node), None)
    node.parent = Some(this)

  private[tidy] def insertBefore(following: Node, node: Node): Unit =
    leave(node)
    link(following.previous, Some(node))
    link(Some(node), Some(following))
    node.parent = Some(this)

  /** Puts nothing in the place of a node that is moved. MediaWiki does so, and asks later what the
    * last child is.
    */
  private def leave(node: Node): Unit = node.parent.foreach(_.empty(node))

  private[tidy] def empty(node: Node): Unit =
    val nothing = Text("")
    val (before, after) = (node.previous, node.next)
    link(before, Some(nothing))
    link(Some(nothing), after)
    nothing.parent = Some(this)
    node.parent = None
    node.previous = None
    node.next = None

  /** Makes two of its children neighbours; none is its beginning or its end. */
  private def link(before: Option[Node], after: Option[Node]): Unit =
    before.fold { first = after }(_.next = after)
    after.fold { last = before }(_.previous = before)

  /** Gives all its children to `other`, which has none. */
  private[tidy] def giveChildren(other: Element): Unit =
    children.foreach(_.parent = Some(other))
    other.first = first
    other.last = last
    first = None
    last = None

/** The state of `RemexCompatMunger` for one element. */
final private[tidy] class Wrapping:

  // scalafix:off DisableSyntax.var
  /** The paragraph made in the element for its loose text, while more may be added to it. */
  var paragraph: Option[Element] = None

  /** The made paragraph that the element stands in. */
  var inParagraph: Option[Element] = None

  /** The element whose loose text is wrapped. */
  var base: Option[Element] = None

  /** The one that goes on in its place, after it was cut in two. */
  var goesOnAs: Option[Element] = None
  var isParagraph: Boolean = false
  var isSplit: Boolean = false
  var wantsParagraphs: Boolean = false
  var nonblank: Int = 0
  // scalafix:on DisableSyntax.var

private[tidy] object Wrapping:

  /** The element that `element` goes on as. */
  @tailrec def current(element: Element): Element = element.wrapping.goesOnAs match
    case Some(next) => current(next)
    case None       => element

/** Whether a type has the word `mw:File` with no letter of its own around it. */
private object OfFile:
  private val Word = "mw:File"

  def matches(value: String): Boolean =
    Iterator
      .iterate(value.indexOf(Word))(at => value.indexOf(Word, at + 1))
      .takeWhile(_ >= 0)
      .exists(at => !isWord(value, at - 1) && !isWord(value, at + Word.length))

  private def isWord(value: String, at: Int) =
    value.lift(at).exists(one => one == '_' || (one <= 'z' && one.isLetterOrDigit))
