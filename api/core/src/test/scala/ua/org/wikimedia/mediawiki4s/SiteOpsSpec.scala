package ua.org.wikimedia.mediawiki4s

import java.util.concurrent.ExecutionException
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.{PageTitle, SiteInfo}
import ua.org.wikimedia.mediawiki4s.user.{TemporaryNames, UserName}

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

  private val temporaryNames = Step.api(
    "action" -> "query",
    "meta" -> "siteinfo",
    "siprop" -> "autocreatetempuser"
  )

  "site.temporaryNames" should "be the wiki's own patterns, asked once" in {
    val answer =
      """{"query":{"autocreatetempuser":{"enabled":true,"matchPatterns":["~2$1","*$1"]}}}"""
    val backend = ScriptedBackend.sync(temporaryNames(Reply.json(answer)))
    val wiki = Wiki(TestWiki.config, backend)
    wiki.site.temporaryNames shouldBe TemporaryNames(Vector("~2$1", "*$1"))
    wiki.site.temporaryNames.matches(UserName("~2025-1")) shouldBe true
    backend.assertExhausted()
  }

  it should "be none for a wiki without such accounts, and for one that does not know them" in {
    for answer <- Vector(
        """{"query":{"autocreatetempuser":{"enabled":false}}}""",
        """{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues",
          |"text":"Unrecognized value for parameter siprop","module":"query+siteinfo"}]}""".stripMargin
      )
    do
      val backend = ScriptedBackend.sync(temporaryNames(Reply.json(answer)))
      Wiki(TestWiki.config, backend).site.temporaryNames shouldBe TemporaryNames.None
  }

  it should "be read as MediaWiki 1.41 and 1.42 give them, one or several" in {
    for (written, patterns) <- Vector(
        "\"~$1\"" -> Vector("~$1"),
        "[\"~2$1\",\"*$1\"]" -> Vector("~2$1", "*$1")
      )
    do
      val answer = s"""{"query":{"autocreatetempuser":{"enabled":true,"genPattern":"~$$1",
        |"matchPattern":$written}}}""".stripMargin
      val backend = ScriptedBackend.sync(temporaryNames(Reply.json(answer)))
      Wiki(TestWiki.config, backend).site.temporaryNames shouldBe TemporaryNames(patterns)
  }

  it should "ask again after a failed answer" in {
    val broken = """{"query":{"autocreatetempuser":{"enabled":true,"matchPatterns":{"a":1}}}}"""
    val good = """{"query":{"autocreatetempuser":{"enabled":true,"matchPatterns":["~2$1"]}}}"""
    val backend = ScriptedBackend.sync(
      temporaryNames(Reply.json(broken)),
      temporaryNames(Reply.json(good))
    )
    val wiki = Wiki(TestWiki.config, backend)
    a[DecodeError] should be thrownBy wiki.site.temporaryNames
    wiki.site.temporaryNames shouldBe TemporaryNames(Vector("~2$1"))
  }

  "site.linkRules" should "be asked once per Wiki, again after a failed answer" in {
    val linkRules =
      Step.api("action" -> "query", "meta" -> "siteinfo", "siprop" -> "general|interwikimap")
    val backend = ScriptedBackend.sync(
      linkRules(Reply.json("""{"query":{"general":1}}""")),
      linkRules(Reply.json("""{"query":{"general":{"linktrail":"/^([a-z]+)(.*)$/sD"}}}"""))
    )
    val wiki = Wiki(TestWiki.config, backend)
    a[DecodeError] should be thrownBy wiki.site.linkRules
    wiki.site.linkRules.trailOf("s and") shouldBe 1
    wiki.site.linkRules.trailOf("1") shouldBe 0
    backend.sent should have size 2
    backend.assertExhausted()
  }

  "site.specialPages" should "be asked once per Wiki, again after a failed answer" in {
    val specialPages =
      Step.api("action" -> "query", "meta" -> "siteinfo", "siprop" -> "general|specialpagealiases")
    val backend = ScriptedBackend.sync(
      specialPages(Reply.json("""{"query":{"general":1}}""")),
      specialPages(Reply.json("""{"query":{"general":{"lang":"uk"},"specialpagealiases":[
        |{"realname":"Version","aliases":["Версія","Version"]}]}}""".stripMargin))
    )
    val wiki = Wiki(TestWiki.config, backend)
    a[DecodeError] should be thrownBy wiki.site.specialPages
    wiki.site.specialPages.local("Version").value shouldBe "Версія"
    wiki.site.specialPages.language shouldBe "uk"
    backend.sent should have size 2
    backend.assertExhausted()
  }

  "site.numbers" should "be asked at each call" in {
    val asked = Step.api(
      "action" -> "query",
      "meta" -> "siteinfo",
      "siprop" -> "statistics|usergroups",
      "sinumberingroup" -> ""
    )
    def answer(pages: Int) = Reply.json(s"""{"query":{"statistics":{"pages":$pages,"articles":2,
      |"edits":30,"images":4,"users":5,"activeusers":6,"admins":7,"jobs":0},"usergroups":[
      |{"name":"*","rights":[]},{"name":"sysop","rights":[],"number":7},
      |{"name":"bot","rights":[],"number":0}]}}""".stripMargin)
    val backend = ScriptedBackend.sync(
      asked(answer(10)),
      asked(answer(11)),
      asked(Reply.json("""{"query":{"statistics":{"pages":1},"usergroups":[]}}"""))
    )
    val wiki = Wiki(TestWiki.config, backend)
    val groups = Map("sysop" -> 7L, "bot" -> 0L)
    wiki.site.numbers shouldBe SiteInfo.Numbers(10, 2, 30, 4, 5, 6, 7, groups)
    wiki.site.numbers.pages shouldBe 11
    a[DecodeError] should be thrownBy wiki.site.numbers
    backend.assertExhausted()
  }

  "site.fileRules" should "be asked once per Wiki, again after a failed answer" in {
    val fileRules = Step.api(
      "action" -> "query",
      "meta" -> "filerepoinfo|siteinfo",
      "siprop" -> "general|defaultoptions"
    )
    val backend = ScriptedBackend.sync(
      fileRules(Reply.json("""{"query":{"repos":1}}""")),
      fileRules(Reply.json("""{"query":{"repos":[],"general":{"thumblimits":[100]},
        |"defaultoptions":{"thumbsize":0}}}""".stripMargin))
    )
    val wiki = Wiki(TestWiki.config, backend)
    a[DecodeError] should be thrownBy wiki.site.fileRules
    wiki.site.fileRules.defaultWidth shouldBe 100
    wiki.site.fileRules.defaultWidth shouldBe 100
    backend.sent should have size 2
    backend.assertExhausted()
  }

  private val markupWords = Step.api(
    "action" -> "query",
    "meta" -> "siteinfo",
    "siprop" -> "extensiontags|functionhooks|variables|protocols|magicwords|doubleunderscores"
  )

  "site.markupWords" should "be asked once per Wiki, again after a failed answer" in {
    val broken = """{"query":{"extensiontags":1}}"""
    val good = """{"query":{"extensiontags":["<ref>"]}}"""
    val backend = ScriptedBackend.sync(
      markupWords(Reply.json(broken)),
      markupWords(Reply.json(good))
    )
    val wiki = Wiki(TestWiki.config, backend)
    a[DecodeError] should be thrownBy wiki.site.markupWords
    wiki.site.markupWords.extensionTags shouldBe Set("ref")
    wiki.site.markupWords.extensionTags shouldBe Set("ref")
    backend.sent should have size 2
    backend.assertExhausted()
  }

  "A site" should "not fetch when the Wiki is built, and fail inside F" in {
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
