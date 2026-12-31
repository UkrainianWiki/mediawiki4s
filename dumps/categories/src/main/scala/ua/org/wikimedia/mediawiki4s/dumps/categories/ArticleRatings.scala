package ua.org.wikimedia.mediawiki4s.dumps.categories

import java.nio.file.Path
import java.time.LocalDate

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.dumps.{DumpRun, PageIndex}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.record.Rating
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace, PageTitle}

/** What the projects of a wiki say of its articles, on a wiki that keeps it in categories of talk
  * pages. Every project's [[Rating]] is there by itself: which of them counts is for the caller to
  * decide.
  *
  * @param names
  *   how the wiki names these categories
  * @param almost
  *   the categories that only [[RatingNames.isAlmost almost]] have such a name, whose articles have
  *   no rating by them; by their names
  */
final class ArticleRatings private[categories] (
    val wiki: String,
    val date: LocalDate,
    val names: RatingNames,
    val almost: Vector[CategoryName],
    private[categories] val byArticle: collection.Map[Long, Vector[Rating]]
):

  /** The ratings of `article` by the names of the projects; empty when none has rated it. */
  def of(article: PageId): Vector[Rating] = byArticle.getOrElse(article.value, Vector.empty)

  /** How many articles a project has rated. */
  def rated: Int = byArticle.size

  /** The projects that have rated an article. */
  def projects: Set[String] = counts.keySet

  /** How many articles `project` has rated. */
  def ratedBy(project: String): Int = counts.getOrElse(project, 0)

  private lazy val counts: Map[String, Int] =
    byArticle.valuesIterator.flatten.toVector.groupMapReduce(_.project)(_ => 1)(_ + _)

object ArticleRatings:

  /** The ratings of the articles of `graph` by the `run` that it was read from: by the tables of
    * [[CategoryGraph.Tables]] or [[CategoryGraph.OlderTables]] but `page_props`. The talk page of
    * an article is the one with its title.
    */
  def read(run: DumpRun, graph: CategoryGraph, names: RatingNames): ArticleRatings =
    val (byTalk, almost) = ofTalkPages(run, names)
    val byTitle = mutable.HashMap.empty[PageTitle, Vector[Rating]]
    PageIndex.pages(run) { page =>
      if page.namespace == Namespace.Talk then
        byTalk.get(page.id.value).foreach(found => byTitle.update(page.title.inMain, found))
    }: Unit
    val byArticle = mutable.LongMap.empty[Vector[Rating]]
    graph.allArticles.foreach: article =>
      byTitle
        .get(graph.articleTitle(article))
        .foreach(byArticle.update(graph.articleId(article).value, _))
    ArticleRatings(run.wiki, run.date, names, almost, byArticle)

  /** The ratings by the ids of the pages in such categories, and the categories that almost are. */
  private def ofTalkPages(
      run: DumpRun,
      names: RatingNames
  ): (collection.Map[Long, Vector[Rating]], Vector[CategoryName]) =
    // Millions of memberships name the same few thousand categories.
    val known = mutable.HashMap.empty[CategoryName, Option[Rating]]
    val almost = mutable.HashSet.empty[CategoryName]
    def read(name: CategoryName): Option[Rating] =
      if names.isAlmost(name) then almost += name
      names.read(name)
    val found = mutable.LongMap.empty[Vector[Rating]]
    CategoryGraphRun.memberships(run): (page, category) =>
      known
        .getOrElseUpdate(category, read(category))
        .foreach: rating =>
          found.update(page.value, found.getOrElse(page.value, Vector.empty) :+ rating)
    // Many articles are rated alike, so each combination is held once.
    val held = mutable.HashMap.empty[Vector[Rating], Vector[Rating]]
    found.mapValuesInPlace: (_, all) =>
      val ratings = joined(all)
      held.getOrElseUpdate(ratings, ratings)
    (found, almost.toVector.sorted)

  /** One rating for each project, which puts an article in a category for its quality and in others
    * for its importance.
    */
  private def joined(all: Vector[Rating]): Vector[Rating] =
    all
      .groupBy(_.project)
      .map: (project, own) =>
        Rating(project, own.flatMap(_.quality).minOption, own.flatMap(_.importance).minOption)
      .toVector
      .sortBy(_.project)

  /** Writes `ratings` to `file` whole or not at all. The same ratings give the same bytes. */
  def save(ratings: ArticleRatings, file: Path): Unit = ArticleRatingsFile.save(ratings, file)

  /** The ratings that [[save]] wrote to `file`; `None` when it is cut, damaged or of another
    * version, so that the caller reads the run again.
    */
  def load(file: Path): Option[ArticleRatings] = ArticleRatingsFile.load(file)
