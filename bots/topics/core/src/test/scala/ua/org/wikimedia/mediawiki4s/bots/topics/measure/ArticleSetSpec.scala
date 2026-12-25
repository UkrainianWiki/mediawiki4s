package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.dumps.categories.ArticleNode

class ArticleSetSpec extends AnyFlatSpec with Matchers:

  // Three words, the last with two articles only.
  private val Articles = 130

  private def of(numbers: Int*): ArticleSet =
    ArticleSet.where(Articles)(article => numbers.contains(article.value))

  private def numbers(set: ArticleSet): Vector[Int] =
    val found = Vector.newBuilder[Int]
    set.foreach(article => found += article.value)
    found.result()

  "A set of more than 64 articles" should "hold those at the ends of its words" in {
    val set = of(0, 63, 64, 129)
    set.size shouldBe 4
    numbers(set) shouldBe Vector(0, 63, 64, 129)
    Vector(62, 63, 64, 65, 127, 128, 129).filter(at => set.contains(ArticleNode(at))) shouldBe
      Vector(63, 64, 129)
  }

  it should "hold every article of a graph of any size, or none" in {
    Vector(0, 1, 63, 64, 65, 128, 129).foreach { articles =>
      val every = ArticleSet.all(articles)
      every shouldBe ArticleSet.where(articles)(_ => true)
      every.size shouldBe articles
      ArticleSet.empty(articles) shouldBe ArticleSet.where(articles)(_ => false)
    }
  }

  it should "be joined, cut and taken away from another across the words" in {
    val left = of(1, 63, 64, 129)
    val right = of(63, 65, 129)
    numbers(left & right) shouldBe Vector(63, 129)
    numbers(left | right) shouldBe Vector(1, 63, 64, 65, 129)
    numbers(left - right) shouldBe Vector(1, 64)
    left.shared(right) shouldBe 2
  }

  it should "equal the set of a walk with the same articles" in {
    val made = MadeGraph(
      Vector("Topic", "Other"),
      Vector.empty,
      MadeGraph.in(63, "Other") ++ MadeGraph.in(2, "Topic") ++ MadeGraph.in(64, "Other") ++
        MadeGraph.in(1, "Topic")
    )
    val walked = Walks(made.graph).articles(made.node("Topic"), made.all)
    walked shouldBe of(63, 64, 129)
    walked.size shouldBe 3
  }
