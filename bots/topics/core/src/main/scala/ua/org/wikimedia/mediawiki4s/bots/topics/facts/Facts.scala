package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.util.Arrays
import java.util.function.LongPredicate

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, ItemId}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** What the rules are asked about: the category graph of a wiki and Wikidata's statements. Nothing
  * changes it, so several threads may read it at once.
  */
final class Facts(val graph: CategoryGraph, val statements: Statements):

  /** The category's name in a rule: its name, with spaces. */
  private[topics] def label(node: CategoryNode): String = graph.name(node).value

  /** The category that `label` names; one with an underscore names none, as no title has one. */
  private[topics] def labelled(label: String): Option[CategoryNode] =
    if label.contains('_') then None else graph.category(CategoryName(label))

  private val articles: Array[Long] =
    val counts = new Array[Long](graph.categories)
    graph.allCategories.foreach { node =>
      graph.foreachArticle(node)(_ => counts(node.value) += 1)
    }
    counts

  /** How many articles are in the category itself. */
  private[topics] def pages(node: CategoryNode): Long = articles(node.value)

  /** How many links go from the category to a subcategory. */
  private[topics] def subcategories(node: CategoryNode): Long = graph.linksFrom(node).size

  /** The categories of each article, made when first asked for. */
  private[topics] lazy val categoriesOf: ArticleCategories = ArticleCategories(graph)

  // Each is made when a rule first asks for it.

  /** The categories by their item: bad data gives one item to several. */
  private[topics] lazy val byItem: CategoriesByNumber =
    CategoriesByNumber(graph.allCategories.map(graph.item(_).fold(Facts.NoItem)(_.value)).toArray)

  /** The categories by [[pages]]. */
  private[topics] lazy val byPages: CategoriesByNumber = CategoriesByNumber(articles)

  /** The categories by [[subcategories]]. */
  private[topics] lazy val bySubcategories: CategoriesByNumber =
    CategoriesByNumber(graph.allCategories.map(subcategories).toArray)

object Facts:

  // No constant of a rule is an item of this number.
  private val NoItem = ItemId(-1).value

/** The categories found by a number that each has. */
private[topics] final class CategoriesByNumber private (keys: Array[Long], pairs: Array[Long]):

  /** Whether `use` accepts one of the categories, by its number in the graph, that have `number`;
    * it is asked until it does.
    */
  def exists(number: Long, use: LongPredicate): Boolean =
    val key = Arrays.binarySearch(keys, number)
    @tailrec def from(at: Int): Boolean =
      at < pairs.length && CategoriesByNumber.key(pairs(at)) == key &&
        (use.test(CategoriesByNumber.category(pairs(at))) || from(at + 1))
    key >= 0 && from(first(key))

  /** Where the first pair of `key` is. */
  private def first(key: Int): Int =
    val found = Arrays.binarySearch(pairs, CategoriesByNumber.pair(key, 0))
    if found >= 0 then found else -(found + 1)

private[topics] object CategoriesByNumber:

  private val HalfBits = Integer.SIZE
  private val LowerHalf = (1L << HalfBits) - 1

  // A number's place among the numbers in the upper half, a category in the lower.
  private def pair(key: Int, category: Int): Long = (key.toLong << HalfBits) | category
  private def key(pair: Long): Int = (pair >>> HalfBits).toInt
  private def category(pair: Long): Long = pair & LowerHalf

  /** `numbers` holds each category's number, at the category's place. */
  def apply(numbers: Array[Long]): CategoriesByNumber =
    val keys = numbers.distinct
    Arrays.sort(keys)
    val pairs =
      Array.tabulate(numbers.length)(at => pair(Arrays.binarySearch(keys, numbers(at)), at))
    Arrays.sort(pairs)
    new CategoriesByNumber(keys, pairs)
