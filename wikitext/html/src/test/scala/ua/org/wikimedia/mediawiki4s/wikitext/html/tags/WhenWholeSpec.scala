package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.TagPage
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Passage

class WhenWholeSpec extends AnyFlatSpec with Matchers:

  private def passage(text: String): Passage =
    Passage(TagPage.Expanded(text, Vector.empty), isShown = true, isOfPage = true)

  /** The whole HTML of a text is the text itself. */
  private def filled(places: WhenWhole): String => String = places.filled(_.expanded.text)

  "A place" should "be as long as was asked for, and be filled" in {
    val places = WhenWhole()
    val all = for length <- Vector(WhenWhole.Shortest, 40, 100) yield
      val place = places.place(length, _ => s"[$length]")
      place should have length length
      WhenWhole.isPlace(place) shouldBe true
      place
    filled(places)(all.mkString("a", " ", "b")) shouldBe s"a[${WhenWhole.Shortest}] [40] [100]b"
  }

  it should "not be shorter than it can be" in {
    an[IllegalArgumentException] should be thrownBy
      WhenWhole().place(WhenWhole.Shortest - 1, _ => "")
  }

  "A text with a place made before" should "have it filled" in {
    val places = WhenWhole()
    val first = places.place(40, _ => "$1\\")
    val second = places.place(40, whole => whole(passage(s"($first)")))
    filled(places)(s"$second$first") shouldBe "($1\\)$1\\"
  }

  "What only looks like a place" should "stay" in {
    val places = WhenWhole()
    val other = WhenWhole().place(40, _ => "a")
    val own = places.place(40, _ => "b")
    val cut = own.take(20)
    filled(places)(s"$other$cut$own") shouldBe s"$other${cut}b"
    filled(WhenWhole())(own) shouldBe own
    WhenWhole.isPlace("abc") shouldBe false
    WhenWhole.isPlace("") shouldBe false
  }

  "Places" should "be filled in the order in which they were made, each once" in {
    val places = WhenWhole()
    val order = mutable.ArrayBuffer.empty[Int]
    val made = (1 to 3).map: number =>
      places.place(
        40,
        _ =>
          order += number
          number.toString
      )
    val fill = filled(places)
    order.toVector shouldBe Vector(1, 2, 3)
    fill(made(2) + made(0) + made(2)) shouldBe "313"
    order.toVector shouldBe Vector(1, 2, 3)
  }
