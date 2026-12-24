package ua.org.wikimedia.mediawiki4s

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors

/** The hand-written entry points take a title typed, never a plain string, and a category or a file
  * only in a form that names one.
  */
class TitleEntryPointsSpec extends AnyFlatSpec with Matchers:

  "The entry points" should "refuse a plain string where a title is taken" in {
    typeCheckErrors("""
      import ua.org.wikimedia.mediawiki4s.modules.Move
      Move("A", "B", "r")
    """) should not be empty
    typeCheckErrors("""
      val wiki: Wiki[sttp.shared.Identity] = Wiki("example.org")
      wiki.pages.text("A")
    """) should not be empty
  }

  they should "refuse a page title where a category is taken" in {
    typeCheckErrors("""
      import ua.org.wikimedia.mediawiki4s.modules.CategoryMembers
      import ua.org.wikimedia.mediawiki4s.title.PageTitle
      CategoryMembers(PageTitle("Category:X"))
    """) should not be empty
  }

  they should "take the typed forms" in {
    typeCheckErrors("""
      import ua.org.wikimedia.mediawiki4s.modules.{CategoryMembers, Move}
      import ua.org.wikimedia.mediawiki4s.title.{Category, CategoryName, PageTitle}
      val wiki: Wiki[sttp.shared.Identity] = Wiki("example.org")
      wiki.pages.text(PageTitle("A"))
      Move(PageTitle("A"), PageTitle("B"), "r")
      CategoryMembers(Category("X"))
      CategoryMembers(CategoryName("X"))
    """) shouldBe empty
  }
