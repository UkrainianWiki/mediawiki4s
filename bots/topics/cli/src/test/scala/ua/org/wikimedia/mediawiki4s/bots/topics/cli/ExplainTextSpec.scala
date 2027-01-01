package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.list.*
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{ArticleSet, BehindLink}
import ua.org.wikimedia.mediawiki4s.dumps.categories.LinkId
import ua.org.wikimedia.mediawiki4s.title.CategoryName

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

  it should "say that a link to discuss would make an undecided article certain" in {
    val none = ArticleSet.where(1)(_ => false)
    val asking =
      Vector(
        BehindLink(
          LinkId(3),
          Mark.Discuss(CategoryName("A"), CategoryName("B"), "is it?"),
          none,
          none
        )
      )
    ExplainText.wouldBeCertain(asking, link => s"link ${link.value}") shouldBe Vector(
      "",
      "it would be certain if a link to discuss were followed:",
      "  link 3: is it?"
    )
    ExplainText.wouldBeCertain(Vector.empty, _ => "") shouldBe empty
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
