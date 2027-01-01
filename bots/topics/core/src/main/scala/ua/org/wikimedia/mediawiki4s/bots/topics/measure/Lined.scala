package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{ArticleStatements, Decider}
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** The articles that the `inside` and the `outside` lines of a topic's file speak of: whether they
  * are in its list is not for the links to say.
  */
private[topics] final case class Lined(inside: ArticleSet, outside: ArticleSet):

  def all: ArticleSet = inside | outside

private[topics] object Lined:

  /** Those of `topic`, `None` when its file has no such line. */
  def of(decider: Decider, topic: CategoryNode): Option[Lined] =
    val graph = decider.facts.graph
    decider.book.topics.get(topic).filter(file => (file.inside ++ file.outside).nonEmpty).map {
      file =>
        def spoken(lines: Array[Int]): ArticleSet =
          ArticleSet.where(graph.articles)(at => lines(at.value) != ArticleStatements.NoLine)
        val statements = decider.facts.statements
        Lined(
          spoken(ArticleStatements(graph, statements, file.inside)),
          spoken(ArticleStatements(graph, statements, file.outside))
        )
    }
