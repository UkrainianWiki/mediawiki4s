package ua.org.wikimedia.mediawiki4s.wikitext.html.tidy

import scala.annotation.tailrec

import Paragraphs.{Place, isBlank}

/** What the rules of HTML 5 do to the tree and to the open elements, whatever tag asks for it
  * (https://html.spec.whatwg.org/multipage/parsing.html, as `RemexHtml` has them).
  */
final private[tidy] class TreeBuilder(copies: Copies):

  val root: Element = Element(Tag("html"), Vector.empty)
  root.wrapping.wantsParagraphs = true

  val open: OpenElements = OpenElements(root)
  val formatting: FormattingElements = FormattingElements()
  private val tree = Paragraphs(copies)

  private var fosters = false // scalafix:ok DisableSyntax.var

  /** Does `work` with what is loose in a table put before the table. */
  def fostering(work: => Unit): Unit =
    fosters = true
    work
    fosters = false

  private def place(target: Element): Place =
    if fosters && target.tag.isFostering then open.table.fold(Place.Under(root))(Place.Before(_))
    else Place.Under(target)

  def characters(text: String): Unit = tree.characters(place(open.top), text)
  def comment(text: String): Unit = tree.comment(place(open.top), text)

  /** An element without contents. */
  def insertVoid(tag: Tag, attributes: Vector[Attribute]): Unit = made(tag, attributes): Unit

  def insert(tag: Tag, attributes: Vector[Attribute]): Element =
    val element = made(tag, attributes)
    open.push(element)
    element

  private def made(tag: Tag, attributes: Vector[Attribute]): Element =
    val element = Element(tag, attributes)
    tree.insert(place(open.top), element)
    element

  def pop(): Unit = open.pop(): Unit

  /** Closes all up to an element that satisfies `isLast`, that one too. */
  @tailrec def popThrough(isLast: Element => Boolean): Unit =
    if !open.isAtBottom && !isLast(open.pop()) then popThrough(isLast)

  def popThrough(name: String): Unit = popThrough(_.tag.name == name)

  /** Closes all above the element that satisfies `isKept`. */
  @tailrec def popTo(isKept: Element => Boolean): Unit =
    if !open.isAtBottom && !isKept(open.top) then
      pop()
      popTo(isKept)

  /** Closes the items and paragraphs on top but for those called `but`. */
  @tailrec def closeImplied(but: String = ""): Unit =
    val tag = open.top.tag
    if tag.isImplied && tag.name != but then
      pop()
      closeImplied(but)

  def close(name: String): Unit =
    closeImplied(name)
    popThrough(name)

  def closeParagraph(): Unit = if open.isInScope("p") then close("p")

  /** Closes the nearest element called `name` unless a special one stands in between. */
  def closeOther(name: String): Unit = if open.isInRun(name) then close(name)

  /** Begins the formatted text again that was cut off. */
  def reconstruct(): Unit =
    val closed = formatting.closed
    if closed.nonEmpty && !isInFile && copies.make(closed.size) then
      for element <- closed do formatting.replace(element, insert(element.tag, element.attributes))

  /** The text of a file is not formatted by what stands around it (`RemexCompatBuilder`). */
  private def isInFile: Boolean =
    open.figure.exists: element =>
      element.tag.name == "figure" &&
        element.attributes.exists(one => one.name == "typeof" && OfFile.matches(one.value))

  private object OfFile:
    private val Word = "mw:File"
    def matches(value: String): Boolean =
      Iterator
        .iterate(value.indexOf(Word))(at => value.indexOf(Word, at + 1))
        .takeWhile(_ >= 0)
        .exists(at => !isWord(value, at - 1) && !isWord(value, at + Word.length))
    private def isWord(value: String, at: Int) =
      value.lift(at).exists(one => one == '_' || (one <= 'z' && one.isLetterOrDigit))

  /** The end tag of an element that formats text: closes it, also when others that were opened in
    * it are open still (the adoption agency algorithm).
    */
  def closeFormatting(name: String): Unit =
    val top = open.top
    if top.tag.name == name && !formatting.has(top) then pop() else adopt(name, MostRounds)

  @tailrec private def adopt(name: String, rounds: Int): Unit =
    if rounds > 0 then
      formatting.named(name) match
        case None                                      => closeOther(name)
        case Some(element) if element.open.isEmpty     => formatting.remove(element)
        case Some(element) if !open.isInScope(element) => ()
        case Some(element)                             =>
          special(element) match
            case None =>
              popThrough(_ eq element)
              formatting.remove(element)
            case Some(block) =>
              adopt(element, block)
              adopt(name, rounds - 1)

  /** The first special element above `element`. */
  private def special(element: Element): Option[Element] =
    above(element).find(_.tag.isSpecial)

  private def above(element: Element): Iterator[Element] =
    Iterator.unfold(element)(_.open.flatMap(_.above).map(next => (next, next)))

  /** Moves `block`, which was opened in `element`, out of it, and what `block` has into a copy of
    * `element`.
    */
  private def adopt(element: Element, block: Element): Unit =
    val between = above(element).takeWhile(_ ne block).toVector.reverse
    val outer = element.open.flatMap(_.below).getOrElse(root)
    val copied = between.zipWithIndex.flatMap: (node, at) =>
      if at >= MostCopied then formatting.remove(node)
      if formatting.has(node) then
        val copy = node.copy
        formatting.replace(node, copy)
        open.replace(node, copy)
        Some(copy)
      else
        open.remove(node)
        None
    val chain = block +: copied
    tree.insert(place(outer), chain.last)
    for (inner, holder) <- chain.zip(chain.drop(1)).reverse do
      tree.insert(Place.Under(holder), inner)
    val copy = element.copy
    tree.moveChildren(block, copy)
    formatting.insertAfter(copied.headOption.getOrElse(element), copy)
    formatting.remove(element)
    open.remove(element)
    open.insertAbove(block, copy)

  /** The rules count the rounds, and so many elements between the two are copied. */
  private val MostRounds = 8
  private val MostCopied = 3

  /** Text of the page, and what was cut off before it. */
  def text(text: String): Unit =
    reconstruct()
    characters(text)

  /** Text in a table outside its cells. */
  def tableText(texts: Iterable[String]): Unit =
    if texts.forall(isBlank) then texts.foreach(characters)
    else fostering(texts.foreach(text))
