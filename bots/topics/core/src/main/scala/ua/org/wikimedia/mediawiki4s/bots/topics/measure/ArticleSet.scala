package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.lang.Long as JavaLong
import java.util.Arrays

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.dumps.categories.ArticleNode

/** Some of the articles of one graph, a bit for each article. Nothing changes it: `&`, `|` and `-`
  * give new sets. Two sets are equal when they are of as many articles and hold the same ones.
  *
  * @param articles
  *   how many articles the graph has
  * @param words
  *   the bits, 64 articles to a `Long`, the lowest bit being the first article
  */
final class ArticleSet private (val articles: Int, words: Array[Long]):

  /** How many articles it holds. */
  val size: Int = words.foldLeft(0)((sum, word) => sum + JavaLong.bitCount(word))

  /** Whether it holds `article`, one of its graph's. */
  def contains(article: ArticleNode): Boolean =
    // A shift takes the lowest six bits of its distance.
    (words(article.value / ArticleSet.WordArticles) & (1L << article.value)) != 0

  /** The articles in both. */
  def &(other: ArticleSet): ArticleSet = joined(other)(_ & _)

  /** The articles in either. */
  def |(other: ArticleSet): ArticleSet = joined(other)(_ | _)

  /** The articles that `other` does not hold. */
  def -(other: ArticleSet): ArticleSet = joined(other)(_ & ~_)

  /** How many articles both hold. */
  def shared(other: ArticleSet): Int =
    require(articles == other.articles, ArticleSet.TwoGraphs)
    words.indices.foldLeft(0)((sum, at) => sum + JavaLong.bitCount(words(at) & other.bits(at)))

  /** Gives `use` each article, in the order of their numbers. */
  def foreach(use: ArticleNode => Unit): Unit =
    @tailrec def bits(at: Int, left: Long): Unit =
      if left != 0 then
        use(ArticleNode(at * ArticleSet.WordArticles + JavaLong.numberOfTrailingZeros(left)))
        bits(at, left & (left - 1))
    words.indices.foreach(at => bits(at, words(at)))

  private def joined(other: ArticleSet)(join: (Long, Long) => Long): ArticleSet =
    require(articles == other.articles, ArticleSet.TwoGraphs)
    ArticleSet(articles, Array.tabulate(words.length)(at => join(words(at), other.bits(at))))

  /** The `at`th word of its bits. */
  private[measure] def bits(at: Int): Long = words(at)

  override def equals(other: Any): Boolean = other match
    case that: ArticleSet => articles == that.articles && that.holds(words)
    case _                => false

  private def holds(others: Array[Long]): Boolean = Arrays.equals(words, others)

  override def hashCode: Int = Arrays.hashCode(words)

  override def toString: String = s"ArticleSet(${size.toString} of ${articles.toString})"

object ArticleSet:

  /** The articles of one word of bits. */
  private[measure] val WordArticles = 64

  private val TwoGraphs = "the sets are of two graphs"

  /** How many words hold the bits of `articles` articles. */
  private[measure] def words(articles: Int): Int = (articles + WordArticles - 1) / WordArticles

  /** The set of those of `articles` articles for which `holds`. */
  private[topics] def where(articles: Int)(holds: ArticleNode => Boolean): ArticleSet =
    val found = new Array[Long](words(articles))
    (0 until articles).foreach { at =>
      if holds(ArticleNode(at)) then found(at / WordArticles) |= 1L << at
    }
    ArticleSet(articles, found)

  /** The set of all the articles of a graph that has `articles` of them. */
  private[topics] def all(articles: Int): ArticleSet = where(articles)(_ => true)

  /** The set whose bits are `words`, which it keeps: whoever made them changes them no more. */
  private[measure] def ofWords(articles: Int, words: Array[Long]): ArticleSet =
    ArticleSet(articles, words)
