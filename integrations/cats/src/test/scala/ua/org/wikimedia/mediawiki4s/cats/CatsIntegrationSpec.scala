package ua.org.wikimedia.mediawiki4s.cats

import _root_.cats.effect.IO
import _root_.cats.effect.unsafe.implicits.global
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import sttp.client4.httpclient.cats.HttpClientCatsBackend
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}
import ua.org.wikimedia.mediawiki4s.cats.syntax.{*, given}
import ua.org.wikimedia.mediawiki4s.modules.{CategoryMembers, Revisions}
import ua.org.wikimedia.mediawiki4s.query.PageResult.Found
import ua.org.wikimedia.mediawiki4s.title.{Category, PageTitle}

@Slow
class CatsIntegrationSpec extends AnyFlatSpec with Matchers:

  "stream" should "emit category members lazily and stop at take" taggedAs Integration in {
    val category = Category("Images from Wiki Loves Earth 2025 in Peru")
    val members = HttpClientCatsBackend
      .resource[IO]()
      .use { backend =>
        val wiki = Wiki("commons.wikimedia.org", backend)
        wiki.pager(CategoryMembers(category)).stream.take(1000).compile.toList
      }
      .unsafeRunSync()

    members should have size 1000
    members.foreach { m =>
      m.pageid.value should be > 0L
      m.title.value should not be empty
    }
  }

  it should "emit revisions lazily" taggedAs Integration in {
    val title = PageTitle("Sandbox")
    val pages = HttpClientCatsBackend
      .resource[IO]()
      .use { backend =>
        val wiki = Wiki("test.wikipedia.org", backend)
        wiki.query
          .titles(Seq(PageTitle(title.value)))
          .prop(Revisions(Revisions.ids ++ Revisions.timestamp))
          .pages
          .stream
          .take(1)
          .compile
          .toList
      }
      .unsafeRunSync()

    pages match
      case List(Found(_, _, `title`, p, _)) => p.revisions should have size 1
      case other                            => fail(s"not one found page: $other")
  }
