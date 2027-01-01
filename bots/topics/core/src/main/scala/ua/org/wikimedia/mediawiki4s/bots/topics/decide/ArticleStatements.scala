package ua.org.wikimedia.mediawiki4s.bots.topics.decide

import java.util.Arrays

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Note, Statement}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Property, Scope, Statements, Wanted}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleNode, CategoryGraph, ItemId}

/** Which articles the `inside` or `outside` lines of a topic speak of. */
private[topics] object ArticleStatements:

  /** An article that none of the lines speaks of. */
  val NoLine: Int = -1

  /** For each article of `graph`, by its number, the place in `wanted` of the first line that its
    * item has a statement for, or [[NoLine]].
    */
  def apply(graph: CategoryGraph, statements: Statements, wanted: Vector[Statement]): Array[Int] =
    val found = new Array[Int](graph.articles)
    Arrays.fill(found, NoLine)
    if wanted.nonEmpty then
      val values = wanted.map(line => accepted(statements, line))
      graph.allArticles.foreach { article =>
        graph.articleItem(article).foreach { item =>
          found(article.value) = wanted.indices
            .find(at => statements.values(wanted(at).property, item).exists(values(at)))
            .getOrElse(NoLine)
        }
      }
    found

  /** A note for each property that `wanted` asks about and that was not fetched. */
  def missing(topic: String, statements: Statements, wanted: Vector[Statement]): Vector[Note] =
    val asked = wanted.map(_.property) ++
      Option.when(wanted.exists(_.subclasses))(Property.SubclassOf)
    asked.distinct.sorted
      .filterNot(statements.isFetched)
      .map { property =>
        Note(s"topic $topic", None, fetchMore(property))
      }

  /** What a note says of a property that was not fetched. */
  def fetchMore(property: Property): String = s"no ${property.text} statements: fetch them"

  /** What a note says of a set of the judges that was not fetched. */
  def fetchMore(wanted: Wanted): String =
    val items = wanted.scope match
      case Scope.Whole       => "every item"
      case Scope.PagesOf(_)  => "the wiki's pages"
      case Scope.TopicsOf(_) => "the topics of the wiki's categories"
    s"no ${wanted.property.text} statements of $items: prepare fetches them"

  // The line's item and, with subclasses, every item below it.
  private def accepted(statements: Statements, line: Statement): collection.Set[ItemId] =
    val found = mutable.HashSet(line.item)
    @tailrec def below(left: List[ItemId]): Unit = left match
      case next :: rest =>
        val added = statements.subjects(Property.SubclassOf, next).filter(found.add)
        below(added.foldLeft(rest)((list, item) => item :: list))
      case Nil => ()
    if line.subclasses then below(List(line.item))
    found
