package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.list.*
import ua.org.wikimedia.mediawiki4s.dumps.categories.LinkId

/** The answers of `explain` that take a graph too large for a spec. */
class ExplainTextSpec extends AnyFlatSpec with Matchers:

  private val nowhere = Placed(None, None, None, None)
  private def text(ways: Ways) =
    ExplainText("Lens", "Physics", Explained(nowhere, ways), link => s"link ${link.value}")

  "The text" should "tell a search that ended early from an article that is not below" in {
    text(Ways(Vector.empty, true, None)) shouldBe Vector(
      "Lens: not looked far enough: there may be a way from Physics, but the search ended before one"
    )
    text(Ways(Vector.empty, false, None)) shouldBe
      Vector("Lens is not below Physics: no links lead to it from there")
  }

  it should "say that there are more ways" in {
    text(Ways(Vector(Vector(LinkId(3), LinkId(4))), true, None)).drop(2) shouldBe Vector(
      "way 1, 2 links:",
      "  link 3",
      "  link 4",
      "",
      "there are more ways, or may be: --most N gives more"
    )
  }
