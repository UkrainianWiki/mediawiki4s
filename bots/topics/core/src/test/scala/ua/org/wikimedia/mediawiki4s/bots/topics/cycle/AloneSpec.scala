package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{ArticleCategories, LinkSet}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{ArticleSet, MadeGraph, Walks}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}

class AloneSpec extends AnyFlatSpec with Matchers:

  /** What each link brings by [[Alone]] and by two walks, with it and without it. */
  private def compared(made: MadeGraph, over: LinkSet, counted: ArticleSet): Unit =
    val graph = made.graph
    val topic = CategoryNode(0)
    val alone = Alone(graph, topic, over)
    val articles = alone.articles(counted)
    val some = LinkSet.of(graph.links, over.toVector.filter(_.value % 3 != 0))
    val left = ArticleSet.all(graph.articles) - counted
    val ofSome = alone.articles(some, Some(left), ArticleCategories(graph))
    val walks = Walks(graph)
    val whole = walks.walk(topic, over)
    graph.allCategories.foreach(node => alone.reaches(node) shouldBe whole.reaches(node))
    over.foreach { link =>
      val without = walks.walk(topic, over - LinkSet.of(graph.links, Vector(link)))
      val lost = (whole.articles - without.articles) & counted
      withClue(s"${MadeTopic.name(made, link)} of ${made.links.toString}: ") {
        articles(link) shouldBe lost.size
        if some.contains(link) then ofSome(link) shouldBe lost.size
        alone.categories(link) shouldBe
          graph.allCategories.count(node => whole.reaches(node) && !without.reaches(node))
        alone.broughtBy(link, counted).toSet shouldBe
          graph.allArticles.filter(lost.contains).toSet
      }
    }

  "What only one link brings" should "leave out what is reached another way, loops and all" in {
    val made = MadeGraph(
      Vector("T", "A", "B", "C", "D"),
      Vector("T" -> "A", "A" -> "B", "B" -> "A", "T" -> "C", "B" -> "D", "D" -> "B", "D" -> "D"),
      MadeGraph.in(2, "A") ++ MadeGraph.in(3, "B", "C") ++ MadeGraph.in(1, "B", "D")
    )
    compared(made, made.all, ArticleSet.all(made.graph.articles))
    compared(made, made.allBut("A" -> "B"), ArticleSet.all(made.graph.articles))
  }

  it should "be told at once where very many links lead back to one category" in {
    // The one link into Hub that leads from the topic has the highest number of them.
    val many = Vector.tabulate(60000)(at => s"P${at.toString}")
    val made = MadeGraph(
      ("T" +: "Hub" +: many) :+ "Gate",
      many.map("Hub" -> _) ++ many.map(_ -> "Hub") ++ Vector("T" -> "Gate", "Gate" -> "Hub"),
      Vector.empty
    )
    val alone = Alone(made.graph, CategoryNode(0), made.all)
    val from = System.nanoTime()
    val only = made.all.toVector.count(alone.onlyWay)
    // Two for the ways in, and one into each that leads back; milliseconds unless each scans all.
    only shouldBe many.size + 2
    (System.nanoTime() - from) / 1000000 should be < 2000L
  }

  it should "be what two walks tell apart, on graphs made at random" in {
    val random = Random(20261224)
    (0 until 200).foreach { _ =>
      val count = 2 + random.nextInt(10)
      val titles = Vector.tabulate(count)(at => s"C${at.toString}")
      def any(): String = titles(random.nextInt(count))
      val links = Vector.fill(random.nextInt(3 * count))(any() -> any()).distinct
      val articles = Vector.fill(20)(Vector.fill(1 + random.nextInt(3))(any()).distinct)
      val made = MadeGraph(titles, links, articles)
      val over = LinkSet.of(
        made.graph.links,
        (0 until made.graph.links).map(LinkId(_)).filter(_ => random.nextInt(5) > 0)
      )
      compared(made, over, ArticleSet.where(20)(_ => random.nextBoolean()))
    }
  }
