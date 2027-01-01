package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.util.Arrays

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{AtOnce, Property, Statements}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleNode, CategoryGraph, ItemId}

/** The articles of a graph by their items and by what their statements name, whatever the property:
  * found from the item, so that a topic of a few concepts costs little.
  *
  * @param own
  *   an item and the article that is about it, a `Long` for each, the item in the upper half,
  *   ascending
  * @param named
  *   an item and an article that has a statement of it, in the same way
  */
private[measure] final class ArticleValues private (
    articles: Int,
    own: Array[Long],
    named: Array[Long]
):

  /** The articles about a concept of `concepts`, and those with a statement of one that leads to
    * the topic.
    */
  def of(concepts: Concepts): ArticleSet = marked { mark =>
    concepts.foreach { (item, leads) =>
      each(own, item)(mark)
      if leads then each(named, item)(mark)
    }
  }

  /** The articles about one of `items`. */
  def about(items: Iterable[ItemId]): ArticleSet =
    marked(mark => items.foreach(item => each(own, item)(mark)))

  /** The articles with a statement at all. */
  def speaking: ArticleSet =
    marked(mark => named.foreach(pair => mark(ArticleValues.article(pair))))

  private def marked(mark: (ArticleNode => Unit) => Unit): ArticleSet =
    val words = new Array[Long](ArticleSet.words(articles))
    mark(article => words(article.value / ArticleSet.WordArticles) |= 1L << article.value)
    ArticleSet.ofWords(articles, words)

  /** Gives `use` each article that `pairs` has for `item`. */
  private def each(pairs: Array[Long], item: ItemId)(use: ArticleNode => Unit): Unit =
    @tailrec def from(at: Int): Unit =
      if at < pairs.length && ArticleValues.item(pairs(at)) == item.value then
        use(ArticleValues.article(pairs(at)))
        from(at + 1)
    val found = Arrays.binarySearch(pairs, ArticleValues.pair(item, ArticleNode(0)))
    from(if found >= 0 then found else -(found + 1))

private[measure] object ArticleValues:

  private val HalfBits = Integer.SIZE

  // An item's number has 31 bits (`Statements.MaxItem`).
  private def pair(item: ItemId, article: ArticleNode): Long =
    (item.value << HalfBits) | article.value
  private def item(pair: Long): Long = pair >>> HalfBits
  private def article(pair: Long): ArticleNode = ArticleNode(pair.toInt)

  /** What `graph`'s articles name by `properties`. */
  def of(
      graph: CategoryGraph,
      statements: Statements,
      properties: Vector[Property]
  ): ArticleValues =
    val own = mutable.ArrayBuilder.ofLong()
    graph.allArticles.foreach { article =>
      graph.articleItem(article).foreach(item => own += pair(item, article))
    }
    val about = sorted(own.result())
    val named = AtOnce(properties) { property =>
      val pairs = mutable.ArrayBuilder.ofLong()
      about.foreach { of =>
        val values = statements.values(property, ItemId(item(of)))
        values.foreach(value => pairs += pair(value, article(of)))
      }
      pairs.result()
    }
    ArticleValues(graph.articles, about, sorted(Array.concat(named*)))

  private def sorted(pairs: Array[Long]): Array[Long] =
    Arrays.parallelSort(pairs)
    pairs
