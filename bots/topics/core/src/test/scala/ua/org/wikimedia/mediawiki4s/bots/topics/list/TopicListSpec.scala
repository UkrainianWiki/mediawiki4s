package ua.org.wikimedia.mediawiki4s.bots.topics.list

import java.time.LocalDate

import scala.collection.mutable.ArrayBuffer

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{OwnProject, ResolvedTopic, Statement}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{Decisions, State}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{LinkSet, Property, Scope, Statements, Wanted}
import ua.org.wikimedia.mediawiki4s.bots.topics.SmallStatement
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleNode,
  CategoryGraph,
  CategoryNode,
  ItemId,
  LinkId,
  MadeRatings,
  Ukrainian
}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.record.{Importance, Quality, Rating}
import ua.org.wikimedia.mediawiki4s.tables.Tsv
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, PageTitle}

class TopicListSpec extends AnyFlatSpec with Matchers:

  private val Day = LocalDate.of(2026, 1, 1)
  private val Sport = Property.parse("P641").get

  /** A made-up link: its ends by title, and what is decided of it. */
  private final case class Link(parent: String, child: String, state: State)

  /** A made-up article: its title, the categories it is in and its item's number. */
  private final case class Article(title: String, in: Vector[String], item: Option[Long])

  private def follow(parent: String, child: String) = Link(parent, child, State.Followed)
  private def open(parent: String, child: String) = Link(parent, child, State.Undecided)
  private def stop(parent: String, child: String) = Link(parent, child, State.Stopped)

  private def article(title: String, in: String*) = Article(title, in.toVector, None)

  /** Categories are numbered in the order of their first mention, `Topic` first. */
  private final class Wiki(
      links: Vector[Link],
      articles: Vector[Article],
      statements: Vector[SmallStatement]
  ):
    private val titles =
      ("Topic" +: links.flatMap(link => Vector(link.parent, link.child)))
        .concat(
          articles.flatMap(_.in)
        )
        .distinct

    val graph: CategoryGraph =
      val builder = CategoryGraph.Builder("en.example", Day)
      def categoryId(title: String) = PageId(1000L + titles.indexOf(title))
      titles.foreach(title => builder.category(categoryId(title), CategoryName(title)))
      links.foreach(link => builder.member(categoryId(link.child), CategoryName(link.parent)))
      articles.zipWithIndex.foreach { (article, at) =>
        val id = PageId(1000000L + at)
        builder.article(id, PageTitle(article.title))
        article.item.foreach(item => builder.item(id, ItemId(item)))
        article.in.foreach(in => builder.member(id, CategoryName(in)))
      }
      builder.result()

    val facts: Statements =
      val fetched = statements.map(_.property).distinct
      val builder = Statements.builder("en.example", Day, fetched.map(Wanted(_, Scope.Whole)))
      statements.foreach { s =>
        builder.add(s.property, ItemId(s.item), ItemId(s.value))
      }
      builder.result()

    def node(title: String): CategoryNode = graph.category(CategoryName(title)).get

    def link(parent: String, child: String): LinkId =
      graph.linksFrom(node(parent)).map(LinkId(_)).find(graph.child(_) == node(child)).get

    private def name(id: LinkId): String =
      s"${graph.name(graph.parent(id)).value} to ${graph.name(graph.child(id)).value}"

    val decisions: Decisions =
      def set(state: State) = LinkSet.of(
        graph.links,
        links.filter(_.state == state).map(l => link(l.parent, l.child))
      )
      Decisions(
        set(State.Followed),
        set(State.Stopped),
        LinkSet.empty(graph.links),
        Map.empty,
        name
      )

    def list(file: Option[ResolvedTopic]): TopicList =
      TopicList.of(graph, facts, decisions, node("Topic"), file, None)

    def list: TopicList = list(None)

    def way(links: (String, String)*): Vector[LinkId] = links.toVector.map(link(_, _))

    def article(title: String): ArticleNode =
      graph.allArticles.find(graph.articleTitle(_) == PageTitle(title)).get

    def ways(title: String, most: Int): Ways =
      Explain.ways(graph, decisions, node("Topic"), article(title), most)

    def titles(listed: Seq[Listed]): Vector[String] =
      listed.map(l => graph.articleTitle(l.article).value).toVector

  private def wiki(links: Link*)(articles: Article*): Wiki =
    Wiki(links.toVector, articles.toVector, Vector.empty)

  private def file(inside: Vector[Statement], outside: Vector[Statement]): Option[ResolvedTopic] =
    Some(
      ResolvedTopic(CategoryNode(0), Set.empty, Set.empty, Map.empty, inside, outside, None, None)
    )

  private def statement(item: Long, subclasses: Boolean) =
    Statement(Sport, ItemId(item), subclasses, "made up")

  "A list" should "hold as certain what followed links reach, and as undecided the rest" in {
    val small = wiki(follow("Topic", "A"), open("A", "U"), follow("U", "Below"))(
      article("own", "Topic"),
      article("near", "A"),
      article("open", "U"),
      article("deeper", "Below"),
      article("elsewhere", "Other")
    )
    val list = small.list
    small.titles(list.certain) shouldBe Vector("own", "near")
    small.titles(list.undecided) shouldBe Vector("open", "deeper")
    list.certain.head.way shouldBe Vector.empty
    list.certain(1).way shouldBe small.way("Topic" -> "A")
    list.undecided(1).way shouldBe
      small.way("Topic" -> "A", "A" -> "U", "U" -> "Below")
  }

  it should "hold as certain an article that an undecided category holds too" in {
    val small = wiki(follow("Topic", "A"), open("Topic", "U"))(article("both", "U", "A"))
    val list = small.list
    small.titles(list.certain) shouldBe Vector("both")
    list.undecided shouldBe empty
  }

  it should "hold nothing that only stopped links reach" in {
    val small = wiki(stop("Topic", "S"), follow("S", "Below"))(
      article("stopped", "S"),
      article("under", "Below")
    )
    small.list.certain shouldBe empty
    small.list.undecided shouldBe empty
  }

  it should "give the shortest followed way, and for the undecided the fewest undecided links" in {
    val small = wiki(
      follow("Topic", "P"),
      follow("P", "Q"),
      follow("Q", "M"),
      open("Topic", "M"),
      open("Topic", "X"),
      follow("X", "Y"),
      follow("P", "R"),
      open("R", "S"),
      open("S", "Y")
    )(article("m", "M"), article("y", "Y"))
    val list = small.list
    list.certain.map(_.way).toVector shouldBe
      Vector(small.way("Topic" -> "P", "P" -> "Q", "Q" -> "M"))
    list.undecided.map(_.way).toVector shouldBe Vector(small.way("Topic" -> "X", "X" -> "Y"))
  }

  it should "break a tie by the lower link number" in {
    val small = wiki(
      follow("Topic", "A"),
      follow("Topic", "B"),
      follow("A", "C"),
      follow("B", "C")
    )(article("c", "C"), article("both", "B", "A"))
    small.list.certain.map(_.way).toVector shouldBe Vector(
      small.way("Topic" -> "A", "A" -> "C"),
      small.way("Topic" -> "A")
    )
  }

  it should "end at a loop" in {
    val small = wiki(follow("Topic", "A"), follow("A", "B"), follow("B", "A"), open("B", "Topic"))(
      article("b", "B")
    )
    small.titles(small.list.certain) shouldBe Vector("b")
  }

  private val Chess = 10L
  private val Variant = 11L
  private val Football = 20L

  private val statements = Vector(
    SmallStatement(Sport, 1, Chess),
    SmallStatement(Sport, 2, Variant),
    SmallStatement(Sport, 3, Chess),
    SmallStatement(Sport, 3, Football),
    SmallStatement(Sport, 4, Football),
    SmallStatement(Property.SubclassOf, Variant, Chess)
  )

  private val sports = Wiki(
    Vector(follow("Topic", "A"), open("Topic", "U")),
    Vector(
      Article("unreached", Vector("Other"), Some(1)),
      Article("variant", Vector("U"), Some(2)),
      Article("both", Vector("A"), Some(3)),
      Article("football", Vector("A"), Some(4)),
      Article("near", Vector("A"), None)
    ),
    statements
  )

  it should "take in what a statement is inside by, and leave out what it is outside by" in {
    val list =
      sports.list(
        file(Vector(statement(Chess, false)), Vector(statement(Football, false)))
      )
    sports.titles(list.certain) shouldBe Vector("unreached", "near")
    sports.titles(list.undecided) shouldBe Vector("variant")
    list.contradictory shouldBe Vector(sports.article("both"))
    list.certain.head.inside shouldBe Some(statement(Chess, false))
    list.certain.head.way shouldBe Vector.empty
    list.certain(1).inside shouldBe None
    // A contradictory article is counted as undecided.
    list.summary.certain shouldBe 2
    list.summary.undecided shouldBe 2
    list.summary.contradictory shouldBe 1
    list.summary.outside shouldBe 1
    list.notes shouldBe empty
  }

  it should "take a value below the named one only with subclasses" in {
    val list = sports.list(file(Vector(statement(Chess, true)), Vector.empty))
    sports.titles(list.certain) shouldBe
      Vector("unreached", "variant", "both", "football", "near")
    list.undecided shouldBe empty
    list.certain(2).way shouldBe sports.way("Topic" -> "A")
    list.certain(1).way shouldBe Vector.empty
  }

  it should "note a property that has no statement at all" in {
    val bare = Wiki(Vector.empty, Vector(Article("a", Vector("Topic"), Some(1))), Vector.empty)
    val list = bare.list(file(Vector(statement(Chess, true)), Vector(statement(Chess, false))))
    list.notes.map(_.message) shouldBe
      Vector("no P279 statements: fetch them", "no P641 statements: fetch them")
  }

  private def rated(ratings: Rating*) = ratings.toVector
  private val Good = Quality("II", 4)
  private val Fair = Quality("III", 5)
  private val High = Importance("висока", 1)
  private val Low = Importance("низька", 3)

  /** The list of the articles so rated, whose topic `Topic` has a file with `project`. */
  private def listed(project: Option[OwnProject])(articles: Vector[Rating]*): TopicList =
    val small = wiki()(articles.indices.map(at => article(s"a$at", "Topic"))*)
    ratedList(small, project, articles.zipWithIndex.map((own, at) => (1000000L + at) -> own).toMap)

  private def ratedList(
      small: Wiki,
      project: Option[OwnProject],
      ratings: Map[Long, Vector[Rating]]
  ): TopicList =
    TopicList.of(
      small.graph,
      small.facts,
      small.decisions,
      small.node("Topic"),
      file(Vector.empty, Vector.empty).map(_.copy(project = project)),
      Some(MadeRatings("en.example", Day, Ukrainian.Names, ratings))
    )

  /** The last three cells of each row. */
  private def ratingsOf(project: Option[String])(articles: Vector[Rating]*): Vector[String] =
    cells(listed(project.map(OwnProject.Named(_)))(articles*))

  private def cells(list: TopicList): Vector[String] =
    Tsv
      .text(TopicList.columns, list.rows)
      .linesIterator
      .drop(1)
      .map(_.split("\t", -1).drop(6).mkString("; "))
      .toVector

  "The ratings of a row" should "be the project's own first, and else the best known quality" in {
    val kyiv = Rating("Київ", Some(Good), Some(Low))
    val physics = Rating("Фізика", Some(Fair), Some(High))
    val unknown = Rating("Фізика", None, None)
    val articles = Vector(rated(kyiv, physics), rated(kyiv, unknown), rated(kyiv), rated(unknown))
    val all = Vector(
      "Київ: II, низька | Фізика: III, висока",
      "Київ: II, низька | Фізика: ?, ?",
      "Київ: II, низька",
      "Фізика: ?, ?"
    )
    ratingsOf(Some("Фізика"))(articles*) shouldBe
      Vector(s"III; висока; ${all(0)}", s"II; ; ${all(1)}", s"II; ; ${all(2)}", s"; ; ${all(3)}")
    ratingsOf(None)(articles*) shouldBe
      Vector(s"II; ; ${all(0)}", s"II; ; ${all(1)}", s"II; ; ${all(2)}", s"; ; ${all(3)}")
  }

  it should "be empty for an article that nobody rated" in {
    ratingsOf(Some("Фізика"))(Vector.empty) shouldBe Vector("; ; ")
  }

  "The project of a topic" should "be the one that has its name, unless the file says otherwise" in {
    val own = Rating("Topic", Some(Fair), Some(High))
    val kyiv = Rating("Київ", Some(Good), Some(Low))
    val articles = Vector(rated(own, kyiv), rated(kyiv))
    val both = "Topic: III, висока | Київ: II, низька"
    val found = listed(None)(articles*)
    found.project shouldBe TopicProject.OfItsName("Topic")
    cells(found) shouldBe Vector(s"III; висока; $both", "II; ; Київ: II, низька")
    val other = listed(Some(OwnProject.Named("Київ")))(articles*)
    other.project shouldBe TopicProject.Named("Київ")
    cells(other) shouldBe Vector(s"II; низька; $both", "II; низька; Київ: II, низька")
    val none = listed(Some(OwnProject.NoProject))(articles*)
    none.project shouldBe TopicProject.NotWanted
    cells(none) shouldBe Vector(s"II; ; $both", "II; ; Київ: II, низька")
  }

  it should "be only told, not used, when much of the topic is in one of another name" in {
    val physics = Rating("Фізика", Some(Fair), Some(High))
    val list = listed(None)(rated(physics), rated(physics), Vector.empty)
    list.project shouldBe TopicProject.Unknown(Some(LikelyProject("Фізика", 2, 3, 2)))
    list.project.used shouldBe None
    cells(list).head shouldBe "III; ; Фізика: III, висока"
  }

  it should "not be told when the project is far wider than the topic, or has little of it" in {
    val wide = Rating("Біологія", None, None)
    val small = wiki()(article("a", "Topic"))
    def unknown(others: Int) =
      val elsewhere = (1 to others).map(at => at.toLong -> rated(wide))
      ratedList(small, None, elsewhere.toMap + (1000000L -> rated(wide))).project
    // 2 · 1 / (1 + 9) is the limit itself.
    unknown(8) shouldBe TopicProject.Unknown(None)
    unknown(7) shouldBe TopicProject.Unknown(Some(LikelyProject("Біологія", 1, 1, 8)))
    listed(None)(rated(wide) +: Vector.fill(20)(Vector.empty)*).project shouldBe
      TopicProject.Unknown(None)
  }

  it should "count the certain articles alone, and take the first name of two that are alike" in {
    val small = wiki(open("Topic", "U"))(article("a", "Topic"), article("u", "U"))
    val ratings = Map(
      1000000L -> rated(Rating("Б", None, None), Rating("А", None, None)),
      1000001L -> rated(Rating("Undecided", None, None))
    )
    ratedList(small, None, ratings).project shouldBe
      TopicProject.Unknown(Some(LikelyProject("А", 1, 1, 1)))
  }

  "Its rows" should "show the way from the topic and the entry behind each link" in {
    val small = Wiki(
      Vector(follow("Topic", "Far_away"), open("Far_away", "U")),
      Vector(
        Article("Own_page", Vector("Topic"), Some(5)),
        Article("open", Vector("U"), None),
        Article("unreached", Vector("Other"), Some(1)),
        Article("both", Vector("Far_away"), Some(3))
      ),
      statements
    )
    val list =
      small.list(file(Vector(statement(Chess, false)), Vector(statement(Football, false))))
    Tsv.text(TopicList.columns, list.rows) shouldBe Vector(
      "page_id\ttitle\titem\tpart\tway\tentries\tquality\timportance\tratings",
      "1000000\tOwn page\tQ5\tcertain\tTopic\t\t\t\t",
      "1000002\tunreached\tQ1\tcertain\t\tinside P641 Q10\t\t\t",
      "1000001\topen\t\tundecided\tTopic > Far away > U\tTopic to Far away | undecided\t\t\t",
      "1000003\tboth\tQ3\tcontradictory\t\tinside P641 Q10 | outside P641 Q20\t\t\t"
    ).mkString("", "\n", "\n")
  }

  "The summary" should "count what is reached and name the links that would settle the most" in {
    val small = wiki(
      follow("Topic", "A"),
      stop("Topic", "S"),
      open("A", "U"),
      follow("U", "V"),
      follow("V", "U"),
      open("A", "W"),
      follow("V", "A"),
      open("V", "Deep"),
      open("Topic", "Empty")
    )(
      article("a", "A"),
      article("u", "U"),
      article("v1", "V"),
      article("v2", "V", "U"),
      article("w", "W"),
      article("deep", "Deep"),
      article("s", "S")
    )
    val summary = small.list.summary
    summary.categoriesFollowed shouldBe 2
    summary.categoriesReached shouldBe 7
    summary.linksFollowed shouldBe 4
    summary.linksStopped shouldBe 1
    summary.linksUndecided shouldBe 4
    summary.settle shouldBe Vector(
      Settling(small.link("A", "U"), 3),
      Settling(small.link("A", "W"), 1)
    )
  }

  it should "work the links out when they are asked for, once" in {
    val asked = ArrayBuffer.empty[Unit]
    val summary = TopicSummary(1, 0, 0, 0, 1, 1, 0, 0, 0) {
      asked += ()
      Vector(Settling(LinkId(1), 2))
    }
    summary.certain shouldBe 1
    asked shouldBe empty
    summary.settle shouldBe Vector(Settling(LinkId(1), 2))
    summary.settle should have size 1
    asked should have size 1
  }

  it should "name at most ten links" in {
    val many = (1 to 70).map(_.toString).toVector
    val small = Wiki(
      many.map(n => open("Topic", s"C$n")),
      many.map(n => article(s"a$n", s"C$n")) :+ article("more", "C70"),
      Vector.empty
    )
    val settle = small.list.summary.settle
    settle should have size 10
    settle.head shouldBe Settling(small.link("Topic", "C70"), 2)
    settle(1) shouldBe Settling(small.link("Topic", "C1"), 1)
  }

  "Explain" should "give the ways that are not stopped, the shortest first" in {
    val small = wiki(
      follow("Topic", "A"),
      open("Topic", "B"),
      follow("A", "B"),
      follow("B", "A"),
      follow("B", "C"),
      stop("Topic", "C")
    )(article("c", "C", "A"))
    val ways = small.ways("c", 10)
    ways.ways shouldBe Vector(
      small.way("Topic" -> "A"),
      small.way("Topic" -> "B", "B" -> "A"),
      small.way("Topic" -> "B", "B" -> "C"),
      small.way("Topic" -> "A", "A" -> "B", "B" -> "C")
    )
    ways.more shouldBe false
    ways.closed shouldBe None
    val two = small.ways("c", 2)
    two.ways shouldBe ways.ways.take(2)
    two.more shouldBe true
  }

  it should "give an empty way for an article of the topic's own category" in {
    wiki()(article("own", "Topic")).ways("own", 3) shouldBe Ways(Vector(Vector.empty), false, None)
  }

  it should "give the way a stop closed when there is no other" in {
    val small = wiki(
      follow("Topic", "A"),
      stop("A", "B"),
      follow("Topic", "C"),
      follow("C", "D"),
      stop("D", "B")
    )(article("b", "B"), article("elsewhere", "Other"))
    val ways = small.ways("b", 3)
    ways.ways shouldBe empty
    ways.closed shouldBe Some(
      Closed(
        small.way("Topic" -> "A", "A" -> "B"),
        Vector(StoppedAt(small.link("A", "B"), "A to B"))
      )
    )
    small.ways("elsewhere", 3) shouldBe Ways(Vector.empty, false, None)
  }

  it should "give a way through many layers that each double the ways" in {
    val layers = (1 to 25).toVector.map(n => Vector(s"L${n}a", s"L${n}b"))
    val links = (Vector("Topic") +: layers)
      .sliding(2)
      .toVector
      .flatMap { pair =>
        for
          parent <- pair.head
          child <- pair.last
        yield follow(parent, child)
      }
    val small = Wiki(links, Vector(article("end", layers.last*)), Vector.empty)
    val one = small.ways("end", 1)
    one.ways.map(_.size) shouldBe Vector(25)
    one.more shouldBe true
    val five = small.ways("end", 5)
    five.ways.map(_.size) shouldBe Vector.fill(5)(25)
    five.ways.distinct shouldBe five.ways
  }

  it should "stop in a tangle, and say that there may be more" in {
    val names = "Topic" +: (1 to 11).map(n => s"C$n").toVector
    val links = for
      parent <- names
      child <- names
      if parent != child
    yield follow(parent, child)
    val small = Wiki(links, Vector(article("end", "C11")), Vector.empty)
    val ways = small.ways("end", Int.MaxValue)
    ways.more shouldBe true
    ways.ways.head shouldBe small.way("Topic" -> "C11")
    ways.ways.distinct shouldBe ways.ways
    ways.ways.map(_.size) shouldBe ways.ways.map(_.size).sorted
    // The topic is not come back to either.
    val passed = ways.ways.map(w => small.node("Topic") +: w.map(small.graph.child(_)))
    all(passed.map(categories => categories.size - categories.distinct.size)) shouldBe 0
  }

  "Where an article stands" should "tell its part, its way and the lines that speak of it" in {
    val list =
      sports.list(file(Vector(statement(Chess, false)), Vector(statement(Football, false))))
    def placed(title: String) = list.placed(sports.article(title))
    val in = Some(statement(Chess, false))
    val out = Some(statement(Football, false))
    val way = Some(sports.way("Topic" -> "A"))
    placed("near") shouldBe Placed(Some(Part.Certain), way, None, None)
    placed("unreached") shouldBe Placed(Some(Part.Certain), None, in, None)
    placed("variant") shouldBe
      Placed(Some(Part.Undecided), Some(sports.way("Topic" -> "U")), None, None)
    placed("both") shouldBe Placed(Some(Part.Contradictory), way, in, out)
    placed("football") shouldBe Placed(None, way, None, out)
    sports.list.placed(sports.article("unreached")) shouldBe Placed(None, None, None, None)
  }

  "An explanation" should "give the list's own way first, though a shorter one is undecided" in {
    val small = wiki(open("Topic", "B"), follow("Topic", "A"), follow("A", "B"))(article("b", "B"))
    def explained(most: Int) =
      Explain.article(
        small.graph,
        small.decisions,
        small.list,
        small.node("Topic"),
        small.article("b"),
        most
      )
    val own = small.way("Topic" -> "A", "A" -> "B")
    explained(1).ways shouldBe Ways(Vector(own), true, None)
    explained(1).placed.part shouldBe Some(Part.Certain)
    explained(5).ways shouldBe Ways(Vector(own, small.way("Topic" -> "B")), false, None)
  }
