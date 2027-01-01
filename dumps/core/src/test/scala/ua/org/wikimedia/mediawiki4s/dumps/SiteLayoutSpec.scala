package ua.org.wikimedia.mediawiki4s.dumps

import java.nio.file.Path
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*

class SiteLayoutSpec extends AnyFlatSpec with Matchers:

  private val Date = LocalDate.of(2026, 12, 1)
  private val Root = Path.of("root")
  private val Site = uri"https://example.org/mirror"

  "SiteLayout" should "have the site's paths of a run, its status and its tables" in {
    SiteLayout.run("ukwiki", Date) shouldBe Vector("ukwiki", "20261201")
    SiteLayout.status("ukwiki", Date) shouldBe Vector("ukwiki", "20261201", "dumpstatus.json")
    SiteLayout.table("ukwiki", Date, "page") shouldBe
      Vector("ukwiki", "20261201", "ukwiki-20261201-page.sql.gz")
  }

  it should "have the site's paths of the history files and the page views" in {
    SiteLayout.History shouldBe Vector("other", "mediawiki_history")
    SiteLayout.Pageviews shouldBe Vector("other", "pageview_complete")
  }

  it should "have the site's path of a run of the content files" in {
    SiteLayout.content("ukwiki", Date) shouldBe
      Vector("other", "mediawiki_content_current", "ukwiki", "2026-12-01", "xml", "bzip2")
  }

  it should "have the site's path of Wikidata's items" in {
    SiteLayout.entities(Date) shouldBe
      Vector("wikidatawiki", "entities", "20261201", "wikidata-20261201-all.json.bz2")
  }

  it should "give the same path under a folder and under an address" in {
    val page = SiteLayout.table("ukwiki", Date, "page")
    SiteLayout.in(Root, page) shouldBe
      Path.of("root", "ukwiki", "20261201", "ukwiki-20261201-page.sql.gz")
    SiteLayout.at(Site, page).toString shouldBe
      "https://example.org/mirror/ukwiki/20261201/ukwiki-20261201-page.sql.gz"
  }

  it should "refuse a part that is not one name" in {
    Vector("", ".", "..", "a/b", "/a", "a\\b", "../a", "a\u0000b").foreach { part =>
      withClue(s"[$part]") {
        a[DumpError.Damaged] should be thrownBy SiteLayout.in(Root, Vector("ukwiki", part))
        a[DumpError.Damaged] should be thrownBy SiteLayout.at(Site, Vector(part, "20261201"))
      }
    }
  }

  it should "refuse a database or a table that leads out of the root" in {
    a[DumpError.Damaged] should be thrownBy SiteLayout.in(Root, SiteLayout.run("..", Date))
    a[DumpError.Damaged] should be thrownBy
      SiteLayout.in(Root, SiteLayout.table("ukwiki", Date, "/../../page"))
    a[DumpError.Damaged] should be thrownBy
      DumpFolder(Root).runs("../other.wikipedia")
  }
