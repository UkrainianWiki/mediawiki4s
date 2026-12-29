package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import scala.annotation.tailrec

import Paragraphs.*

/** Puts nodes into the tree, and what stands loose in the page or in a `<blockquote>` into
  * paragraphs, at each insertion as MediaWiki's `RemexCompatMunger` does: the element into which a
  * tag wants its node may be one that was cut in two meanwhile, or have a paragraph open.
  */
final private[tidy] class Paragraphs(copies: Copies):

  private val base = Element(Tag("p"), Vector.empty)

  def characters(place: Place, text: String): Unit =
    val isLoose = !isBlank(text)
    place match
      case Place.Before(table) =>
        for parent <- table.parent do
          if isLoose then parent.wrapping.nonblank += 1
          parent.insertBefore(table, Text(text))
      case Place.Under(element) =>
        val parent = inside(element)
        val known = parent.wrapping
        val holder =
          if known.wantsParagraphs && isLoose then wrapper(parent)
          else if known.isSplit && known.inParagraph.isEmpty then split(parent, isInline = true)
          else parent
        if isLoose then holder.wrapping.nonblank += 1
        holder.append(Text(text))

  def comment(place: Place, text: String): Unit = place match
    case Place.Before(table)  => table.parent.foreach(_.insertBefore(table, Comment(text)))
    case Place.Under(element) => inside(element).append(Comment(text))

  def insert(place: Place, element: Element): Unit = place match
    case Place.Before(table) =>
      for parent <- table.parent do
        if !element.tag.isMetadata && !element.tag.isInline then leaveParagraph(parent)
        added(parent, element)
        parent.insertBefore(table, element)
    case Place.Under(target) =>
      val parent = holder(target, element)
      added(parent, element)
      parent.append(element)

  /** The element into which `element` goes, asked to go into `target`. */
  private def holder(target: Element, element: Element): Element =
    val parent = inside(target)
    val known = parent.wrapping
    val isInline = element.tag.isInline
    if element.tag.isMetadata && !isContents(element) then parent
    else if known.isParagraph && !isInline then
      val outer = parent.parent.getOrElse(parent)
      outer.wrapping.paragraph = None
      outer
    else if known.isSplit && known.inParagraph.isDefined != isInline then split(parent, isInline)
    else if known.wantsParagraphs && isInline then wrapper(parent)
    else
      if !isInline then leaveParagraph(parent)
      parent

  /** The mark of the contents box stands between paragraphs. */
  private def isContents(element: Element) =
    element.tag.name == "meta" && element.attributes.contains(ContentsMark)

  private def added(parent: Element, element: Element): Unit =
    val (outer, known) = (parent.wrapping, element.wrapping)
    outer.nonblank += 1
    if (outer.isParagraph || outer.isSplit) && element.tag.isSplit then known.isSplit = true
    if outer.isParagraph then known.inParagraph = Some(parent)
    else if outer.inParagraph.isDefined then known.inParagraph = outer.inParagraph
    if outer.base.isDefined then known.base = outer.base
    else if outer.wantsParagraphs then known.base = Some(parent)
    if element.tag.wantsParagraphs then known.wantsParagraphs = true

  /** Where a node asked to go into `element` goes. */
  private def inside(element: Element): Element = element.wrapping.goesOnAs match
    case Some(_) =>
      val current = Wrapping.current(element)
      element.wrapping.goesOnAs = Some(current)
      current
    case None => element.wrapping.paragraph.getOrElse(element)

  private def wrapper(parent: Element): Element =
    val made = Element(base.tag, base.attributes)
    made.wrapping.isParagraph = true
    made.wrapping.base = Some(parent)
    parent.append(made)
    parent.wrapping.paragraph = Some(made)
    made

  /** Cuts `node` and what it stands in, up to the paragraph or to where the paragraphs are, and
    * gives the copy of `node`: in a new paragraph, or outside of any.
    */
  private def split(node: Element, isInline: Boolean): Element =
    if copies.isExhausted then node else cutAt(node, isInline)

  private def cutAt(node: Element, isInline: Boolean): Element =
    val known = node.wrapping
    val outer = known.inParagraph.orElse(known.base)
    val cut = Iterator
      .iterate(Option(node))(_.flatMap(_.parent))
      .takeWhile(_.exists(one => !outer.exists(_ eq one)))
      .flatten
      .take(copies.left + 1)
      .toVector
    known.base
      .filter(_ => copies.make(cut.size))
      .fold(node): base =>
        val empty = cut.filter: one =>
          val isEmpty = one.wrapping.nonblank == 0
          if isEmpty then one.parent.foreach(_.wrapping.nonblank -= 1)
          isEmpty
        val start =
          if isInline then wrapper(base)
          else
            if known.inParagraph.isDefined then base.wrapping.paragraph = None
            base
        val paragraph = Option.when(isInline)(start)
        val last = cut.foldRight(start): (one, parent) =>
          val made = one.copy
          parent.append(made)
          parent.wrapping.nonblank += 1
          one.wrapping.goesOnAs = Some(made)
          made.wrapping.inParagraph = paragraph
          made.wrapping.isSplit = true
          made.wrapping.base = Some(base)
          made
        empty.foreach(one => one.parent.foreach(_.empty(one)))
        last

  /** Takes what holds `node` out of its paragraph, which it ends. */
  private def leaveParagraph(node: Element): Unit =
    for
      paragraph <- node.wrapping.inParagraph
      outer <- paragraph.parent
      if outer.last.exists(_ eq paragraph)
    do
      outer.append(outermost(node, paragraph))
      paragraph.wrapping.nonblank -= 1
      outer.wrapping.paragraph = None

  @tailrec private def outermost(node: Element, paragraph: Element): Element =
    node.wrapping.inParagraph = None
    node.parent match
      case Some(parent) if parent ne paragraph => outermost(parent, paragraph)
      case _                                   => node

  /** Puts `other`, a new element, into `element` and all that this one had into `other`. */
  @tailrec def moveChildren(element: Element, other: Element): Unit =
    element.wrapping.paragraph match
      case Some(paragraph) => moveChildren(paragraph, other)
      case None            =>
        val held = Element(base.tag, base.attributes)
        element.giveChildren(held)
        insert(Place.Under(element), other)
        held.giveChildren(other)

private[tidy] object Paragraphs:

  /** Where a node goes: as the last child of an element, or before an open table. */
  enum Place:
    case Under(element: Element)
    case Before(table: Element)

  private val ContentsMark = Attribute("property", "mw:PageProp/toc")

  def isBlank(text: String): Boolean = text.forall(isBlank)

  def isBlank(character: Char): Boolean =
    character == ' ' || character == '\n' || character == '\t' || character == '\r' ||
      character == '\f'

/** How many elements the repair may still make by itself. Formatted text that is never closed
  * begins again in every paragraph, so a small page could ask for more of them than fit anywhere.
  */
final private[tidy] class Copies(most: Int):

  var left: Int = most // scalafix:ok DisableSyntax.var

  /** Some were asked for that were not made: from then on none are, and nobody looks how many. */
  var isExhausted: Boolean = false // scalafix:ok DisableSyntax.var

  /** Whether `count` more may be made, which only the first refusal tells. */
  def make(count: Int): Boolean =
    val may = !isExhausted && count <= left
    if may then left -= count else isExhausted = true
    may
