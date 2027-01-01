package ua.org.wikimedia.mediawiki4s.bots.topics.list

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Note, OwnProject, ResolvedTopic, Statement}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{ArticleStatements, Decisions, State}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Statements
import ua.org.wikimedia.mediawiki4s.dumps.categories.*
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.record.Rating
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** An article of a topic's list.
  *
  * @param way
  *   the links from the topic's category to the article's: the shortest way over followed links,
  *   or, for an undecided article, the one with the fewest undecided links and then the shortest.
  *   Empty for an article of the topic's own category, and for one that is in by `inside` alone.
  * @param inside
  *   the `inside` line that takes the article in
  */
final case class Listed(article: ArticleNode, way: Vector[LinkId], inside: Option[Statement])

/** The part of a list an article is in. */
enum Part(val word: String):
  case Certain extends Part("certain")
  case Undecided extends Part("undecided")
  case Contradictory extends Part("contradictory")

/** Where an article stands to a topic.
  *
  * @param part
  *   the part of the list it is in, `None` when it is in none
  * @param way
  *   the best way that links bring it by, as [[Listed.way]], also when a line leaves it out; `None`
  *   when they bring it by none, or only by an undecided one beside an `inside` line
  * @param inside
  *   the `inside` line that speaks of it
  * @param outside
  *   the `outside` line that speaks of it
  */
final case class Placed(
    part: Option[Part],
    way: Option[Vector[LinkId]],
    inside: Option[Statement],
    outside: Option[Statement]
)

/** What a topic's list counts.
  *
  * @param certain
  *   the certain articles
  * @param undecided
  *   the undecided articles, the contradictory ones counted among them
  * @param contradictory
  *   the articles that are both `inside` and `outside`
  * @param outside
  *   the articles that links reach and `outside` leaves out
  * @param categoriesFollowed
  *   the categories reached over followed links, the topic's own too
  * @param categoriesReached
  *   the categories reached over links that are not stopped, the topic's own too
  * @param linksFollowed
  *   the followed links from the categories reached; so also [[linksStopped]] and
  *   [[linksUndecided]]
  * @param settling
  *   what [[settle]] gives; two summaries are compared without it. It holds the arrays of the whole
  *   list, also once it is worked out, so whoever wants only numbers copies them and lets the
  *   summary go
  */
final case class TopicSummary(
    certain: Int,
    undecided: Int,
    contradictory: Int,
    outside: Int,
    categoriesFollowed: Int,
    categoriesReached: Int,
    linksFollowed: Int,
    linksStopped: Int,
    linksUndecided: Int
)(settling: => Vector[Settling]):

  /** The undecided links that would settle the most articles, worked out when first asked for. */
  lazy val settle: Vector[Settling] = settling

/** The articles of a topic ([[TopicList.of]]): those certainly of it and those that only an
  * undecided link brings, never mixed, each in the order of their page ids. A part holds its
  * articles' numbers only, and makes a [[Listed]] each time it is asked for one.
  *
  * @param certain
  *   the articles of the topic's category or of one reached over followed links only, and those
  *   that an `inside` line takes in; never one that an `outside` line speaks of
  * @param undecided
  *   the articles of the other categories reached without a stopped link
  * @param contradictory
  *   the articles that an `inside` and an `outside` line speak of, which are in neither part
  * @param notes
  *   what the topic's file asks for and the statements lack
  * @param project
  *   whose ratings are the topic's own: `quality` and `importance` of a [[TopicList.Row]]
  */
final class TopicList private (
    val certain: IndexedSeq[Listed],
    val undecided: IndexedSeq[Listed],
    val contradictory: Vector[ArticleNode],
    val summary: TopicSummary,
    val notes: Vector[Note],
    val project: TopicProject,
    rowsOf: () => Iterator[TopicList.Row],
    placedOf: ArticleNode => Placed,
    reachesOf: CategoryNode => Boolean
):

  /** Where `article`, any of the graph's, stands. */
  def placed(article: ArticleNode): Placed = placedOf(article)

  /** Whether links that are not stopped lead from the topic to `category`; its own it reaches too.
    */
  def reaches(category: CategoryNode): Boolean = reachesOf(category)

  /** The rows of [[TopicList.columns]]: the certain articles, then the undecided, then the
    * contradictory. Made as they are read.
    */
  def rows: Iterator[TopicList.Row] = rowsOf()

object TopicList:

  /** A row of a list's file.
    *
    * @param way
    *   the categories from the topic's to the article's, `A > B > C`; empty when no links bring it
    * @param entries
    *   what decides each link of the way, `undecided` for a link nothing decides, then the `inside`
    *   line, joined by ` | `
    * @param quality
    *   what the project of the topic says, else the best that any project does
    * @param importance
    *   what the project of the topic says: that of others is not for this topic
    * @param ratings
    *   what every project says, `Physics: III, high | Kyiv: II, ?`, `?` for what is unknown
    */
  final case class Row(
      pageId: PageId,
      title: PageTitle,
      item: Option[ItemId],
      part: Part,
      way: String,
      entries: String,
      quality: Option[String],
      importance: Option[String],
      ratings: String
  )

  val columns: Columns[Row] = Columns[Row](
    Column.long("page_id")(_.pageId.value),
    Column.text("title")(_.title.value),
    Column.optionalText("item")(_.item.map(_.text)),
    Column.text("part")(_.part.word),
    Column.text("way")(_.way),
    Column.text("entries")(_.entries),
    Column.optionalText("quality")(_.quality),
    Column.optionalText("importance")(_.importance),
    Column.text("ratings")(_.ratings)
  )

  private val WaySeparator = " > "
  private val EntrySeparator = " | "
  private val Undecided = "undecided"
  private val Unknown = "?"

  /** The list of the topic of the category `topic`.
    *
    * @param decisions
    *   the links as decided for the topic ([[Decider.topic]])
    * @param file
    *   the topic's file, whose `inside` and `outside` lines are applied here, and whose `project`
    *   line goes before what [[TopicProject]] finds by itself
    * @param ratings
    *   what the projects of the wiki say of its articles
    */
  def of(
      graph: CategoryGraph,
      statements: Statements,
      decisions: Decisions,
      topic: CategoryNode,
      file: Option[ResolvedTopic],
      ratings: Option[ArticleRatings]
  ): TopicList =
    Listing(
      graph,
      statements,
      decisions,
      topic,
      file.fold(Vector.empty)(_.inside),
      file.fold(Vector.empty)(_.outside),
      ratings,
      file.flatMap(_.project)
    ).result()

  /** The way to a category as a row writes it: its categories, and what decides its links. */
  private final case class Way(categories: String, entries: Vector[String])

  /** One listing of a topic. */
  private final class Listing(
      graph: CategoryGraph,
      statements: Statements,
      decisions: Decisions,
      topic: CategoryNode,
      insideLines: Vector[Statement],
      outsideLines: Vector[Statement],
      ratings: Option[ArticleRatings],
      projectLine: Option[OwnProject]
  ):

    private val walk = Walk(graph, decisions, topic)
    private val category = walk.articles
    private val inside = ArticleStatements(graph, statements, insideLines)
    private val outside = ArticleStatements(graph, statements, outsideLines)

    private def isInside(article: Int): Boolean = inside(article) != ArticleStatements.NoLine
    private def isOutside(article: Int): Boolean = outside(article) != ArticleStatements.NoLine

    private def reached(article: Int): Boolean = category(article) != Walk.NoCategory

    private def followed(article: Int): Boolean =
      reached(article) && walk.certain(CategoryNode(category(article)))

    // An article that is in by `inside` has a way only when followed links bring it too.
    private def brought(article: Int): Boolean =
      followed(article) || (reached(article) && !isInside(article))

    def result(): TopicList =
      val certain = mutable.ArrayBuilder.make[Int]
      val undecided = mutable.ArrayBuilder.make[Int]
      val contradictory = mutable.ArrayBuilder.make[Int]
      val all = 0 until graph.articles
      all.foreach { article =>
        if isOutside(article) then
          if isInside(article) then contradictory += article
        else if isInside(article) || followed(article) then certain += article
        else if reached(article) then undecided += article
      }
      val leftOut =
        if outsideLines.isEmpty then 0
        else all.count(article => isOutside(article) && !isInside(article) && reached(article))
      val sure = certain.result()
      val open = undecided.result()
      val both = contradictory.result()
      val project = TopicProject.of(
        named(topic),
        projectLine,
        sure.iterator.map(article => graph.articleId(ArticleNode(article))),
        ratings
      )
      TopicList(
        part(sure),
        part(open),
        both.iterator.map(ArticleNode(_)).toVector,
        summary(sure.length, open.length, both.length, leftOut),
        ArticleStatements.missing(
          named(topic),
          statements,
          insideLines ++ outsideLines
        ),
        project,
        () => rows(sure, open, both, project.used),
        article => placed(article.value),
        walk.reached
      )

    private def placed(article: Int): Placed =
      val part =
        if isOutside(article) then Option.when(isInside(article))(Part.Contradictory)
        else if isInside(article) || followed(article) then Some(Part.Certain)
        else Option.when(reached(article))(Part.Undecided)
      Placed(
        part,
        Option.when(brought(article))(walk.way(CategoryNode(category(article)))),
        Option.when(isInside(article))(insideLines(inside(article))),
        Option.when(isOutside(article))(outsideLines(outside(article)))
      )

    private def part(articles: Array[Int]): IndexedSeq[Listed] =
      new IndexedSeq[Listed]:
        def length: Int = articles.length
        def apply(at: Int): Listed = listed(articles(at))

    private def listed(article: Int): Listed =
      val way =
        if brought(article) then walk.way(CategoryNode(category(article))) else Vector.empty
      val line = Option.when(isInside(article))(insideLines(inside(article)))
      Listed(ArticleNode(article), way, line)

    private def summary(
        certain: Int,
        undecided: Int,
        contradictory: Int,
        leftOut: Int
    ): TopicSummary =
      val reachedCategories = graph.allCategories.filter(walk.reached).toVector
      val states = mutable.Map.empty[State, Int].withDefaultValue(0)
      reachedCategories.foreach { node =>
        graph.linksFrom(node).foreach(link => states(decisions.state(LinkId(link))) += 1)
      }
      TopicSummary(
        certain,
        undecided + contradictory,
        contradictory,
        leftOut,
        reachedCategories.count(walk.certain),
        reachedCategories.size,
        states(State.Followed),
        states(State.Stopped),
        states(State.Undecided)
      )(
        Settling.most(
          graph,
          decisions,
          walk,
          article => !followed(article) && !isInside(article) && !isOutside(article)
        )
      )

    private def rows(
        certain: Array[Int],
        undecided: Array[Int],
        contradictory: Array[Int],
        project: Option[String]
    ): Iterator[Row] =
      // Many articles share a category, and many ways a link: each is put together once.
      val entries = mutable.HashMap.empty[LinkId, String]
      def entry(link: LinkId): String =
        entries.getOrElseUpdate(link, decisions.by(link).fold(Undecided)(_.entry))

      val ways = mutable.HashMap.empty[CategoryNode, Way]
      def way(node: CategoryNode): Way =
        ways.getOrElseUpdate(
          node, {
            val links = walk.way(node)
            val titles = (topic +: links.map(graph.child(_))).map(named(_))
            Way(titles.mkString(WaySeparator), links.map(entry))
          }
        )

      def row(article: Int, part: Part): Row =
        val node = ArticleNode(article)
        val found = Option.when(part != Part.Contradictory && brought(article))(
          way(CategoryNode(category(article)))
        )
        val lines =
          Option.when(isInside(article))(text("inside", insideLines(inside(article)))) ++
            Option.when(isOutside(article))(text("outside", outsideLines(outside(article))))
        val rated = ratings.fold(Vector.empty)(_.of(graph.articleId(node)))
        val grades = Grades.of(rated, project)
        Row(
          graph.articleId(node),
          graph.articleTitle(node),
          graph.articleItem(node),
          part,
          found.fold("")(_.categories),
          (found.fold(Vector.empty)(_.entries) ++ lines).mkString(EntrySeparator),
          grades.quality,
          grades.importance,
          rated.map(ratingText).mkString(EntrySeparator)
        )

      certain.iterator.map(row(_, Part.Certain)) ++
        undecided.iterator.map(row(_, Part.Undecided)) ++
        contradictory.iterator.map(row(_, Part.Contradictory))

    private def ratingText(rating: Rating): String =
      val quality = rating.quality.fold(Unknown)(_.word)
      s"${rating.project}: $quality, ${rating.importance.fold(Unknown)(_.word)}"

    private def named(node: CategoryNode): String = graph.name(node).value

    private def text(word: String, line: Statement): String =
      s"$word ${line.property.text} ${line.item.text}"
