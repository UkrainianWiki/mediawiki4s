package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import scala.annotation.tailrec
import scala.collection.mutable

import FormattingElements.*

/** The elements that format text (`<b>`) and were not closed: they begin again where a paragraph or
  * a cell cut them off. Each cell and caption has a list of its own.
  */
final private[tidy] class FormattingElements:

  private val lists = mutable.ArrayBuffer(Entries())

  def mark(): Unit = lists += Entries()

  /** Forgets those of the last cell. */
  def clear(): Unit =
    lists.dropRightInPlace(1)
    if lists.isEmpty then lists += Entries()

  /** Adds an element; of more than three that are the same the first is forgotten. */
  def push(element: Element): Unit =
    val list = lists.last
    list.same(element).filter(_.size >= MostSame).foreach(same => list.remove(same.head))
    list.insertAfter(list.last, element)

  /** The last one of a name. */
  def named(name: String): Option[Element] = lists.last.named(name).map(_.element)

  def has(element: Element): Boolean = entry(element).isDefined

  private def entry(element: Element) = element.formatting.filter(_.list eq lists.last)

  def remove(element: Element): Unit = entry(element).foreach(lists.last.remove)

  def replace(element: Element, other: Element): Unit =
    for found <- entry(element) do
      lists.last.insertAfter(Some(found), other)
      lists.last.remove(found)

  /** `other`, of the name of the last one of that name. */
  def insertAfter(element: Element, other: Element): Unit =
    lists.last.insertAfter(entry(element), other)

  /** Whether any was cut off. */
  def hasClosed: Boolean = lists.last.last.exists(_.element.open.isEmpty)

  /** Those that were cut off, the first of them first. */
  def closed: List[Element] =
    @tailrec def back(at: Option[Entry], found: List[Element]): List[Element] = at match
      case Some(entry) if entry.element.open.isEmpty =>
        back(entry.previous, entry.element :: found)
      case _ => found
    back(lists.last.last, Nil)

private[tidy] object FormattingElements:

  private val MostSame = 3

  final class Entry(val element: Element, val list: Entries):
    // scalafix:off DisableSyntax.var
    var previous: Option[Entry] = None
    var next: Option[Entry] = None
    var previousNamed: Option[Entry] = None
    var nextNamed: Option[Entry] = None
    // scalafix:on DisableSyntax.var

  /** The list of one cell, or of the page outside its tables. */
  final class Entries:

    var last: Option[Entry] = None // scalafix:ok DisableSyntax.var
    private val byName = mutable.HashMap.empty[String, Entry]
    private val alike = mutable.HashMap.empty[(String, Set[Attribute]), Vector[Entry]]

    private def key(element: Element) = (element.tag.name, element.attributes.toSet)

    def same(element: Element): Option[Vector[Entry]] = alike.get(key(element))
    def named(name: String): Option[Entry] = byName.get(name)

    /** An element after another one, and after all of its own name but those that follow it. */
    def insertAfter(place: Option[Entry], element: Element): Unit =
      val entry = Entry(element, this)
      val name = element.tag.name
      val following = place.flatMap(_.next)
      link(place, Some(entry))
      link(Some(entry), following)
      val before = place.filter(_.element.tag.name == name).orElse(byName.get(name))
      val after = before.flatMap(_.nextNamed)
      linkNamed(name, before, Some(entry))
      linkNamed(name, Some(entry), after)
      alike.updateWith(key(element))(same => Some(same.getOrElse(Vector.empty) :+ entry)): Unit
      element.formatting = Some(entry)

    def remove(entry: Entry): Unit =
      link(entry.previous, entry.next)
      linkNamed(entry.element.tag.name, entry.previousNamed, entry.nextNamed)
      alike.updateWith(key(entry.element))(_.map(_.filterNot(_ eq entry)).filter(_.nonEmpty)): Unit
      entry.element.formatting = None

    private def link(before: Option[Entry], after: Option[Entry]): Unit =
      before.foreach(_.next = after)
      after.fold { last = before }(_.previous = before)

    private def linkNamed(name: String, before: Option[Entry], after: Option[Entry]): Unit =
      before.foreach(_.nextNamed = after)
      after match
        case Some(entry) => entry.previousNamed = before
        case None        => before.fold(byName.remove(name): Unit)(byName.update(name, _))
