package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleNode, CategoryGraph, CategoryNode}

/** The categories that each article is in, which the graph itself knows only the other way round.
  * Nothing changes it.
  *
  * @param offsets
  *   where each article's categories begin in `categories`, and at last where all end
  * @param categories
  *   the categories of one article after those of another, each one's in the order of their numbers
  */
private[topics] final class ArticleCategories private (
    offsets: Array[Int],
    categories: Array[Int]
):

  /** The places of the article's categories, for [[at]]. */
  def of(article: ArticleNode): Range = offsets(article.value) until offsets(article.value + 1)

  /** The category at a place. */
  def at(place: Int): CategoryNode = CategoryNode(categories(place))

private[topics] object ArticleCategories:

  def apply(graph: CategoryGraph): ArticleCategories =
    val offsets = new Array[Int](graph.articles + 1)
    graph.allCategories.foreach { node =>
      graph.foreachArticle(node)(article => offsets(article.value + 1) += 1)
    }
    (0 until graph.articles).foreach(at => offsets(at + 1) += offsets(at))
    // The place of each article's next category.
    val next = offsets.clone
    val categories = new Array[Int](offsets(graph.articles))
    graph.allCategories.foreach { node =>
      graph.foreachArticle(node) { article =>
        categories(next(article.value)) = node.value
        next(article.value) += 1
      }
    }
    new ArticleCategories(offsets, categories)
