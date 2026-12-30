package ua.org.wikimedia.mediawiki4s.model

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import upickle.default._
import ua.org.wikimedia.mediawiki4s.TestFixtures

class ParamInfoSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/paraminfo", name)

  "ParamInfo" should "parse the main module" in {
    val json = loadFixture("main")
    val result = read[ParamInfo](json)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "main"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("action")
  }

  it should "parse the paraminfo module" in {
    val json = loadFixture("paraminfo")
    val result = read[ParamInfo](json)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "paraminfo"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("modules")
  }

  it should "parse the query module" in {
    val json = loadFixture("query")
    val result = read[ParamInfo](json)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "query"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("list")
  }

  it should "parse the categorymembers module" in {
    val json = loadFixture("categorymembers")
    val result = read[ParamInfo](json)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "categorymembers"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("title")
  }

  it should "read array parameter type values without JSON quotes" in {
    val json = loadFixture("categorymembers")
    val result = read[ParamInfo](json)
    val prop = result.modules.head.parameters.find(_.name == "prop").get
    prop.`type`.values should contain("ids")
    prop.`type`.values should not contain ("\"ids\"")
  }

  private def module(fixture: String): ModuleInfo =
    read[ParamInfo](loadFixture(fixture)).modules.head

  private def params(fixture: String): Map[String, ParameterInfo] =
    module(fixture).parameters.map(p => p.name -> p).toMap

  it should "read module-level keys" in {
    val cm = module("categorymembers")
    (cm.group, cm.generator, cm.readrights, cm.mustbeposted) shouldBe
      (Some("list"), true, true, false)
    (cm.source, cm.templatedparameters) shouldBe (Some("MediaWiki"), Nil)
    module("main").group shouldBe None
  }

  it should "read limits, defaults, deprecation and the all specifier" in {
    val ps = params("categorymembers")
    (ps("limit").min, ps("limit").max, ps("limit").highmax, ps("limit").default) shouldBe
      (Some(1L), Some(500L), Some(5000L), Some("10"))
    ps("limit").`type` shouldBe ParameterType.Named("limit")
    ps("namespace").allspecifier shouldBe Some("*")
    ps("startsortkey").deprecated shouldBe true
    ps("prop").`type` shouldBe
      ParameterType.OneOf(List("ids", "sortkey", "sortkeyprefix", "timestamp", "title", "type"))
  }

  it should "read submodules, internal and deprecated values, and sensitivity" in {
    val q = params("query")
    q("prop").submodules("revisions") shouldBe "query+revisions"
    q("generator").submoduleparamprefix shouldBe Some("g")
    q("prop").internalvalues should not be empty
    q("list").deprecatedvalues should not be empty
    val m = params("main")
    m("centralauthtoken").sensitive shouldBe true
    m("assertuser").subtypes shouldBe List("name", "temp")
  }

  it should "read token type, mustbeposted and templated parameters" in {
    val json =
      """{"paraminfo":{"helpformat":"none","modules":[{"name":"edit","classname":"X","path":"edit","prefix":"","group":"action","writerights":true,"mustbeposted":true,"dynamicparameters":true,"helpurls":[],"parameters":[{"index":1,"name":"token","type":"string","required":true,"sensitive":true,"multi":false,"tokentype":"csrf"}],"templatedparameters":[{"index":2,"name":"contentformat-{slot}","templatevars":{"slot":"slots"},"type":["text/x-wiki"],"required":false,"multi":false}]}]}}"""
    val edit = read[ParamInfo](json).modules.head
    (edit.mustbeposted, edit.writerights, edit.dynamicparameters, edit.source) shouldBe
      (true, true, true, None)
    edit.parameters.head.tokentype shouldBe Some("csrf")
    edit.templatedparameters.head.templatevars shouldBe Map("slot" -> "slots")
  }

  "ParameterType" should "keep non-string array elements as rendered JSON" in {
    read[ParameterType](loadFixture("type_mixed")).values shouldBe List("first", "2", "null")
  }
}
