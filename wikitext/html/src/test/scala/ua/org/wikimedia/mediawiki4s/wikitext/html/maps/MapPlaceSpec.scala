package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{MapMessages, Notices}
import ua.org.wikimedia.mediawiki4s.wikitext.html.cite.Numerals

class MapPlaceSpec extends AnyFlatSpec with Matchers:

  private def words(latitude: Double, longitude: Double, language: String = "en") =
    MapPlace.words(latitude, longitude, Numerals.of(language, ownDigits = true)): (key, values) =>
      Notices.filled(MapMessages.English(key), values*)

  "A place" should "be told in degrees, minutes and seconds" in:
    words(48.856666666667, 2.3522222222222) shouldBe "48°51′24″N 2°21′8″E"
    words(-33.85, -70.5) shouldBe "33°51′0″S 70°30′0″W"

  it should "be rounded to a second, as PHP rounds" in:
    words(50.99999, -0.0001) shouldBe "51°0′0″N 0°0′0″E"
    words(0.5 / 3600, -0.5 / 3600) shouldBe "0°0′1″N 0°0′1″W"
    // Just below a half, which PHP 8.3 rounds twice
    words(0.49999999999999994 / 3600, 0) shouldBe "0°0′1″N 0°0′0″E"

  it should "be written with the digits of the language" in:
    words(12.5, 3, "fa") shouldBe "۱۲°۳۰′۰″N ۳°۰′۰″E"
