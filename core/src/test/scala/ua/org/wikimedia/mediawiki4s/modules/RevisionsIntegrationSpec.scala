package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}
import ua.org.wikimedia.mediawiki4s.query.PageResult.Found

@Slow
class RevisionsIntegrationSpec extends AnyFlatSpec with Matchers:

  private val host = "test.wikipedia.org"
  private val title = PageTitle("Sandbox")

  private val meta =
    Revisions.ids ++ Revisions.timestamp ++ Revisions.user ++ Revisions.userid ++ Revisions.comment

  "Revisions.history" should "return revisions from the live API" taggedAs Integration in {
    val result =
      Wiki(host).pager(Revisions.history(title, meta, RevisionsParams().limit(500))).take(500)
    result should not be empty
    result.foreach(_.revid.value should be > 0L)
  }

  it should "return one revision with content, stopping after the first response" taggedAs
    Integration in {
      val result = Wiki(host)
        .pager(Revisions.history(title, meta ++ Revisions.content, RevisionsParams().limit(1)))
        .take(1)
      result should have size 1
      result.head.content shouldBe defined
    }

  "Revisions" should "return the latest content of several pages" taggedAs Integration in {
    val pages = Wiki(host).query
      .titles(Seq(title, PageTitle("Main Page")))
      .prop(Revisions(meta ++ Revisions.content))
      .pages
      .all
    pages should have size 2
    pages.foreach {
      case Found(_, _, _, p, _) => p.revisions.head.content shouldBe defined
      case other                => fail(s"not a found page: $other")
    }
  }
