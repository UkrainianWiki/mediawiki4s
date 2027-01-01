package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import java.util.Locale

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Facts, Property}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, ItemId, LinkId}

/** Finds what the two categories of a link have in common, by what a rule could ask too: the names
  * and the statements that rules read.
  *
  * '''Words.''' A name is cut and folded as the rules do it: at its spaces, in lower case. Commas,
  * brackets and the like around a word are taken off. No ending is: "музика" and "музики" are two
  * words. Two sorts of words say nothing of a link and are left out. One is the short word, under
  * [[Commons.ShortestWord]] letters, mostly a preposition, a conjunction or an initial. The other
  * is the word that over one category in [[Commons.OneIn]] has, on ukwiki "засновані", "україни" or
  * "області"; in a small wiki also only when [[Commons.Enough]] categories have it.
  *
  * '''Statements.''' Both items have the same value of one of [[Commons.OfItem]], or the main
  * topics of both the same of one of [[Commons.OfTopic]].
  */
private[cycle] final class Commons(facts: Facts):

  import Commons.*

  private val graph = facts.graph

  // How many categories have each word.
  private val having: mutable.HashMap[String, Int] =
    val counts = mutable.HashMap.empty[String, Int]
    graph.allCategories.foreach { node =>
      written(node).foreach(word => counts.updateWith(word)(held => Some(held.getOrElse(0) + 1)))
    }
    counts

  private val most = (graph.categories / OneIn).max(Enough)

  /** `links` by what their categories have in common, each link in one group: that of the word that
    * most of `links` share of those it shares, else that of the statement that most of the links
    * without a word share, else alone.
    */
  def grouped(links: Vector[LinkId]): Vector[(Common, Vector[LinkId])] =
    val (named, wordless) = gathered(links)(words)(word => word)
    val (stated, bare) = gathered(wordless)(statements) { fact =>
      (fact.property.text, fact.ofTopic, fact.value.value)
    }
    named.map((word, of) => Common.Word(word) -> of) ++ stated ++
      bare.map(link => Common.Nothing -> Vector(link))

  /** The groups of the links that share something, and the links that share nothing. */
  private def gathered[K, O: Ordering](links: Vector[LinkId])(shared: LinkId => Set[K])(
      order: K => O
  ): (Vector[(K, Vector[LinkId])], Vector[LinkId]) =
    val keyed = links.map(link => link -> shared(link).toVector.sortBy(order))
    val counts = keyed.flatMap((_, keys) => keys).groupMapReduce(identity)(_ => 1)(_ + _)
    val (some, none) = keyed.partition((_, keys) => keys.nonEmpty)
    // Of several that as many share the first by its order.
    val groups = some.groupMap((_, keys) => keys.maxBy(counts))((link, _) => link)
    (groups.toVector.sortBy((key, _) => order(key)), none.map((link, _) => link))

  private def words(link: LinkId): Set[String] =
    (written(graph.parent(link)) & written(graph.child(link))).filter(having(_) <= most)

  private def written(node: CategoryNode): Set[String] =
    facts
      .label(node)
      .toLowerCase(Locale.ROOT)
      .split(' ')
      .map(trimmed)
      .filter(word => word.codePointCount(0, word.length) >= ShortestWord)
      .toSet

  private def statements(link: LinkId): Set[Common.Fact] =
    stated(graph.parent(link)) & stated(graph.child(link))

  private def stated(node: CategoryNode): Set[Common.Fact] =
    val item = graph.item(node).toVector
    val topics = item.flatMap(facts.statements.values(Property.MainTopic, _))
    def all(of: Vector[ItemId], properties: Vector[Property], ofTopic: Boolean) =
      for
        one <- of
        property <- properties
        value <- facts.statements.values(property, one)
      yield new Common.Fact(property, value, ofTopic)
    (all(item, OfItem, false) ++ all(topics, OfTopic, true)).toSet

private[cycle] object Commons:

  /** A word of fewer letters is left out. */
  private val ShortestWord = 3

  /** A word is left out that more than one category in so many has. */
  private val OneIn = 100

  /** A word that no more categories than this have is never left out. */
  private val Enough = 20

  /** What the items of two categories may both state. */
  private val OfItem =
    Vector(Property.MainTopic, Property.CombinesTopics, Property.Contains)

  /** What the main topics of two categories may both state. */
  private val OfTopic = Vector(Property.InstanceOf, Property.SubclassOf)

  private def trimmed(word: String): String =
    val from = word.indexWhere(Character.isLetterOrDigit(_))
    if from < 0 then ""
    else word.substring(from, word.lastIndexWhere(Character.isLetterOrDigit(_)) + 1)
