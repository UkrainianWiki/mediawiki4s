package ua.org.wikimedia.mediawiki4s.modules

import scala.compiletime.testing.typeCheckErrors

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Category, CategoryName, File, FileName}

class PageSelectionSpec extends AnyFlatSpec with Matchers:

  "PageSelection" should "take titles in any form of a page's title, as titles" in {
    val files: PageSelection.Titles = PageSelection.titles(FileName("Example.png"))
    files shouldBe PageSelection.Titles(Seq(File("Example.png")))
    PageSelection.titles(CategoryName("Examples"), CategoryName("More examples")) shouldBe
      PageSelection.Titles(Seq(Category("Examples"), Category("More examples")))
  }

  it should "take page ids as page ids and revision ids as revision ids only" in {
    typeCheckErrors(
      "import ua.org.wikimedia.mediawiki4s.id.RevisionId; PageSelection.Ids(Seq(RevisionId(7)))"
    ) should not be empty
  }

  it should "have no case for a generator, which is a setter of its own" in {
    typeCheckErrors("PageSelection.Generator") should not be empty
  }
