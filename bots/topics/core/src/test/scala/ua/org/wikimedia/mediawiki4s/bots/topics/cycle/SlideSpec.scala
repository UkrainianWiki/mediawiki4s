package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

class SlideSpec extends AnyFlatSpec with Matchers:

  /** A way whose categories have so many articles that belong, that differ and that are wrong. */
  private def way(counts: (Int, Int, Int)*): Vector[Tally] =
    counts.toVector.zipWithIndex.map { case ((belong, differ, wrong), at) =>
      Tally(CategoryNode(at), belong, differ, wrong)
    }

  "The mark" should "stand on the steepest fall, not on the last step" in {
    Slide.Usual.mark(way((50, 0, 0), (45, 5, 0), (5, 5, 40), (0, 2, 48))) shouldBe Some(2)
  }

  it should "stand on the earliest of the steep falls of a slide" in {
    // Physics, optics, light, sight, depiction and the fine arts, as they were counted by hand.
    val physics =
      way((40, 5, 0), (99, 15, 4), (11, 4, 1), (10, 8, 13), (3, 2, 2), (0, 3, 44))
    Slide.Usual.mark(physics) shouldBe Some(3)
    // Only the steepest fall.
    Slide(5, 1.0).mark(physics) shouldBe Some(5)
  }

  it should "not stand on a link into a category of which more belongs than is wrong" in {
    // Physics, electrodynamics, electricity and electrophysiology: a slow fall.
    Slide.Usual.mark(way((50, 0, 0), (22, 2, 6), (22, 12, 7), (8, 2, 14))) shouldBe Some(3)
    // Where the wikis only differ nothing is wrong, however far the share falls.
    Slide.Usual.mark(way((50, 0, 0), (5, 45, 0), (0, 5, 45))) shouldBe Some(2)
  }

  it should "not stand on a category with few judged articles" in {
    Slide.Usual.mark(way((50, 0, 0), (0, 0, 4), (0, 0, 40))) shouldBe Some(2)
    // The share before it counts on.
    Slide.Usual.mark(way((50, 0, 0), (0, 0, 4), (48, 0, 0), (0, 0, 40))) shouldBe Some(3)
  }

  it should "take a topic with few judged articles as belonging to itself" in {
    Slide.Usual.mark(way((0, 0, 1), (0, 0, 40))) shouldBe Some(1)
  }

  it should "stand nowhere when the share does not fall" in {
    Slide.Usual.mark(way((5, 0, 40), (40, 0, 5))) shouldBe None
    Slide.Usual.mark(way((50, 0, 0))) shouldBe None
  }

  "A foreign place" should "have more wrong articles than belonging ones, of enough" in {
    def foreign(counts: (Int, Int, Int)): Boolean = Slide.Usual.foreign(way(counts).head)
    foreign((2, 0, 3)) shouldBe true
    foreign((0, 0, 4)) shouldBe false
    foreign((3, 0, 3)) shouldBe false
    // That the wikis differ is no fault.
    foreign((0, 780, 0)) shouldBe false
  }
