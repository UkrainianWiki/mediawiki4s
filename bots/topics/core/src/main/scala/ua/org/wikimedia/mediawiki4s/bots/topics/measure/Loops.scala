package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.util.Arrays

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.LinkSet
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}

/** The strongly connected components of a graph over a set of its links that are loops, by Tarjan's
  * method, its recursion kept on a stack of its own.
  */
private[measure] final class Loops private (graph: CategoryGraph, over: LinkSet):

  private val NotSeen = -1

  // The order in which a category was first seen, and the earliest one it leads back to.
  private val seen = new Array[Int](graph.categories)
  private val back = new Array[Int](graph.categories)
  // The categories seen whose set is not closed yet, and whether each is one of them.
  private val open = new Array[Int](graph.categories)
  private val isOpen = new Array[Boolean](graph.categories)
  // The way down from the first category of a walk, and the next link to take from each on it.
  private val way = new Array[Int](graph.categories)
  private val next = new Array[Int](graph.categories)

  private val found = Vector.newBuilder[Vector[CategoryNode]]

  // scalafix:off DisableSyntax.var
  // The counters and stack heights of the one walk, which changes its arrays in place.
  private var visited = 0
  private var opened = 0
  private var depth = 0
  // scalafix:on DisableSyntax.var

  private def all(): Vector[Vector[CategoryNode]] =
    Arrays.fill(seen, NotSeen)
    (0 until graph.categories).foreach { node =>
      if seen(node) == NotSeen then
        enter(node)
        walk()
    }
    found.result().sortBy(set => (-set.size, set.head.value))

  private def enter(node: Int): Unit =
    seen(node) = visited
    back(node) = visited
    visited += 1
    open(opened) = node
    opened += 1
    isOpen(node) = true
    way(depth) = node
    depth += 1
    next(node) = graph.linksFrom(CategoryNode(node)).start

  @tailrec private def walk(): Unit =
    if depth > 0 then
      val node = way(depth - 1)
      if next(node) < graph.linksFrom(CategoryNode(node)).end then
        val link = LinkId(next(node))
        next(node) += 1
        if over.contains(link) then
          val child = graph.child(link).value
          if seen(child) == NotSeen then enter(child)
          else if isOpen(child) then back(node) = back(node).min(seen(child))
      else leave(node)
      walk()

  private def leave(node: Int): Unit =
    depth -= 1
    if depth > 0 then back(way(depth - 1)) = back(way(depth - 1)).min(back(node))
    if back(node) == seen(node) then close(node)

  /** Takes off the open categories down to `first`, which are one set. */
  private def close(first: Int): Unit =
    @tailrec def take(set: List[Int]): List[Int] =
      opened -= 1
      val node = open(opened)
      isOpen(node) = false
      if node == first then node :: set else take(node :: set)
    val set = take(Nil)
    if set.sizeIs > 1 || toItself(first) then found += set.sorted.map(CategoryNode(_)).toVector

  private def toItself(node: Int): Boolean =
    graph.linksFrom(CategoryNode(node)).exists { number =>
      val link = LinkId(number)
      over.contains(link) && graph.child(link).value == node
    }

private[measure] object Loops:

  def apply(graph: CategoryGraph, over: LinkSet): Vector[Vector[CategoryNode]] =
    require(over.links == graph.links, "the links are of another graph")
    new Loops(graph, over).all()
