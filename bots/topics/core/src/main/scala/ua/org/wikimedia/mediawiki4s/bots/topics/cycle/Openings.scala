package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.topics.measure.Walks
import ua.org.wikimedia.mediawiki4s.bots.topics.{AtOnce, LinkSet}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}

/** The opening of links. What a link brings is counted by a walk from it into what the topic does
  * not reach yet, which would take long for thousands of links; so for each a number is kept that
  * it cannot be above, and only a link whose number is the highest is counted. When the highest is
  * a counted one, no other can bring more: the best is found exactly.
  */
private[cycle] final class Openings private (
    graph: CategoryGraph,
    val whole: Int,
    val leftOut: Int,
    links: Vector[LinkId],
    topics: Vector[Opening]
) extends Movement:

  import Openings.Entry

  def best: Option[Turned] =
    val queue = mutable.PriorityQueue.empty[Entry]
    def add(link: LinkId): Unit =
      val most = topics.map(_.most(link)).sum
      if most > 0 then queue += Entry(link, most)

    @tailrec def next(): Option[LinkId] =
      if queue.isEmpty then None
      else
        val link = queue.dequeue().link
        // Counting one link lowers the numbers of others, so the entry may be too high.
        val open = topics.filter(!_.counted(link))
        val most = topics.map(_.most(link)).sum
        if most == 0 then next()
        else if queue.headOption.exists(_.above(Entry(link, most))) then
          add(link)
          next()
        else if open.isEmpty then Some(link)
        else
          open.foreach(_.count(link))
          add(link)
          next()

    links.foreach(add)
    next().map { link =>
      Movement.turned(graph, link, topics.flatMap(_.part(link)), topics.map(_.open).toMap)
    }

  def done(link: LinkId): Openings =
    topics.foreach(_.done(link))
    this

private[cycle] object Openings:

  def apply(graph: CategoryGraph, turns: Vector[Turn]): Openings =
    // A topic to which no link opens gains nothing.
    val opening = turns.filter(_.opened.size > 0)
    val topics = AtOnce(opening)(Opening(graph, _))
    val links = Vector.newBuilder[LinkId]
    opening.map(_.opened).reduceOption(_ | _).foreach(_.foreach(links += _))
    new Openings(
      graph,
      topics.map(_.gains.counted).sum,
      topics.map(_.gains.leftOut).sum,
      links.result(),
      topics
    )

  private final case class Entry(link: LinkId, most: Int):

    /** Whether it is looked at first. */
    def above(other: Entry): Boolean =
      most > other.most || (most == other.most && link.value < other.link.value)

  private given Ordering[Entry] = Ordering.by(entry => (entry.most, -entry.link.value))

/** One topic while links open to it, one after another. Its state changes: a single thread uses it.
  */
private final class Opening(graph: CategoryGraph, turn: Turn):

  import Opening.Bound

  private val walks = Walks(graph)

  /** What the topic gains when every link is open. */
  val gains: Between = turn.between(walks, turn.after)

  private val opened = turn.opened
  private val common = turn.common
  private val begun = mutable.HashSet.empty[LinkId]

  private val beyond = Beyond(graph, walks.walk(turn.topic, common), turn.spoken)

  // How many articles may still come, and for each category that a link still to open leads to at
  // most how many come with it.
  // scalafix:off DisableSyntax.var
  // The state of the walk, which an opened link changes.
  private var left = gains.counted
  // scalafix:on DisableSyntax.var
  private val ends = new Array[Boolean](graph.categories)
  private val bounds = mutable.HashMap.empty[Int, Bound]

  opened.foreach(link => ends(graph.child(link).value) = true)

  /** The topic and the links open to it now. */
  def open: (CategoryNode, LinkSet) = turn.topic -> (common | LinkSet.of(graph.links, begun))

  /** A number that the articles which `link` alone brings are not above. */
  def most(link: LinkId): Int = if waits(link) then bound(link).articles else 0

  /** Whether [[most]] is what `link` brings. */
  def counted(link: LinkId): Boolean = !waits(link) || bound(link).counted

  /** What `link`, which is counted, brings. */
  def part(link: LinkId): Option[Part] =
    Option.when(waits(link) && bound(link).articles > 0) {
      Part(turn.topic, bound(link).categories, bound(link).articles)
    }

  /** Counts what `link` brings. What it leads to on the way brings no more than it does. */
  def count(link: LinkId): Unit =
    val child = graph.child(link)
    val size = enter(child)
    beyond.entered(size).drop(1).map(_.value).filter(ends(_)).foreach { node =>
      val held = bounds.getOrElse(node, Bound(0, left, false))
      if held.articles > size.articles then bounds(node) = Bound(0, size.articles, false)
    }
    bounds(child.value) = Bound(size.categories, size.articles, true)
    beyond.leave(size)

  /** Opens `link`, when it is one to open for this topic. */
  def done(link: LinkId): Unit =
    if opened.contains(link) then
      val parent = graph.parent(link)
      val child = graph.child(link)
      if !beyond.reaches(child) then
        // Asked before the walk, which may come to the parent itself by a loop.
        val leads = beyond.reaches(parent)
        val size = enter(child)
        if leads then
          // It stays reached, so every other link brings at most what it did.
          left -= size.articles
          bounds.mapValuesInPlace((_, bound) => bound.copy(counted = false)): Unit
        else
          beyond.leave(size)
          // What leads to the link brings what is behind it too.
          leading(parent).foreach { node =>
            bounds.updateWith(node)(_.map { bound =>
              Bound(0, left.min(bound.articles + size.articles), false)
            }): Unit
          }
      begun += link

  /** Whether `link` is still to open, from what is reached into what is not. */
  private def waits(link: LinkId): Boolean =
    opened.contains(link) && beyond.leadsOut(link)

  private def bound(link: LinkId): Bound =
    bounds.getOrElse(graph.child(link).value, Bound(0, left, false))

  private def isOpen(link: LinkId): Boolean = common.contains(link) || begun(link)

  private def enter(start: CategoryNode): Beyond.Size = beyond.enter(Vector(start), isOpen)

  /** The categories not reached from which open links lead to `node`, itself among them. */
  private def leading(node: CategoryNode): collection.Set[Int] =
    val found = mutable.HashSet(node.value)
    @tailrec def up(from: List[Int]): Unit =
      from match
        case Nil          => ()
        case next :: rest =>
          val more = graph
            .linksTo(CategoryNode(next))
            .filter(isOpen)
            .map(graph.parent(_))
            .filter(parent => !beyond.reaches(parent) && found.add(parent.value))
            .map(_.value)
            .toList
          up(more ++ rest)
    up(List(node.value))
    found

private object Opening:

  /** At most how many articles come with a category; when `counted` just so many, and so many
    * categories.
    */
  private final case class Bound(categories: Int, articles: Int, counted: Boolean)
