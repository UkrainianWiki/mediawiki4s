package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}

/** The random climb over every link of a graph: from a category upwards, at each step to one of its
  * parents at random, what is the chance of coming to a topic? The topic's own is 1; that of
  * another category is the mean over all its parents of theirs, a parent that is not below the
  * topic having none.
  *
  * It holds the parents of the graph's categories, which the climbs to the topics of one graph
  * share. Nothing changes it, so several threads may climb at once.
  */
private[measure] final class Climb(graph: CategoryGraph):

  // The parents of each category, those of one next to each other, for the rounds to read fast.
  private val offsets = new Array[Int](graph.categories + 1)
  private val parents = new Array[Int](graph.links)

  graph.allCategories.foreach { child =>
    offsets(child.value + 1) = graph.linksTo(child).foldLeft(offsets(child.value)) { (at, link) =>
      parents(at) = graph.parent(link).value
      at + 1
    }
  }

  /** The chance of each category, by its number, of coming to `topic`: 0 for one that is not below
    * it. The categories are gone over in rounds until none changes by [[Climb.Settled]] or for
    * [[Climb.Rounds]] rounds.
    */
  def chances(topic: CategoryNode): IArray[Double] =
    val below = reached(topic)
    val chances = new Array[Double](graph.categories)
    chances(topic.value) = 1.0

    // One round over the categories from `at` on: the most that one of them changed. A new chance
    // is read at once by those that come after, which settles them in fewer rounds.
    @tailrec def round(at: Int, most: Double): Double =
      if at == below.length then most
      else
        val node = below(at)
        val first = offsets(node)
        val end = offsets(node + 1)
        @tailrec def sum(parent: Int, total: Double): Double =
          if parent == end then total else sum(parent + 1, total + chances(parents(parent)))
        val mean = sum(first, 0.0) / (end - first)
        val change = math.abs(mean - chances(node))
        chances(node) = mean
        round(at + 1, math.max(most, change))

    @tailrec def rounds(done: Int): Unit =
      // The topic, first of `below`, keeps its chance.
      if done < Climb.Rounds && round(1, 0.0) >= Climb.Settled then rounds(done + 1)

    rounds(0)
    IArray.unsafeFromArray(chances)

  /** The topic and every category below it, the nearest first. */
  private def reached(topic: CategoryNode): Array[Int] =
    val seen = new Array[Boolean](graph.categories)
    val found = new Array[Int](graph.categories)
    seen(topic.value) = true
    found(0) = topic.value

    @tailrec def walk(at: Int, count: Int): Int =
      if at == count then count
      else
        val more = graph.linksFrom(CategoryNode(found(at))).foldLeft(count) { (held, link) =>
          val child = graph.child(LinkId(link)).value
          if seen(child) then held
          else
            seen(child) = true
            found(held) = child
            held + 1
        }
        walk(at + 1, more)

    found.take(walk(0, 1))

object Climb:

  private val Rounds = 300
  private val Settled = 1e-9

  /** How far under the solved chance a climb may end. The rounds start from 0 and come up to it; in
    * a loop that a tenth or more of the climbs leave in a round the last one is under it by less
    * than ten times [[Settled]]. A rounding is far less. It is this small since real trees have
    * chances that are a little under a limit and not at it: a few millionths.
    */
  private val Short = 10 * Settled

  /** Whether the solved chance may be `least` or more, where the rounds gave `chance`. */
  def isReached(chance: Double, least: Double): Boolean = chance >= least - Short

  /** The chance of each category of `graph`, by its number, of coming to `topic`. */
  def chances(graph: CategoryGraph, topic: CategoryNode): IArray[Double] =
    Climb(graph).chances(topic)
