package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.testkit.*

class ParamInfoSpec extends AnyFlatSpec with Matchers:

  private val cases = Seq(
    ("main", "main", "action"),
    ("paraminfo", "paraminfo", "modules"),
    ("query", "query", "list"),
    ("query+categorymembers", "categorymembers", "title")
  )

  "ParamInfo" should "fetch one module by path with helpformat=none" in {
    cases.foreach { (path, fixture, param) =>
      val backend = ScriptedBackend.sync(
        Step.api("action" -> "paraminfo", "modules" -> path, "helpformat" -> "none")(
          Reply.fixture("/paraminfo", fixture)
        )
      )
      val result = Wiki(TestWiki.config, backend).call(ParamInfo(path))
      result.helpformat shouldBe "none"
      result.modules should have size 1
      result.modules.head.parameters.map(_.name) should contain(param)
      backend.assertExhausted()
    }
  }

  it should "send several module paths as one multi-value" in {
    ParamInfoParams().modules("main", "query+revisions").toParams shouldBe
      Vector("modules" -> Multi(Seq("main", "query+revisions")))
  }

  it should "percent-encode the plus of a submodule path" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "paraminfo",
        "modules" -> "query+categorymembers",
        "helpformat" -> "none"
      )(Reply.fixture("/paraminfo", "categorymembers"))
    )
    Wiki(TestWiki.config, backend).call(ParamInfo("query+categorymembers"))
    backend.sent.head.uri should include("modules=query%2Bcategorymembers")
  }

  it should "send a chosen helpformat" in {
    ParamInfoParams().modules("main").helpformat(ParamInfoParams.Helpformat.Raw).toParams shouldBe
      Vector("modules" -> Multi(Seq("main")), "helpformat" -> ParamValue.Single("raw"))
  }
