package ua.org.wikimedia.mediawiki4s.id

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import scala.compiletime.testing.typeCheckErrors

class PageIdSpec extends AnyFlatSpec with Matchers:

  "PageId" should "read and write the number" in {
    upickle.default.read[PageId]("7") shouldBe PageId(7)
    upickle.default.write(PageId(7)) shouldBe "7"
  }

  it should "sort as its number" in {
    Vector(PageId(9), PageId(3), PageId(5)).sorted shouldBe Vector(PageId(3), PageId(5), PageId(9))
  }

  it should "not be taken for a Long, nor a Long for it" in {
    typeCheckErrors("val n: Long = PageId(5)") should not be empty
    typeCheckErrors("val p: PageId = 5L") should not be empty
    typeCheckErrors("PageId(1) == 1L") should not be empty
  }

  it should "match by its number in a pattern" in {
    val matched = PageId(7) match
      case PageId(7L) => true
      case _          => false
    matched shouldBe true
  }
