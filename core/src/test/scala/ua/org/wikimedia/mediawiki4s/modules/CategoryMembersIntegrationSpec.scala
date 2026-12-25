package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.title.Category
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}
import ua.org.wikimedia.mediawiki4s.id.PageId

@Slow
class CategoryMembersIntegrationSpec extends AnyFlatSpec with Matchers:

  private val host = "commons.wikimedia.org"
  private val category = Category("Images from Wiki Loves Earth 2025 in Peru")

  "CategoryMembers" should "return a long list from the live API" taggedAs Integration in {
    val result = Wiki(host).pager(CategoryMembers(category)).all
    result.size should be > 1000
    result.foreach { m =>
      m.pageid.value should be > 0L
      m.title.value should not be empty
    }
  }
