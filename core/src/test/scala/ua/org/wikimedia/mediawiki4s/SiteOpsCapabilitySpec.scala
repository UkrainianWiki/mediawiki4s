package ua.org.wikimedia.mediawiki4s

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.{Await, ExecutionContext}
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.modules.{ModuleMetaTesting, ModuleUnavailable}
import ua.org.wikimedia.mediawiki4s.testkit.*

class SiteOpsCapabilitySpec extends AnyFlatSpec with Matchers:
  private def meta(path: String) = ModuleMetaTesting.meta(path)

  private def info(paths: String*): Reply =
    val modules = paths.map(p => s"""{"name":"x","classname":"X","path":"$p","prefix":""}""")
    Reply.json(
      s"""{"paraminfo":{"helpformat":"none","modules":[${modules.mkString(",")}]}}"""
    )

  private def ask(paths: String*)(reply: Reply) =
    Step.api("action" -> "paraminfo", "modules" -> paths.mkString("|"), "helpformat" -> "none")(
      reply
    )

  private val infoMeta = meta("query+info")
  private val wbMeta = meta("wbgetentities")

  "missingModules" should "ask paraminfo once and remember the answers" in {
    val backend = ScriptedBackend.sync(ask("query+info", "wbgetentities")(info("query+info")))
    val wiki = Wiki(TestWiki.config, backend)
    wiki.site.missingModules(Seq(infoMeta, wbMeta)).map(_.path) shouldBe Vector("wbgetentities")
    wiki.site.missingModules(Seq(infoMeta, wbMeta)).map(_.path) shouldBe Vector("wbgetentities")
    backend.assertExhausted()
  }

  it should "ask in batches of the multi-value limit" in {
    val paths = (1 to 51).map(i => s"query+m$i")
    val backend = ScriptedBackend.sync(
      ask(paths.take(50)*)(info(paths.take(50)*)),
      ask(paths.drop(50)*)(info(paths.drop(50)*))
    )
    val wiki = Wiki(TestWiki.config, backend)
    wiki.site.missingModules(paths.map(meta)) shouldBe empty
    backend.sent should have size 2
    backend.assertExhausted()
  }

  it should "add the answers of two successive callers on Future, none lost" in {
    given ExecutionContext = ExecutionContext.global
    val backend = ScriptedBackend.future(
      ask("query+info")(info("query+info")),
      ask("wbgetentities")(info())
    )
    val wiki = Wiki(TestWiki.config, backend)
    val both = for
      a <- wiki.site.missingModules(Seq(infoMeta))
      b <- wiki.site.missingModules(Seq(wbMeta))
      again <- wiki.site.missingModules(Seq(infoMeta, wbMeta))
    yield (a, b, again)
    val (a, b, again) = Await.result(both, 10.seconds)
    (a.map(_.path), b.map(_.path), again.map(_.path)) shouldBe
      (Vector.empty, Vector("wbgetentities"), Vector("wbgetentities"))
    backend.sent should have size 2
    backend.assertExhausted()
  }

  it should "keep nothing of a failed paraminfo batch and ask again" in {
    val backend = ScriptedBackend.sync(
      ask("query+info")(Reply.json("""{"errors":[{"code":"internal_api_error","text":"x"}]}""")),
      ask("query+info")(info("query+info"))
    )
    val wiki = Wiki(TestWiki.config, backend)
    an[ApiError] should be thrownBy wiki.site.missingModules(Seq(infoMeta))
    wiki.site.missingModules(Seq(infoMeta)) shouldBe empty
    backend.assertExhausted()
  }

  "require" should "pass for an available module and fail with ModuleUnavailable" in {
    val backend = ScriptedBackend.sync(ask("query+info", "wbgetentities")(info("query+info")))
    val wiki = Wiki(TestWiki.config, backend)
    wiki.site.missingModules(Seq(infoMeta, wbMeta))
    wiki.site.require(infoMeta)
    the[ModuleUnavailable] thrownBy wiki.site.require(infoMeta, wbMeta) shouldBe
      ModuleUnavailable("wbgetentities")
    backend.sent should have size 1
    backend.assertExhausted()
  }
