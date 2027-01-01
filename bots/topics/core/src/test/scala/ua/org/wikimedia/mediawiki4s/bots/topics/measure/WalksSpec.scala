package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.dumps.categories.ArticleNode

class WalksSpec extends AnyFlatSpec with Matchers:

  private val made = MadeGraph(
    Vector("A", "B", "C", "D"),
    Vector("A" -> "B", "B" -> "C", "A" -> "C", "C" -> "D", "D" -> "A"),
    MadeGraph.in(1, "A") ++ MadeGraph.in(1, "C", "D") ++ MadeGraph.in(1, "D") ++
      Vector(Vector.empty)
  )
  private val walks = Walks(made.graph)

  private def numbers(set: ArticleSet): Vector[Int] =
    val found = Vector.newBuilder[Int]
    set.foreach(article => found += article.value)
    found.result()

  "A walk" should "hold each category at its fewest steps, over the given links only" in {
    val walked = walks.walk(made.node("A"), made.all)
    walked.start shouldBe made.node("A")
    made.nodes("A", "B", "C", "D").map(walked.steps) shouldBe
      Vector(Some(0), Some(1), Some(1), Some(2))
    val cut = walks.walk(made.node("A"), made.allBut("A" -> "C"))
    cut.steps(made.node("C")) shouldBe Some(2)
    walks.walk(made.node("B"), made.allBut("B" -> "C")).steps(made.node("C")) shouldBe None
  }

  it should "hold the articles of its categories, each once" in {
    numbers(walks.articles(made.node("A"), made.all)) shouldBe Vector(0, 1, 2)
    numbers(walks.articles(made.node("B"), made.allBut("B" -> "C"))) shouldBe empty
    numbers(walks.articles(made.nodes("B", "D"), made.allBut("B" -> "C", "D" -> "A"))) shouldBe
      Vector(1, 2)
  }

  it should "give a shortest way to each category" in {
    val walked = walks.walk(made.node("A"), made.all)
    def titles(node: String): Vector[String] =
      walked.way(made.node(node)).map(link => made.categories(made.graph.child(link).value))
    titles("D") shouldBe Vector("C", "D")
    titles("A") shouldBe empty
    walks.walk(made.node("A"), made.allBut("A" -> "C")).way(made.node("D")).size shouldBe 3
  }

  "A set of articles" should "count what two hold, and join them" in {
    val all = made.all
    val left = walks.articles(made.node("A"), made.allBut("C" -> "D", "A" -> "C", "B" -> "C"))
    val right = walks.articles(made.node("C"), made.allBut("D" -> "A"))
    numbers(left) shouldBe Vector(0)
    numbers(right) shouldBe Vector(1, 2)
    val whole = walks.articles(made.node("A"), all)
    (whole.size, whole.shared(right), left.shared(right)) shouldBe ((3, 2, 0))
    numbers(left | right) shouldBe Vector(0, 1, 2)
    numbers(whole & right) shouldBe Vector(1, 2)
    (left | right) shouldBe whole
    (left | right).hashCode shouldBe whole.hashCode
    right.contains(ArticleNode(1)) shouldBe true
    right.contains(ArticleNode(0)) shouldBe false
  }
