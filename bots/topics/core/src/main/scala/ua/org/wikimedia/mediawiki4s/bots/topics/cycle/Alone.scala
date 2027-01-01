package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import java.util.Arrays

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{ArticleCategories, LinkSet}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.ArticleSet
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleNode,
  CategoryGraph,
  CategoryNode,
  LinkId
}

/** What each link of a set brings to a topic that no other way does: what the topic reaches over
  * the set and would no longer reach without this one link. It is exact, loops and all, and is
  * worked out for every link at once.
  *
  * A category stands '''over''' another when every way from the topic to the other goes through it.
  * Those over a category are in one row, so the categories make a tree, the dominator tree of the
  * walk; what is lost without a category is what is below it there. A link is the only way into the
  * category it leads to when each other link into that one comes from below it, which is a loop:
  * then the link brings what the category does, and else it brings nothing alone. An article is a
  * leaf of the tree, under the lowest category that is over all of its categories.
  *
  * The tree is found as Cooper, Harvey and Kennedy do ("A Simple, Fast Dominance Algorithm"): the
  * categories are gone over, the topic first and each one mostly after those it is reached from,
  * until none of them changes.
  *
  * @param places
  *   each category's place in that order, or [[Alone.Nowhere]] when it is not reached
  * @param above
  *   for each place that of the category next over it, a lower one; the topic's is its own
  * @param first
  *   for each place a number, such that the categories below it have those that follow
  * @param sizes
  *   for each place how many categories are below it, itself among them
  */
private[cycle] final class Alone private (
    graph: CategoryGraph,
    over: LinkSet,
    places: Array[Int],
    above: Array[Int],
    first: Array[Int],
    sizes: Array[Int]
):

  /** Whether the topic reaches `node`. */
  def reaches(node: CategoryNode): Boolean = places(node.value) != Alone.Nowhere

  /** Whether `link` is one of the set and the only way into the category it leads to. */
  def onlyWay(link: LinkId): Boolean =
    val child = places(graph.child(link).value)
    // The only way in is from the category next over it. So at most one link into each category
    // has the others looked at, however many lead back to it.
    over.contains(link) && reaches(graph.parent(link)) && child != Alone.Topic &&
    above(child) == places(graph.parent(link).value) &&
    graph.linksTo(graph.child(link)).filter(l => l != link && over.contains(l)).forall { other =>
      val parent = places(graph.parent(other).value)
      parent == Alone.Nowhere || below(parent, child)
    }

  /** How many categories only `link` brings. */
  def categories(link: LinkId): Int =
    if onlyWay(link) then sizes(places(graph.child(link).value)) else 0

  /** For each link, how many of the articles `counted` only it brings. */
  def articles(counted: ArticleSet): LinkId => Int =
    // At each place in the tree's order, how many are before it.
    val before = new Array[Int](above.length + 1)
    counted.foreach { article =>
      val home = homes(article.value)
      if home != Alone.Nowhere then before(first(home) + 1) += 1
    }
    above.indices.foreach(at => before(at + 1) += before(at))
    brought(before)

  /** The same for the links `asked` alone, of all the articles but those `left` out: only the
    * categories below one of these links are looked at, which are few of those that a topic
    * reaches.
    */
  def articles(
      asked: LinkSet,
      left: Option[ArticleSet],
      categoriesOf: ArticleCategories
  ): LinkId => Int =
    val beneath = under(asked)

    /** The lowest place over all of the article's categories from `at` on that are reached, `held`
      * being that of those before; [[Alone.Nowhere]] when one of them is not below such a link, for
      * then no such link alone brings the article.
      */
    @tailrec def home(at: Int, end: Int, held: Int): Int =
      if at == end then held
      else
        val place = places(categoriesOf.at(at).value)
        if place == Alone.Nowhere then home(at + 1, end, held)
        else if !beneath(place) then Alone.Nowhere
        else if held == Alone.Nowhere then home(at + 1, end, place)
        else home(at + 1, end, Alone.common(above, held, place))

    @tailrec def firstReached(at: Int): CategoryNode =
      val node = categoriesOf.at(at)
      if reaches(node) then node else firstReached(at + 1)

    // At each place in the tree's order, how many are before it.
    val before = new Array[Int](above.length + 1)
    (0 until graph.categories).foreach { number =>
      val node = CategoryNode(number)
      if reaches(node) && beneath(places(number)) then
        graph.foreachArticle(node) { article =>
          val in = categoriesOf.of(article)
          // An article is counted by the first of its categories.
          if firstReached(in.start) == node && !left.exists(_.contains(article)) then
            val place = home(in.start, in.end, Alone.Nowhere)
            if place != Alone.Nowhere then before(first(place) + 1) += 1
        }
    }
    above.indices.foreach(at => before(at + 1) += before(at))
    brought(before)

  /** Those of the articles `among` that only `link` brings, in the order of their numbers. */
  def broughtBy(link: LinkId, among: ArticleSet): Vector[ArticleNode] =
    val brings = bringing(link)
    val found = Vector.newBuilder[ArticleNode]
    among.foreach(article => if brings(article) then found += article)
    found.result()

  /** Whether only `link` brings an article. */
  def bringing(link: LinkId): ArticleNode => Boolean =
    if onlyWay(link) then
      val child = places(graph.child(link).value)
      article =>
        val home = homes(article.value)
        home != Alone.Nowhere && below(home, child)
    else _ => false

  /** Whether some one link alone brings `article`. */
  def bySomeLink(article: ArticleNode): Boolean =
    val home = homes(article.value)
    home != Alone.Nowhere && entered(home)

  /** What a link brings, `before` having for each place how many articles are before it. */
  private def brought(before: Array[Int]): LinkId => Int =
    link =>
      if onlyWay(link) then
        val child = places(graph.child(link).value)
        before(first(child) + sizes(child)) - before(first(child))
      else 0

  /** For each place whether a link is the only way into it or into a category over it. */
  private lazy val entered: Array[Boolean] = under(over)

  /** The same of the links `among` alone. */
  private def under(among: LinkSet): Array[Boolean] =
    val found = new Array[Boolean](above.length)
    among.foreach(link => if onlyWay(link) then found(places(graph.child(link).value)) = true)
    // The one over it has a lower place.
    above.indices.foreach(at => found(at) ||= found(above(at)))
    found

  /** Whether the place `at` is `top` or below it. */
  private def below(at: Int, top: Int): Boolean =
    first(at) >= first(top) && first(at) < first(top) + sizes(top)

  /** For each article the place of the lowest category over all of those it is in. */
  private lazy val homes: Array[Int] =
    val found = new Array[Int](graph.articles)
    Arrays.fill(found, Alone.Nowhere)
    graph.allCategories.filter(reaches).foreach { node =>
      val place = places(node.value)
      graph.foreachArticle(node) { article =>
        val held = found(article.value)
        found(article.value) =
          if held == Alone.Nowhere then place else Alone.common(above, held, place)
      }
    }
    found

private[cycle] object Alone:

  private val Nowhere = -1

  /** The topic's place. */
  private val Topic = 0

  /** What the links `over` bring to `topic`. */
  def apply(graph: CategoryGraph, topic: CategoryNode, over: LinkSet): Alone =
    val order = ordered(graph, topic, over)
    val places = new Array[Int](graph.categories)
    Arrays.fill(places, Nowhere)
    order.indices.foreach(at => places(order(at)) = at)
    val above = tree(Entries.of(graph, over, order, places))
    val sizes = new Array[Int](order.length)
    Arrays.fill(sizes, 1)
    order.indices.drop(1).reverse.foreach(at => sizes(above(at)) += sizes(at))
    // The categories below one share the numbers after its own among them.
    val first = new Array[Int](order.length)
    val free = new Array[Int](order.length)
    order.indices.foreach { at =>
      if at != Topic then
        first(at) = free(above(at))
        free(above(at)) += sizes(at)
      free(at) = first(at) + 1
    }
    new Alone(graph, over, places, above, first, sizes)

  /** The categories that `topic` reaches, each after those it is reached from but for the loops:
    * the order in which a walk that goes deep first leaves them, turned round.
    */
  private def ordered(graph: CategoryGraph, topic: CategoryNode, over: LinkSet): Array[Int] =
    val seen = new Array[Boolean](graph.categories)
    // The way to the category that is walked: each one's number, and its next link.
    val way = new Array[Int](graph.categories)
    val next = new Array[Int](graph.categories)
    val left = new Array[Int](graph.categories)

    def enter(node: CategoryNode, depth: Int): Unit =
      seen(node.value) = true
      way(depth) = node.value
      next(depth) = graph.linksFrom(node).start

    @tailrec def unseen(link: Int, end: Int): Int =
      if link == end || (over.contains(LinkId(link)) && !seen(graph.child(LinkId(link)).value))
      then link
      else unseen(link + 1, end)

    @tailrec def walk(depth: Int, done: Int): Int =
      if depth < 0 then done
      else
        val end = graph.linksFrom(CategoryNode(way(depth))).end
        val link = unseen(next(depth), end)
        if link == end then
          left(done) = way(depth)
          walk(depth - 1, done + 1)
        else
          next(depth) = link + 1
          enter(graph.child(LinkId(link)), depth + 1)
          walk(depth + 1, done)

    enter(topic, 0)
    left.take(walk(0, 0)).reverse

  /** For each place that of the category next over it. */
  private def tree(entries: Entries): Array[Int] =
    val above = new Array[Int](entries.places)
    Arrays.fill(above, Nowhere)
    above(Topic) = Topic

    /** The lowest that is over all from which `at` is reached, as far as they are known. */
    def over(at: Int): Int =
      @tailrec def from(entry: Int, held: Int): Int =
        if entry == entries.end(at) then held
        else
          val parent = entries.parent(entry)
          val known =
            if above(parent) == Nowhere then held
            else if held == Nowhere then parent
            else common(above, held, parent)
          from(entry + 1, known)
      from(entries.start(at), Nowhere)

    @tailrec def round(at: Int, changed: Boolean): Boolean =
      if at == entries.places then changed
      else
        val found = over(at)
        val same = above(at) == found
        above(at) = found
        round(at + 1, changed || !same)

    @tailrec def rounds(): Unit = if round(Topic + 1, false) then rounds()

    rounds()
    above

  /** The lowest place that is over both, or is one of them. One over another has a lower number,
    * and the topic is over all: where many ways lead, most climbs would end there.
    */
  @tailrec private def common(above: Array[Int], one: Int, other: Int): Int =
    if one == other then one
    else if one == Topic || other == Topic then Topic
    else if one > other then common(above, above(one), other)
    else common(above, one, above(other))

  /** The links into each place from the places reached: `parents` from `offsets(at)` on. */
  private final class Entries(offsets: Array[Int], parents: Array[Int]):
    def places: Int = offsets.length - 1
    def start(at: Int): Int = offsets(at)
    def end(at: Int): Int = offsets(at + 1)
    def parent(entry: Int): Int = parents(entry)

  private object Entries:
    def of(
        graph: CategoryGraph,
        over: LinkSet,
        order: Array[Int],
        places: Array[Int]
    ): Entries =
      /** Gives `use` the place of the end of each link from the category at `at`. */
      inline def ends(at: Int)(inline use: Int => Unit): Unit =
        graph.linksFrom(CategoryNode(order(at))).foreach { link =>
          // What a reached category leads to is reached.
          if over.contains(LinkId(link)) then use(places(graph.child(LinkId(link)).value))
        }
      val offsets = new Array[Int](order.length + 1)
      order.indices.foreach(at => ends(at)(child => offsets(child + 1) += 1))
      order.indices.foreach(at => offsets(at + 1) += offsets(at))
      // The place of the next link into each.
      val next = offsets.clone
      val parents = new Array[Int](offsets(order.length))
      order.indices.foreach { at =>
        ends(at) { child =>
          parents(next(child)) = at
          next(child) += 1
        }
      }
      Entries(offsets, parents)
