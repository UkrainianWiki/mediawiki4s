package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ReachSpec extends AnyFlatSpec with Matchers:

  // Root has one article, Science one, Physics one it shares with Art, Lost one; two are under
  // Art alone, and three in no category.
  private val made = MadeGraph(
    Vector("Root", "Science", "Physics", "Art", "Lost"),
    Vector("Root" -> "Science", "Science" -> "Physics", "Root" -> "Art"),
    MadeGraph.in(1, "Root") ++ MadeGraph.in(1, "Science") ++
      MadeGraph.in(1, "Physics", "Art") ++ MadeGraph.in(1, "Lost") ++ MadeGraph.in(2, "Art") ++
      Vector.fill(4)(Vector.empty)
  )
  private val walks = Walks(made.graph)
  private val root = Some(made.node("Root"))
  private val main = made.nodes("Science", "Art")

  "Reach" should "be the share of all articles under the root and under a main subject" in {
    Reach.of(walks, root, main, made.all) shouldBe Reach(0.5, Some(0.4))
  }

  it should "count over the given links only" in {
    val over = made.allBut("Root" -> "Science", "Science" -> "Physics")
    Reach.of(walks, root, made.nodes("Science"), over) shouldBe Reach(0.4, Some(0.1))
  }

  it should "tell nothing of subjects without a main one, and nothing under a root that is gone" in {
    Reach.of(walks, root, Vector.empty, made.all) shouldBe Reach(0.5, None)
    Reach.of(walks, None, main, made.all) shouldBe Reach(0.0, Some(0.4))
  }
