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

  import Opening.{Bound, Size}

  private val walks = Walks(graph)

  /** What the topic gains when every link is open. */
  val gains: Between = turn.between(walks, turn.after)

  private val opened = turn.opened
  private val common = turn.common
  private val begun = mutable.HashSet.empty[LinkId]

  // What the topic reaches; an article that is not to be counted is as good as reached.
  private val reached = new Array[Boolean](graph.categories)
  private val held = new Array[Boolean](graph.articles)

  // What the last walk entered, in its order.
  private val categories = new Array[Int](graph.categories)
  private val articles = new Array[Int](graph.articles)

  // How many articles may still come, and for each category that a link still to open leads to at
  // most how many come with it.
  // scalafix:off DisableSyntax.var
  // The state of the walk, which an opened link changes.
  private var left = gains.counted
  // scalafix:on DisableSyntax.var
  private val ends = new Array[Boolean](graph.categories)
  private val bounds = mutable.HashMap.empty[Int, Bound]

  locally {
    val start = walks.walk(turn.topic, common)
    graph.allCategories.filter(start.reaches).foreach(node => reached(node.value) = true)
    start.articles.foreach(article => held(article.value) = true)
    turn.spoken.foreach(_.foreach(article => held(article.value) = true))
    opened.foreach(link => ends(graph.child(link).value) = true)
  }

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
    (1 until size.categories).map(categories(_)).filter(ends(_)).foreach { node =>
      val held = bounds.getOrElse(node, Bound(0, left, false))
      if held.articles > size.articles then bounds(node) = Bound(0, size.articles, false)
    }
    bounds(child.value) = Bound(size.categories, size.articles, true)
    leave(size)

  /** Opens `link`, when it is one to open for this topic. */
  def done(link: LinkId): Unit =
    if opened.contains(link) then
      val parent = graph.parent(link)
      val child = graph.child(link)
      if !reached(child.value) then
        // Asked before the walk, which may come to the parent itself by a loop.
        val leads = reached(parent.value)
        val size = enter(child)
        if leads then
          // It stays reached, so every other link brings at most what it did.
          left -= size.articles
          bounds.mapValuesInPlace((_, bound) => bound.copy(counted = false)): Unit
        else
          leave(size)
          // What leads to the link brings what is behind it too.
          leading(parent).foreach { node =>
            bounds.updateWith(node)(_.map { bound =>
              Bound(0, left.min(bound.articles + size.articles), false)
            }): Unit
          }
      begun += link

  /** Whether `link` is still to open, from what is reached into what is not. */
  private def waits(link: LinkId): Boolean =
    opened.contains(link) && !reached(graph.child(link).value) &&
      reached(graph.parent(link).value)

  private def bound(link: LinkId): Bound =
    bounds.getOrElse(graph.child(link).value, Bound(0, left, false))

  private def isOpen(link: LinkId): Boolean = common.contains(link) || begun(link)

  /** Takes `start` and all below it that was not reached as reached. */
  private def enter(start: CategoryNode): Size =
    def add(node: CategoryNode, end: Int): Int =
      if reached(node.value) then end
      else
        reached(node.value) = true
        categories(end) = node.value
        end + 1

    def hold(node: CategoryNode, from: Int): Int =
      // A count over a callback.
      var end = from // scalafix:ok DisableSyntax.var
      graph.foreachArticle(node) { article =>
        if !held(article.value) then
          held(article.value) = true
          articles(end) = article.value
          end += 1
      }
      end

    @tailrec def follow(link: Int, last: Int, end: Int): Int =
      if link == last then end
      else
        val next = if isOpen(LinkId(link)) then add(graph.child(LinkId(link)), end) else end
        follow(link + 1, last, next)

    @tailrec def walk(at: Int, end: Int, found: Int): Size =
      if at == end then Size(end, found)
      else
        val node = CategoryNode(categories(at))
        val links = graph.linksFrom(node)
        walk(at + 1, follow(links.start, links.end, end), hold(node, found))

    walk(0, add(start, 0), 0)

  /** Undoes the last [[enter]]. */
  private def leave(size: Size): Unit =
    (0 until size.categories).foreach(at => reached(categories(at)) = false)
    (0 until size.articles).foreach(at => held(articles(at)) = false)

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
            .map(link => graph.parent(link).value)
            .filter(parent => !reached(parent) && found.add(parent))
            .toList
          up(more ++ rest)
    up(List(node.value))
    found

private object Opening:

  /** How many categories and articles a walk entered. */
  private final case class Size(categories: Int, articles: Int)

  /** At most how many articles come with a category; when `counted` just so many, and so many
    * categories.
    */
  private final case class Bound(categories: Int, articles: Int, counted: Boolean)
