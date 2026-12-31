package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Every id of the occupations' sets is read: a typo would fail them all. */
class OccupationsSpec extends AnyFlatSpec with Matchers:

  "Occupations" should "hold every id it names" in {
    Vector(
      Occupations.Film,
      Occupations.Translation,
      Occupations.Performing,
      Occupations.Panorama,
      Occupations.Building,
      Occupations.Writing,
      Occupations.Visual
    ).map(_.size) shouldBe Vector(4, 1, 3, 2, 1, 7, 5)
  }
