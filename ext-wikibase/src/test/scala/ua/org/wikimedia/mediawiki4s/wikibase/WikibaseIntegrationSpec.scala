package ua.org.wikimedia.mediawiki4s.wikibase

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}
import ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable
import ua.org.wikimedia.mediawiki4s.wikibase.model.EntityLookup

/** The pack's bindings against live Wikimedia wikis; read-only, run only with
  * `MEDIAWIKI4S_INTEGRATION=1`.
  */
@Slow
class WikibaseIntegrationSpec extends AnyFlatSpec with Matchers:

  private lazy val wikidata = Wiki("www.wikidata.org")
  private lazy val wikipedia = Wiki("en.wikipedia.org")

  "WbGetEntities" should "find an item on Wikidata" taggedAs Integration in {
    val result =
      wikidata.call(WbGetEntities.byIds(Seq("Q1"), WbGetEntities.identity ++ WbGetEntities.info))
    result should have size 1
    result.head match
      case EntityLookup.Found(entity) => entity.id shouldBe "Q1"
      case other                      => fail(s"not found: $other")
  }

  it should "fail with ModuleUnavailable on a wiki without the Wikibase repository" taggedAs
    Integration in {
      the[ModuleUnavailable] thrownBy wikipedia.call(WbGetEntities.byIds(Seq("Q1"))) shouldBe
        ModuleUnavailable("wbgetentities")
      wikipedia.site.missingModules(Seq(WbGetEntitiesParams.meta)) should have size 1
    }

  "WbSearchEntities" should "find items on Wikidata" taggedAs Integration in {
    wikidata.call(WbSearchEntities("universe", "en")).hits should not be empty
  }
