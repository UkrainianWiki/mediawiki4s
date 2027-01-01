package ua.org.wikimedia.mediawiki4s.bots.topics.list

import java.io.StringWriter
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{OwnProject, ResolvedTopic, Statement}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decisions
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{LinkSet, Property, Scope, Statements, Wanted}
import ua.org.wikimedia.mediawiki4s.bots.topics.project.{ProjectName, TheirArticle, TheirProject}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleRatings,
  CategoryGraph,
  ItemId,
  MadeRatings,
  Ukrainian
}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.record.{Importance, Quality, Rating}
import ua.org.wikimedia.mediawiki4s.tables.Tsv
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, PageTitle}

class ComparisonSpec extends AnyFlatSpec with Matchers:

  private val Day = LocalDate.of(2026, 1, 1)
  private val Sport = Property.parse("P641").get

  private val articles = Vector(
    "Атом" -> "Topic",
    "Лінза" -> "Open",
    "Тура" -> "Lone",
    "Гра" -> "Topic",
    "Спір" -> "Topic"
  )

  /** `Topic` holds `Open` by a link that nothing decides; the article at `n` has the item `n + 1`.
    */
  private val graph: CategoryGraph =
    val builder = CategoryGraph.Builder("xx.wikipedia", Day)
    Vector("Topic", "Open", "Lone").zipWithIndex.foreach { (title, at) =>
      builder.category(PageId(10L + at), CategoryName(title))
    }
    builder.member(PageId(11), CategoryName("Topic"))
    articles.zipWithIndex.foreach { case ((title, in), at) =>
      val id = PageId(101L + at)
      builder.article(id, PageTitle(title))
      builder.item(id, ItemId(1L + at))
      builder.member(id, CategoryName(in))
    }
    // An article elsewhere that has the item of `Атом` by mistake.
    builder.article(PageId(201), PageTitle("Двійник"))
    builder.item(PageId(201), ItemId(1))
    builder.member(PageId(201), CategoryName("Lone"))
    builder.result()

  /** The game `Гра` (Q4) is a sport of the kind left out, the dispute `Спір` (Q5) of both kinds. */
  private val statements: Statements =
    val builder = Statements.builder("xx.wikipedia", Day, Vector(Wanted(Sport, Scope.Whole)))
    builder.add(Sport, ItemId(4), ItemId(90))
    builder.add(Sport, ItemId(5), ItemId(90))
    builder.add(Sport, ItemId(5), ItemId(91))
    builder.result()

  private def list(project: Option[OwnProject], ratings: Option[ArticleRatings]): TopicList =
    val topic = graph.category(CategoryName("Topic")).get
    def line(item: Long) = Vector(Statement(Sport, ItemId(item), false, "made up"))
    val file =
      ResolvedTopic(topic, Set.empty, Set.empty, Map.empty, line(91), line(90), project, None)
    TopicList.of(graph, statements, undecided, topic, Some(file), ratings)

  private val undecided: Decisions =
    val none = LinkSet.empty(graph.links)
    Decisions(none, none, none, Map.empty, _ => fail("nothing decides a link"))

  private def article(
      title: String,
      item: Long,
      quality: String = "",
      importance: String = ""
  ): TheirArticle =
    def word(text: String) = Option.when(text.nonEmpty)(text)
    TheirArticle(PageTitle(title), Some(ItemId(item)), word(quality), word(importance))

  private def compared(theirs: TheirArticle*): Comparison =
    val project =
      TheirProject(ProjectName("yy.wikipedia", "Physics"), Day, "made up", theirs.toVector)
    Comparison.of(graph, list(None, None), None, project)

  private def titles(comparison: Comparison): Vector[String] =
    comparison.rows.map(_.theirs.title.value)

  "A comparison" should "tell where each of their articles stands here" in {
    val comparison = compared(
      article("Atom", 1),
      article("Dispute", 5),
      article("Game", 4),
      article("Lens", 2),
      article("Rook", 3),
      article("Zwischenzug", 99)
    )
    comparison.rows.map(row => row.theirs.title.value -> row.part.word) shouldBe Vector(
      "Atom" -> "certain",
      "Dispute" -> "contradictory",
      "Game" -> "elsewhere",
      "Lens" -> "undecided",
      "Rook" -> "elsewhere",
      "Zwischenzug" -> "missing"
    )
    comparison.counts shouldBe Map(
      Beside.Certain -> 1,
      Beside.Undecided -> 1,
      Beside.Contradictory -> 1,
      Beside.Elsewhere -> 2,
      Beside.Missing -> 1
    )
  }

  it should "take the article that stands best when two here have one item" in {
    compared(article("Atom", 1)).rows.map(row => row.part -> row.ours.map(_.title.value)) shouldBe
      Vector(Beside.Certain -> Some("Атом"))
  }

  it should "count an article without an item and show it nowhere" in {
    val comparison = compared(article("Atom", 1), article("Lens", 2).copy(item = None))
    titles(comparison) shouldBe Vector("Atom")
    comparison.withoutItem shouldBe 1
    comparison.counts.values.sum shouldBe 1
    comparison.counts.keySet shouldBe Beside.values.toSet
  }

  it should "be ordered by their importance, then their quality, then the title" in {
    titles(
      compared(
        article("none", 1),
        article("curious", 2, "FA", "Curious"),
        article("mid", 3, "FA", "Mid"),
        article("high, B, b", 4, "B", "High"),
        article("high, B, a", 5, "B", "High"),
        article("high, odd", 6, "Odd", "High"),
        article("high, none", 7, "", "High"),
        article("high, FA", 8, "FA", "High"),
        article("top", 9, "Stub", "Top")
      )
    ) shouldBe Vector(
      "top",
      "high, FA",
      "high, B, a",
      "high, B, b",
      "high, odd",
      "high, none",
      "mid",
      "curious",
      "none"
    )
  }

  it should "keep their words apart from ours" in {
    val first = Quality("I", 1)
    val high = Importance("висока", 1)
    val ratings = Some(
      MadeRatings(
        "xx.wikipedia",
        Day,
        Ukrainian.Names,
        Map(
          101L -> Vector(Rating("Фізика", Some(first), Some(high))),
          103L -> Vector(Rating("Шахи", Some(first), Some(high)))
        )
      )
    )
    val theirs = TheirProject(
      ProjectName("yy.wikipedia", "Physics"),
      Day,
      "made up",
      Vector(article("Atom", 1), article("Lens", 2, "B", "Top"), article("Rook", 3, "FA", "Low")) :+
        article("Zwischenzug", 99, "C", "Low")
    )
    val own = list(Some(OwnProject.Named("Фізика")), ratings)
    val out = StringWriter()
    Tsv.write(Comparison.columns, Comparison.of(graph, own, ratings, theirs).rows, out): Unit
    out.toString shouldBe
      """part	page_id	title	item	their_title	their_quality	their_importance	quality	importance
        |undecided	102	Лінза	Q2	Lens	B	Top		
        |elsewhere	103	Тура	Q3	Rook	FA	Low	I	
        |missing			Q99	Zwischenzug	C	Low		
        |certain	101	Атом	Q1	Atom			I	висока
        |""".stripMargin
  }

  it should "say that a project gives no importance" in {
    compared(article("Atom", 1, "B")).hasImportance shouldBe false
    compared(article("Atom", 1, "B", "Unknown"), article("Lens", 2, "B", "NA")).hasImportance
      .shouldBe(false)
    compared(article("Atom", 1), article("Lens", 2, "", "Low")).hasImportance shouldBe true
  }
