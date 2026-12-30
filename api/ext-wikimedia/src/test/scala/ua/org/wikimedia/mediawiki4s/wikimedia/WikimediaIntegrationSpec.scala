package ua.org.wikimedia.mediawiki4s.wikimedia

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.user.UserName
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.wikimedia.generated.GeoSearchParams

/** The pack's bindings against live Wikimedia wikis; read-only, run only with
  * `MEDIAWIKI4S_INTEGRATION=1`.
  */
@Slow
class WikimediaIntegrationSpec extends AnyFlatSpec with Matchers:

  private lazy val commons = Wiki("commons.wikimedia.org")

  "Commons" should "have every module the pack types" taggedAs Integration in {
    commons.site.require(
      GlobalUserInfoParams.meta,
      GlobalUsageParams.meta,
      PageImagesParams.meta,
      ExtractsParams.meta
    )
  }

  "GlobalUserInfo" should "answer a name without a global account with None" taggedAs Integration in {
    commons.call(GlobalUserInfo.byName(UserName("NoSuchUserXyz12345"))) shouldBe None
  }

  "Extracts" should "give the extract of the main page" taggedAs Integration in {
    val pages = commons.query
      .titles(Seq(PageTitle("Main Page")))
      .prop(Extracts(ExtractsParams().intro().plaintext()))
      .pages
      .take(1)
    pages should have size 1
    pages.head shouldBe a[PageResult.Found[?]]
  }

  "missingModules" should "name the module a wiki lacks" taggedAs Integration in {
    Wiki("www.mediawiki.org").site
      .missingModules(Seq(GeoSearchParams.meta, ExtractsParams.meta))
      .map(_.path) shouldBe Vector("query+geosearch")
  }
