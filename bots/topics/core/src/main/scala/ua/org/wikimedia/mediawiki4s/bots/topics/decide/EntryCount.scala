package ua.org.wikimedia.mediawiki4s.bots.topics.decide

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Mark, Note, Rulebook}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Property, Statements}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{Direction, Rule}
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryGraph

/** An entry of a rulebook and its links without a topic: how many it speaks of, and of how many it
  * is the one that decides.
  *
  * @param direction
  *   `None` for a link to discuss, of which nobody has said yet whether it belongs
  */
final case class EntryCount(name: String, direction: Option[Direction], selects: Int, decides: Int)

object EntryCount:

  /** The counts of every entry that decides links and that `graph`, the decider's, has: the rules,
    * the locks and then the links, each by name.
    */
  def all(graph: CategoryGraph, decider: Decider): Vector[EntryCount] =
    val decisions = decider.wiki
    val decided = mutable.Map.empty[String, Int].withDefaultValue(0)
    (decisions.followed | decisions.stopped).foreach { link =>
      decisions.by(link).foreach(by => decided(by.entry) += 1)
    }
    def count(name: String, direction: Option[Direction], selects: Int) =
      EntryCount(name, direction, selects, decided(name))
    val book = decider.book
    val rules =
      book.rules.map(rule => count(rule.name, Some(rule.direction), decider.selects(rule).size))
    val locks = book.locks.toVector.map { (node, lock) =>
      count(lock.name, Some(Direction.Stop), graph.linksFrom(node).size)
    }
    val links = book.links.values.toVector.map {
      case link: Mark.Link    => count(link.name, Some(link.direction), 1)
      case link: Mark.Discuss => count(link.name, None, 1)
    }
    Vector(rules, locks, links).flatMap(_.sortBy(_.name))

/** What a rulebook asks of the statements that was not fetched. */
object Lacking:

  /** A note for each property that a rule or a topic's file names and that was not fetched for
    * `statements`.
    */
  def notes(statements: Statements, book: Rulebook): Vector[Note] =
    rules(statements, book.rules) ++ book.topics.flatMap { file =>
      ArticleStatements.missing(file.topic.value, statements, file.inside ++ file.outside)
    }

  /** The notes of the `rules` alone. */
  def rules(statements: Statements, rules: Vector[Rule]): Vector[Note] =
    for
      rule <- rules
      property <- rule.properties.toVector.flatMap(Property.parse).sorted
      if !statements.isFetched(property)
    yield Note(s"rules/${rule.name}.rq", None, ArticleStatements.fetchMore(property))
