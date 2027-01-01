package ua.org.wikimedia.mediawiki4s.title

import scala.compiletime.testing.typeCheckErrors

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.PageId

class PageRefSpec extends AnyFlatSpec with Matchers:

  "PageRef" should "build a category's reference from either form" in {
    PageRef.category(CategoryName("Example files")) shouldBe
      PageRef.category(Category("Example files"))
    PageRef.category(CategoryName("Example files")) shouldBe
      PageRef.Title(Category("Example files"))
  }

  it should "build a page's reference from a file's name with its prefix" in {
    PageRef.page(FileName("Example.png")) shouldBe PageRef.Title(PageTitle("File:Example.png"))
  }

  it should "take an id where any title type is expected" in {
    val ref: PageRef[FileTitle] = PageRef.Id(PageId(7))
    ref shouldBe PageRef.Id(PageId(7))
  }

  it should "take a file's reference where a page's is expected" in {
    val ref: PageRef[PageTitle] = PageRef.file(FileName("Example.png"))
    ref shouldBe PageRef.Title(File("Example.png"))
  }

  it should "not take a page where a category is expected" in {
    typeCheckErrors(
      """val ref: PageRef[CategoryTitle] = PageRef.page(PageTitle("Example page"))"""
    ) should not be empty
  }
