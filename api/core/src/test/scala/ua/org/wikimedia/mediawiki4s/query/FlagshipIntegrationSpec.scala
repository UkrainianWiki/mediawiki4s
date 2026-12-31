package ua.org.wikimedia.mediawiki4s.query

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}
import ua.org.wikimedia.mediawiki4s.modules.*
import PageResult.*
import ua.org.wikimedia.mediawiki4s.title.{Category, Namespace, PageRef}

@Slow
class FlagshipIntegrationSpec extends AnyFlatSpec with Matchers:

  private val host = "commons.wikimedia.org"
  private val category = Category("Images from Wiki Loves Earth 2025 in Peru")

  "the flagship read" should "stream complete file pages from a live wiki" taggedAs Integration in {
    val result = Wiki(host).query
      .generator(
        CategoryMembers(
          CategoryMembersParams(PageRef.category(category)).namespace(Namespace.File).limit(20)
        )
      )
      .prop(Info())
      .prop(Revisions(Revisions.ids ++ Revisions.timestamp ++ Revisions.content))
      .prop(ImageInfo(ImageInfo.timestamp ++ ImageInfo.url ++ ImageInfo.size))
      .pages
      .take(30)
    result should have size 30
    val found = result.collect { case f: Found[?] => f }
    found should have size 30
    found.foreach(_.ns shouldBe Namespace.File)
    found.map(_.pageId).distinct should have size 30
    found.foreach { f =>
      f.props.revisions should have size 1
      f.props.revisions.head.content shouldBe defined
      f.props.imageinfo.head.url shouldBe defined
      f.props.info.lastrevid.value should be > 0L
    }
  }
