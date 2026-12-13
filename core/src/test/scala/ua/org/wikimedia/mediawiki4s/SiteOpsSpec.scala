package ua.org.wikimedia.mediawiki4s

import java.util.concurrent.ExecutionException
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.testkit.*

class SiteOpsSpec extends AnyFlatSpec with Matchers:

  private given ExecutionContext = ExecutionContext.global

  private def siteinfo(reply: Reply): Step =
    Step.api(
      "action" -> "query",
      "meta" -> "siteinfo",
      "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions"
    )(reply)

  private val site = Reply.fixture("/siteinfo", "site")

  private def await[A](f: Future[A]): A = Await.result(f, 10.seconds)

  "site.info" should "be fetched once per Wiki" in {
    val backend = ScriptedBackend.sync(siteinfo(site))
    val wiki = Wiki(TestWiki.config, backend)
    wiki.site.info.general.sitename shouldBe "Example Wiki"
    wiki.site.info.general.sitename shouldBe "Example Wiki"
    // The recorded site is case-sensitive; alias "Image" is the file namespace, "Файл".
    wiki.site.titleCodec.normalize("image:example.jpg") shouldBe Right("Файл:example.jpg")
    backend.sent should have size 1
    (wiki.site eq wiki.site) shouldBe true
    (wiki.pages eq wiki.pages) shouldBe true
    backend.assertExhausted()
  }

  it should "not fetch when the Wiki is built, and fail inside F" in {
    val sync = ScriptedBackend.sync()
    Wiki(TestWiki.config, sync)
    sync.sent shouldBe empty

    val backend = ScriptedBackend.future()
    val wiki = Wiki(TestWiki.config, backend)
    backend.sent shouldBe empty
    // Calling `info` must not throw: the request past the end of the script fails the Future.
    val result = wiki.site.info
    val failure = intercept[ExecutionException](await(result))
    failure.getCause shouldBe a[ScriptMismatch]
    backend.sent should have size 1
  }

  it should "fetch again after a failed fetch" in {
    val backend = ScriptedBackend.sync(
      siteinfo(
        Reply.json(
          """{"errors":[{"code":"badvalue","text":"Unrecognized value.","module":"query"}]}"""
        )
      ),
      siteinfo(Reply.json("""{"batchcomplete":true,"query":{}}""")),
      siteinfo(site)
    )
    val wiki = Wiki(TestWiki.config, backend)
    intercept[ApiError](wiki.site.info).code shouldBe "badvalue"
    intercept[DecodeError](wiki.site.titleCodec)
    wiki.site.info.general.sitename shouldBe "Example Wiki"
    wiki.site.titleCodec.normalize("image:example.jpg") shouldBe Right("Файл:example.jpg")
    backend.sent should have size 3
    backend.assertExhausted()
  }

  it should "be fetched once on a Future" in {
    val backend = ScriptedBackend.future(siteinfo(site))
    val wiki = Wiki(TestWiki.config, backend)
    await(wiki.site.info).general.sitename shouldBe "Example Wiki"
    await(wiki.site.titleCodec).normalize("image:example.jpg") shouldBe Right("Файл:example.jpg")
    backend.sent should have size 1
    backend.assertExhausted()
  }

class SiteOpsCapabilitySpec extends AnyFlatSpec with Matchers:
  import modules.{ModuleGroup, ModuleMeta, ModuleUnavailable}

  private def meta(path: String) =
    ModuleMeta(
      path,
      path.split('+').last,
      "",
      ModuleGroup.Meta,
      "Example",
      false,
      false,
      false,
      false,
      false,
      false,
      None,
      Vector.empty
    )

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

  it should "keep the answers of two callers that ask at once" in {
    import scala.concurrent.{Await, ExecutionContext}
    import scala.concurrent.duration.*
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
