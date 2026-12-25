package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{ArticleSet, Walked}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleNode,
  CategoryGraph,
  CategoryNode,
  LinkId
}

/** What a topic does not reach: walks into it over links that are to open, each of which costs only
  * what it finds and can be undone. Its state changes: a single thread uses it.
  *
  * @param from
  *   what the topic reaches
  * @param spoken
  *   the articles that no link decides, which are never found
  */
private[cycle] final class Beyond(
    graph: CategoryGraph,
    from: Walked,
    spoken: Option[ArticleSet]
):

  import Beyond.Size

  // What is reached; an article that is not to be found is as good as reached.
  private val reached = new Array[Boolean](graph.categories)
  private val held = new Array[Boolean](graph.articles)

  // What the last walk entered, in its order.
  private val categories = new Array[Int](graph.categories)
  private val articles = new Array[Int](graph.articles)

  graph.allCategories.filter(from.reaches).foreach(node => reached(node.value) = true)
  from.articles.foreach(article => held(article.value) = true)
  spoken.foreach(_.foreach(article => held(article.value) = true))

  /** Whether `node` is reached, by the topic or by a walk that was not undone. */
  def reaches(node: CategoryNode): Boolean = reached(node.value)

  /** Whether `link` leads from what is reached into what is not. */
  def leadsOut(link: LinkId): Boolean =
    reaches(graph.parent(link)) && !reaches(graph.child(link))

  /** Takes `starts` and all below them that was not reached as reached.
    *
    * @param isOpen
    *   the links that are followed below them
    */
  def enter(starts: Iterable[CategoryNode], isOpen: LinkId => Boolean): Size =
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

    walk(0, starts.foldLeft(0)((end, node) => add(node, end)), 0)

  /** The categories that the last walk entered, in its order. */
  def entered(size: Size): Iterator[CategoryNode] =
    Iterator.range(0, size.categories).map(at => CategoryNode(categories(at)))

  /** The articles that the last walk found, in its order. */
  def found(size: Size): Iterator[ArticleNode] =
    Iterator.range(0, size.articles).map(at => ArticleNode(articles(at)))

  /** Undoes the last [[enter]]. */
  def leave(size: Size): Unit =
    (0 until size.categories).foreach(at => reached(categories(at)) = false)
    (0 until size.articles).foreach(at => held(articles(at)) = false)

private[cycle] object Beyond:

  /** How many categories and articles a walk entered. */
  final case class Size(categories: Int, articles: Int)
