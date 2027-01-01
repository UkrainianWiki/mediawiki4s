package ua.org.wikimedia.mediawiki4s.testkit

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

class TestSessionSpec extends AnyFlatSpec with Matchers:

  private val At = "2026-01-01T00:00:00Z"

  "TestSession.pageJson" should "take the ids as a PageId and a RevisionId and write their numbers" in {
    typeCheckErrors(
      """TestSession.pageJson("Sandbox", 7L, 10L, "2026-01-01T00:00:00Z", "x")"""
    ) should
      not be empty
    typeCheckErrors(
      """TestSession.pageJson("Sandbox", PageId(7), 10L, "2026-01-01T00:00:00Z", "x")"""
    ) should not be empty
    val page =
      ujson.read(TestSession.pageJson("Sandbox", PageId(7), RevisionId(10), At, "x"))("query")(
        "pages"
      )(0)
    page("pageid").num shouldBe 7
    page("revisions")(0)("revid").num shouldBe 10
  }
