package ua.org.wikimedia.mediawiki4s

import java.util.concurrent.ExecutionException
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.PageTitle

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
    val main: PageTitle = wiki.site.info.general.mainpage
    main shouldBe PageTitle("Main Page")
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
