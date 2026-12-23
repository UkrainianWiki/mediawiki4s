package ua.org.wikimedia.mediawiki4s.id

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import scala.compiletime.testing.typeCheckErrors

class RevisionIdSpec extends AnyFlatSpec with Matchers:

  "RevisionId" should "read and write the number" in {
    upickle.default.read[RevisionId]("5001") shouldBe RevisionId(5001)
    upickle.default.write(RevisionId(5001)) shouldBe "5001"
  }

  it should "sort as its number" in {
    Vector(RevisionId(9), RevisionId(3)).sorted shouldBe Vector(RevisionId(3), RevisionId(9))
  }

  it should "not be taken for a Long or a PageId, nor either for it" in {
    typeCheckErrors("val n: Long = RevisionId(5)") should not be empty
    typeCheckErrors("val r: RevisionId = 5L") should not be empty
    typeCheckErrors("val r: RevisionId = PageId(5)") should not be empty
  }

  it should "compare with a revision id, and not with a page id or a number" in {
    typeCheckErrors("RevisionId(1) == RevisionId(1)") shouldBe empty
    typeCheckErrors("RevisionId(1) == PageId(1)") should not be empty
    typeCheckErrors("PageId(1) != RevisionId(1)") should not be empty
    typeCheckErrors("RevisionId(1) == 1L") should not be empty
  }

  it should "match by its number in a pattern" in {
    val matched = RevisionId(5001) match
      case RevisionId(5001L) => true
      case _                 => false
    matched shouldBe true
  }
