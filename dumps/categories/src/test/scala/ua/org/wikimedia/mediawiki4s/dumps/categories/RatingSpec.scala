package ua.org.wikimedia.mediawiki4s.dumps.categories

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.record.{Importance, Quality, Rating}

class RatingSpec extends AnyFlatSpec with Matchers:

  private val second = Quality("II", 1)
  private val fourth = Quality("IV", 3)
  private val high = Importance("high", 1)

  private val ratings = Vector(
    Rating("Physics", None, Some(high)),
    Rating("Kyiv", Some(fourth), None),
    Rating("Music", Some(second), None)
  )

  "The best quality" should "be the best that is known" in {
    Rating.bestQuality(ratings) shouldBe Some(second)
    Rating.bestQuality(ratings.take(1)) shouldBe None
    Rating.bestQuality(Vector.empty) shouldBe None
  }

  "The rating of a project" should "be its own alone" in {
    Rating.of(ratings, "Physics") shouldBe Some(Rating("Physics", None, Some(high)))
    Rating.of(ratings, "Chess") shouldBe None
  }

  "Grades" should "stand from the best to the worst" in {
    Vector(fourth, second).sorted shouldBe Vector(second, fourth)
    Vector(Importance("low", 3), high).sorted.map(_.word) shouldBe Vector("high", "low")
  }
