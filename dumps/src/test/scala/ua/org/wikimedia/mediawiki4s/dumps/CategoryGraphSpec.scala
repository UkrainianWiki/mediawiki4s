package ua.org.wikimedia.mediawiki4s.dumps

import java.time.LocalDate

import scala.compiletime.testing.typeCheckErrors

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.PageId

class CategoryGraphSpec extends AnyFlatSpec with Matchers:

  private val Date = LocalDate.of(2026, 1, 1)

  private type Row = CategoryGraph.Builder => Unit

  private def category(id: Long, title: String): Row = _.category(PageId(id), title)
  private def article(id: Long, title: String): Row = _.article(PageId(id), title)
  private def item(page: Long, number: Long): Row = _.item(PageId(page), ItemId(number))
  private def hidden(id: Long): Row = _.hidden(PageId(id))
  private def member(page: Long, category: String): Row = _.member(PageId(page), category)

  private val categories: Vector[Row] = Vector(
    category(10, "Science"),
    category(20, "Physics"),
    category(30, "Chemistry"),
    category(40, "Physical_chemistry"),
    category(50, "Optics"),
    category(60, "Maintenance"),
    category(70, "Loop"),
    category(80, "Empty")
  )

  private val articles: Vector[Row] = Vector(
    article(101, "Atom"),
    article(102, "Light"),
    article(103, "Lens"),
    article(104, "Molecule"),
    article(105, "Stray"),
    article(106, "Draft")
  )

  private val facts: Vector[Row] = Vector(
    item(10, 101),
    item(20, 102),
    item(101, 103),
    item(999, 104),
    hidden(60)
  )

  private val memberships: Vector[Row] = Vector(
    member(20, "Science"),
    member(30, "Science"),
    member(50, "Physics"),
    member(40, "Physics"),
    member(40, "Chemistry"),
    member(70, "Loop"),
    member(60, "Science"),
    member(50, "Maintenance"),
    member(101, "Physics"),
    member(101, "Chemistry"),
    member(102, "Optics"),
    member(102, "Physics"),
    member(103, "Optics"),
    member(104, "Chemistry"),
    member(106, "Maintenance"),
    member(103, "No_such_category"),
    member(999, "Physics")
  )

  private val rows = categories ++ articles ++ facts ++ memberships

  private def build(rows: Vector[Row]): CategoryGraph =
    val builder = CategoryGraph.Builder("xx.wikipedia", Date)
    rows.foreach(_(builder))
    builder.result()

  private val graph = build(rows)

  private def node(title: String): CategoryNode = graph.category(title).get

  private def linksOf(graph: CategoryGraph): Vector[(String, String)] =
    Vector.tabulate(graph.links) { number =>
      val link = LinkId(number)
      graph.title(graph.parent(link)) -> graph.title(graph.child(link))
    }

  private def articlesOf(graph: CategoryGraph, node: CategoryNode): Vector[String] =
    val titles = Vector.newBuilder[String]
    graph.foreachArticle(node)(found => titles += graph.articleTitle(found))
    titles.result()

  /** Everything a graph tells, by its numbers. */
  private def contents(graph: CategoryGraph): Vector[Any] =
    val categoryRows = graph.allCategories.map { found =>
      (
        found.value,
        graph.title(found),
        graph.pageId(found),
        graph.item(found),
        graph.linksFrom(found),
        graph.linksTo(found).map(_.value).toVector,
        articlesOf(graph, found)
      )
    }.toVector
    val articleRows = graph.allArticles.map { found =>
      (found.value, graph.articleTitle(found), graph.articleId(found), graph.articleItem(found))
    }.toVector
    Vector(categoryRows, articleRows, linksOf(graph))

  "CategoryGraph" should "hold the wiki, the date and the categories in page id order" in {
    graph.wiki shouldBe "xx.wikipedia"
    graph.date shouldBe Date
    graph.categories shouldBe 7
    graph.allCategories.map(graph.title).toVector shouldBe Vector(
      "Science",
      "Physics",
      "Chemistry",
      "Physical_chemistry",
      "Optics",
      "Loop",
      "Empty"
    )
    graph.allCategories.map(graph.pageId).toVector shouldBe
      Vector(10L, 20L, 30L, 40L, 50L, 70L, 80L).map(PageId(_))
    graph.category("No_such_category") shouldBe None
  }

  it should "give the links between categories, a parent's together and by the child's number" in {
    graph.links shouldBe 6
    linksOf(graph) shouldBe Vector(
      "Science" -> "Physics",
      "Science" -> "Chemistry",
      "Physics" -> "Physical_chemistry",
      "Physics" -> "Optics",
      "Chemistry" -> "Physical_chemistry",
      "Loop" -> "Loop"
    )
  }

  it should "find a category's links from it and to it" in {
    graph.allCategories.foreach { found =>
      val all = (0 until graph.links).map(LinkId(_))
      graph.linksFrom(found).map(LinkId(_)) shouldBe all.filter(graph.parent(_) == found)
      graph.linksTo(found).toVector shouldBe all.filter(graph.child(_) == found)
    }
    graph.linksFrom(node("Physics")) should have size 2
    graph
      .linksTo(node("Physical_chemistry"))
      .map(l => graph.title(graph.parent(l)))
      .toVector shouldBe
      Vector("Physics", "Chemistry")
  }

  it should "give a category's articles, and keep an article that is in no category" in {
    graph.articles shouldBe 6
    graph.allArticles.map(graph.articleTitle).toVector shouldBe
      Vector("Atom", "Light", "Lens", "Molecule", "Stray", "Draft")
    graph.allArticles.map(graph.articleId).toVector shouldBe
      (101L to 106L).map(PageId(_)).toVector
    articlesOf(graph, node("Physics")) shouldBe Vector("Atom", "Light")
    articlesOf(graph, node("Chemistry")) shouldBe Vector("Atom", "Molecule")
    articlesOf(graph, node("Optics")) shouldBe Vector("Light", "Lens")
    articlesOf(graph, node("Empty")) shouldBe empty
  }

  it should "give the item of a category and of an article that has one" in {
    graph.item(node("Science")) shouldBe Some(ItemId(101))
    graph.item(node("Physics")) shouldBe Some(ItemId(102))
    graph.item(node("Optics")) shouldBe None
    graph.allArticles.map(graph.articleItem).toVector shouldBe
      Some(ItemId(103)) +: Vector.fill(5)(None)
  }

  it should "leave out a hidden category, with its links on either side and its articles" in {
    graph.category("Maintenance") shouldBe None
    linksOf(graph).flatMap((parent, child) =>
      Vector(parent, child)
    ) should not contain "Maintenance"
    graph.allArticles.map(graph.articleTitle).toVector should contain("Draft")
    graph.allCategories.flatMap(articlesOf(graph, _)).toVector should not contain "Draft"
  }

  it should "count a membership given twice once" in {
    val twice = build(rows ++ memberships)
    contents(twice) shouldBe contents(graph)
  }

  it should "give the same graph for the rows in any order" in {
    contents(build(rows.reverse)) shouldBe contents(graph)
    contents(build(memberships ++ facts ++ articles ++ categories)) shouldBe contents(graph)
  }

  it should "keep the last title of a page declared twice" in {
    val renamed = build(rows :+ category(20, "Natural_physics") :+ article(101, "Atoms"))
    renamed.category("Natural_physics").map(renamed.pageId) shouldBe Some(PageId(20))
    renamed.category("Physics") shouldBe None
    renamed.allArticles.map(renamed.articleTitle).toVector should contain("Atoms")
    renamed.allArticles.map(renamed.articleTitle).toVector should not contain "Atom"
  }

  it should "build an empty graph from no rows" in {
    val empty = build(Vector.empty)
    (empty.categories, empty.articles, empty.links) shouldBe ((0, 0, 0))
  }

  "The graph's numbers" should "not compare with another kind or a plain number" in {
    typeCheckErrors("CategoryNode(1) == ArticleNode(1)") should not be empty
    typeCheckErrors("LinkId(1) == CategoryNode(1)") should not be empty
    typeCheckErrors("LinkId(1) == 1") should not be empty
    typeCheckErrors("ItemId(1) == PageId(1)") should not be empty
    typeCheckErrors("LinkId(1) == LinkId(1)") shouldBe empty
  }

  "ItemId.parse" should "read Q and a number" in {
    ItemId.parse("Q42") shouldBe Some(ItemId(42))
    ItemId.parse(s"Q${Long.MaxValue}") shouldBe Some(ItemId(Long.MaxValue))
    ItemId(42).text shouldBe "Q42"
  }

  it should "refuse anything else" in {
    Vector(
      "P31",
      "q42",
      "Q042",
      "Q0",
      "L1",
      "Q",
      "",
      "42",
      "Q-1",
      "Q+1",
      "Q 1",
      "Q1 ",
      "Q9223372036854775808",
      "Q١"
    ).foreach(text => withClue(text)(ItemId.parse(text) shouldBe None))
  }
