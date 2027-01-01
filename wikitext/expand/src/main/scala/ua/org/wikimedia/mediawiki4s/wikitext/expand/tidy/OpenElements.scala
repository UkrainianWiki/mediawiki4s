package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import scala.collection.mutable

import OpenElements.*

/** The elements that are open, the outermost at the bottom. Whether one of a name can be reached is
  * known without a search, whatever number of them a page opens.
  */
final private[tidy] class OpenElements(bottom: Element):

  private val scopes = Reach(_.endsScope)
  private val lists = Reach(_.endsList)
  private val items = Reach(_.endsItem)
  private val tables = Reach(_.endsTable)

  /** All since the last special element. */
  private val runs = Reach(_.isSpecial)

  private val ofTables = mutable.ArrayBuffer.empty[Element]
  private val figures = mutable.ArrayBuffer.empty[Element]

  private var last = bottom // scalafix:ok DisableSyntax.var
  bottom.open = Some(Place(scopes.last, runs.last))

  def top: Element = last
  def isAtBottom: Boolean = last eq bottom

  def push(element: Element): Unit =
    val tag = element.tag
    val place = Place(scopes.push(tag), runs.push(tag))
    if tag.isItem || tag.endsList then lists.push(tag): Unit
    if tag.isItem || tag.endsItem then items.push(tag): Unit
    if tag.isOfTable then
      tables.push(tag): Unit
      ofTables += element
    if tag.isFigure then figures += element
    place.below = Some(last)
    last.open.foreach(_.above = Some(element))
    element.open = Some(place)
    last = element

  def pop(): Element =
    val element = last
    val tag = element.tag
    for place <- element.open; below <- place.below do
      scopes.pop(tag)
      runs.pop(tag)
      if tag.isItem || tag.endsList then lists.pop(tag)
      if tag.isItem || tag.endsItem then items.pop(tag)
      if tag.isOfTable then
        tables.pop(tag)
        ofTables.dropRightInPlace(1)
      if tag.isFigure then figures.dropRightInPlace(1)
      below.open.foreach(_.above = None)
      element.open = None
      last = below
    element

  /** Takes an element that is not special from wherever it stands. */
  def remove(element: Element): Unit =
    if element eq last then pop(): Unit
    else
      for place <- element.open do
        place.scope.less(element.tag.name)
        place.run.less(element.tag.name)
        link(place.below, place.above)
        element.open = None

  /** Puts `other`, of the same name, in the place of `element`. */
  def replace(element: Element, other: Element): Unit =
    for place <- element.open do
      other.open = element.open
      link(place.below, Some(other))
      link(Some(other), place.above)
      element.open = None
      if element eq last then last = other

  /** Puts an element that is not special above `element`, a special one. */
  def insertAbove(element: Element, other: Element): Unit =
    if element eq last then push(other)
    else
      for place <- element.open do
        val made = Place(place.scope, place.run)
        place.scope.more(other.tag.name)
        place.run.more(other.tag.name)
        other.open = Some(made)
        link(Some(other), place.above)
        link(Some(element), Some(other))

  private def link(below: Option[Element], above: Option[Element]): Unit =
    below.flatMap(_.open).foreach(_.above = above)
    above.flatMap(_.open).foreach(_.below = below)

  def isInScope(name: String): Boolean = scopes.last.has(name)
  def isInScope(element: Element): Boolean = element.open.exists(_.scope eq scopes.last)
  def isInList(name: String): Boolean = lists.last.has(name)
  def isInItems(name: String): Boolean = items.last.has(name)
  def isInTable(name: String): Boolean = tables.last.has(name)
  def isInRun(name: String): Boolean = runs.last.has(name)

  /** The innermost part of a table, the table itself or a cell. */
  def ofTable: Option[Element] = ofTables.lastOption
  def table: Option[Element] = ofTables.reverseIterator.find(_.tag.name == "table")
  def figure: Option[Element] = figures.lastOption

private[tidy] object OpenElements:

  /** Where an open element stands. */
  final class Place(val scope: Part, val run: Part):
    // scalafix:off DisableSyntax.var
    var below: Option[Element] = None
    var above: Option[Element] = None
    // scalafix:on DisableSyntax.var

  /** How many elements of each name a part of the open ones has. */
  final class Part:
    private val counts = mutable.HashMap.empty[String, Int]

    def has(name: String): Boolean = counts.contains(name)
    def more(name: String): Unit = counts.update(name, counts.getOrElse(name, 0) + 1)
    def less(name: String): Unit =
      counts.updateWith(name)(_.map(_ - 1).filter(_ > 0)): Unit

  /** The open elements in parts, each begun by an element at which a search ends. */
  final private class Reach(begins: Tag => Boolean):
    private val parts = mutable.ArrayBuffer(Part())

    def last: Part = parts.last

    def push(tag: Tag): Part =
      if begins(tag) then parts += Part()
      last.more(tag.name)
      last

    def pop(tag: Tag): Unit =
      if begins(tag) then parts.dropRightInPlace(1) else last.less(tag.name)
