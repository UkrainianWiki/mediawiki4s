package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ComparisonSpec extends AnyFlatSpec with Matchers:

  private val Asked = 50

  private def comparison(compared: Int, excused: Int = 0): Comparison =
    Comparison(Asked, compared, excused, Vector.empty)

  "A comparison" should "be right when all that was asked is compared and alike" in {
    comparison(Asked).wrong(Comparison.mostOf(Asked)) shouldBe None
  }

  it should "be wrong when nothing came from either side" in {
    comparison(0).wrong(1) shouldBe Some(
      "nothing to compare: the question gave nothing, what it names may have another name now"
    )
  }

  it should "be wrong when all that came was left out" in {
    comparison(0, excused = 3).wrong(1) shouldBe
      Some("nothing to compare: all 3 items were left out, run it again later")
  }

  it should "be wrong when too few of the asked items are compared" in {
    val least = Comparison.mostOf(Asked)
    least shouldBe 40
    comparison(least).wrong(least) shouldBe None
    comparison(least - 1).wrong(least) shouldBe
      Some("too few to compare: 39, at least 40 are needed")
  }

  it should "be wrong when more than a tenth is left out" in {
    comparison(45, excused = 5).wrong(1) shouldBe None
    comparison(44, excused = 6).wrong(1) shouldBe
      Some("too many left out: 6 of 50, at most 5 may be, run it again later")
  }

  it should "count what is left out against what came where more came than was asked" in {
    Comparison(1, 180, 20, Vector.empty).wrong(1) shouldBe None
    Comparison(1, 179, 21, Vector.empty).wrong(1) should not be empty
  }

  it should "let one item of a short list be left out" in {
    Comparison(1, 3, 1, Vector.empty).wrong(1) shouldBe None
    Comparison(1, 3, 2, Vector.empty).wrong(1) should not be empty
  }

  it should "tell the differences and what else is wrong" in {
    val differences = Vector(Difference(7001, Difference.What.OnlyApi))
    Comparison(Asked, Asked, 0, differences).wrong(1) shouldBe
      Some("1 difference: 7001 only in the API")
    Comparison(Asked, 1, 0, differences).wrong(2) shouldBe
      Some("too few to compare: 1, at least 2 are needed; 1 difference: 7001 only in the API")
  }

  "Most of the items" should "be one at least" in {
    Comparison.mostOf(0) shouldBe 1
    Comparison.mostOf(1) shouldBe 1
    Comparison.mostOf(3) shouldBe 3
  }

  "An answer that is only timed" should "have as many items as are needed" in {
    Comparison.lacking(0, 1) shouldBe Some(
      "the question gave nothing, what it names may have another name now"
    )
    Comparison.lacking(3, 4) shouldBe Some("only 3 came, at least 4 are needed")
    Comparison.lacking(4, 4) shouldBe None
  }

  "A question" should "say that it gave nothing, or too little" in {
    LiveQuestions.enough("the pages", 2)(Vector(1, 2)) shouldBe Vector(1, 2)
    def lost(came: Vector[Int]) =
      intercept[QuestionLost](LiveQuestions.enough("the pages", 2)(came)).getMessage
    lost(Vector.empty) shouldBe
      "the pages: the question gave nothing, what it names may have another name now"
    lost(Vector(1)) shouldBe "the pages: only 1 came, at least 2 are needed"
  }
