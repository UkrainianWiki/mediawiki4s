package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}

@Slow
class ParamInfoIntegrationSpec extends AnyFlatSpec with Matchers:

  private val wiki = Wiki("test.wikipedia.org")

  private def check(path: String, name: String): Unit =
    val result = wiki.call(ParamInfo(path))
    result.modules should not be empty
    val m = result.modules.head
    m.name shouldBe name
    m.parameters should not be empty
    m.source shouldBe Some("MediaWiki")

  "ParamInfo" should "return the main module from the live API" taggedAs Integration in {
    check("main", "main")
  }

  it should "return the paraminfo module from the live API" taggedAs Integration in {
    check("paraminfo", "paraminfo")
  }

  it should "return the query module from the live API" taggedAs Integration in {
    check("query", "query")
  }

  it should "return the categorymembers module from the live API" taggedAs Integration in {
    check("query+categorymembers", "categorymembers")
  }
