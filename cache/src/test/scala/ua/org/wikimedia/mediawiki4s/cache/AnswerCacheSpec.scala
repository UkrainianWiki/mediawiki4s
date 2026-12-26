package ua.org.wikimedia.mediawiki4s.cache

import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki}

class AnswerCacheSpec extends AnyFlatSpec with Matchers:
  import AnswerCacheSpec.*

  private final class Fixture(val folder: Path, maxAge: Option[FiniteDuration] = Some(1.day)):
    val clock: AtomicReference[Instant] = AtomicReference(Start)
    def pass(time: FiniteDuration): Unit =
      clock.updateAndGet(_.plusMillis(time.toMillis)): Unit
    val answers: AnswerCache = AnswerCache(folder, maxAge, () => clock.get)

    /** What `use` gives with a new wiki, which sends exactly `steps`. */
    def wiki[A](steps: Step*)(use: Wiki[Identity] => A): A =
      val backend = ScriptedBackend.sync(steps*)
      val result = use(Wiki(TestWiki.config, answers.over(JsonAnswers(backend))))
      backend.assertExhausted()
      result

  private def fixture[A](test: Fixture => A): A = TemporaryFolder.use(of => test(Fixture(of)))

  "A read" should "be sent once, and answered the same" in fixture { of =>
    val first = of.wiki(Step.api(Info*)(json("Приклад")))(_.request(siteInfo).body)
    first("query")("name").str shouldBe "Приклад"
    of.wiki()(_.request(siteInfo).body) shouldBe first
  }

  it should "be the same in whatever order its parameters are" in fixture { of =>
    of.wiki(Step.api(Info*)(json("a")))(_.request(siteInfo)): Unit
    of.wiki()(_.request(request(Info.drop(1).reverse*))): Unit
  }

  it should "be sent again when anything of it differs" in fixture { of =>
    of.wiki(Step.api(Info*)(json("a")))(_.request(siteInfo)): Unit
    val other = Info :+ ("uselang" -> "uk")
    val b = of.wiki(Step.api(other*)(json("b")))(_.request(request(other.drop(1)*)).body)
    b("query")("name").str shouldBe "b"
  }

  it should "be sent once also as a POST, and not be taken for another" in fixture { of =>
    def posted(title: String) = request("titles" -> title).copy(post = true)
    def step(title: String) = Step.api("action" -> "query", "titles" -> title)(json(title))
    of.wiki(step("A&b=c"), step("A"))(wiki =>
      Vector("A&b=c", "A", "A&b=c").map(title =>
        wiki.request(posted(title)).body("query")("name").str
      )
    ) shouldBe Vector("A&b=c", "A", "A&b=c")
  }

  it should "be sent again once its answer is too old" in fixture { of =>
    of.wiki(Step.api(Info*)(json("a")))(_.request(siteInfo)): Unit
    of.pass(1.day - 1.milli)
    of.wiki()(_.request(siteInfo)): Unit
    of.pass(1.milli)
    of.wiki(Step.api(Info*)(json("b")))(_.request(siteInfo)): Unit
    of.wiki()(_.request(siteInfo).body("query")("name").str) shouldBe "b"
  }

  it should "be answered for good without an age" in TemporaryFolder.use { folder =>
    val of = Fixture(folder, None)
    of.wiki(Step.api(Info*)(json("a")))(_.request(siteInfo)): Unit
    of.pass(1000.days)
    of.wiki()(_.request(siteInfo)): Unit
  }

  it should "be sent again when the kept file is damaged" in TemporaryFolder.use { folder =>
    val of = Fixture(folder)
    of.wiki(Step.api(Info*)(json("a")))(_.request(siteInfo)): Unit
    val file = TemporaryFolder.files(folder).head
    Files.write(file, Files.readAllBytes(file).dropRight(9)): Unit
    of.wiki(Step.api(Info*)(json("b")))(_.request(siteInfo)): Unit
  }

  it should "be answered also when nothing can be kept" in TemporaryFolder.use { folder =>
    val noFolder = Files.createFile(folder.resolve("a-file"))
    val of = Fixture(noFolder)
    of.wiki(Step.api(Info*)(json("a")), Step.api(Info*)(json("b"))) { wiki =>
      wiki.request(siteInfo): Unit
      wiki.request(siteInfo).body("query")("name").str
    } shouldBe "b"
  }

  it should "leave files that only their owner reads, under names that tell nothing" in
    TemporaryFolder.use { folder =>
      Fixture(folder).wiki(Step.api(Info*)(json("a")))(_.request(siteInfo)): Unit
      val files = TemporaryFolder.files(folder)
      files
        .map(_.getFileName.toString)
        .foreach(_ should fullyMatch regex "[0-9a-f]{64}\\.answer\\.gz")
      files.map(file => PosixFilePermissions.toString(Files.getPosixFilePermissions(file))) shouldBe
        Vector("rw-------")
    }

  "An error" should "not be kept" in fixture { of =>
    val error = Reply.status(
      200,
      """{"errors":[{"code":"internal","text":"No"}]}""",
      Seq("MediaWiki-API-Error" -> "internal")
    )
    intercept[ApiError](of.wiki(Step.api(Info*)(error))(_.request(siteInfo))): Unit
    of.wiki(Step.api(Info*)(json("a")))(_.request(siteInfo)): Unit
  }

  it should "not be kept without its header, nor a cut answer, but asked again" in fixture { of =>
    val error = """{"errors":[{"code":"readonly","text":"No"}]}"""
    for body <- Vector(error, """{"query":""") do
      of.wiki(Step.api(Info*)(Reply.json(body)), Step.api(Info*)(Reply.json("""{"query":{}}""")))(
        _.request(siteInfo)
      ): Unit
      TemporaryFolder.files(of.folder).foreach(Files.delete)
  }

  "What the wiki does not call JSON" should "not be kept" in fixture { of =>
    val page = Reply.status(200, "{}", Seq("Content-Type" -> "text/html"))
    of.wiki(Step.api(Info*)(page))(_.request(siteInfo)): Unit
    of.wiki(Step.api(Info*)(json("a")))(_.request(siteInfo)): Unit
  }

  "A session" should "be kept nowhere, and its reads apart from everybody else's" in
    TemporaryFolder.use { folder =>
      val of = Fixture(folder)
      def session(name: String) =
        of.wiki(TestSession.login() :+ Step.user(Info*)(json(name))*) { wiki =>
          wiki.session.login(TestSession.credentials): Unit
          wiki.request(siteInfo).body("query")("name").str
        }
      session("the account's") shouldBe "the account's"
      TemporaryFolder.files(folder) should have size 1
      // Another run logs in anew and is then answered.
      of.wiki(TestSession.login()*) { wiki =>
        wiki.session.login(TestSession.credentials): Unit
        wiki.request(siteInfo).body("query")("name").str
      } shouldBe "the account's"
      of.wiki(Step.api(Info*)(json("anybody's")))(
        _.request(siteInfo).body("query")("name").str
      ) shouldBe "anybody's"
    }

  it should "not come back from a kept answer" in fixture { of =>
    val withCookie = Reply.status(200, """{"query":{}}""", Seq("Set-Cookie" -> "a=b"))
    of.wiki(Step.api(Info*)(withCookie))(_.request(siteInfo)): Unit
    val backend = ScriptedBackend.sync(Step.api("action" -> "query")(json("b")))
    val wiki = Wiki(TestWiki.config, of.answers.over(JsonAnswers(backend)))
    wiki.request(siteInfo): Unit
    wiki.request(request()): Unit
    backend.sent.map(_.headers.get("cookie")) shouldBe Vector(None)
  }

  "What tells of the session" should "be asked each time" in fixture { of =>
    for meta <- Vector("userinfo", "siteinfo|userinfo") do
      val params = Vector("action" -> "query", "meta" -> meta)
      val step = Step.api(params*)(json("a"))
      of.wiki(step, step) { wiki =>
        wiki.request(request("meta" -> meta)): Unit
        wiki.request(request("meta" -> meta)): Unit
      }
  }

  private def sent(params: (String, String)*) =
    basicRequest.get(uri"https://example.org/w/api.php?${params.toMap}")

  "A request" should "not be kept when it asks for a secret or bears one, or for what is random" in {
    val plain = Vector("action" -> "query", "meta" -> "siteinfo")
    AskedRead.of(sent(plain*)) should not be empty
    for refused <- Vector(
        Vector("action" -> "query", "meta" -> "siteinfo|tokens"),
        Vector("action" -> "query", "meta" -> "\u001fsiteinfo\u001ftokens"),
        Vector("action" -> "centralauthtoken"),
        Vector("action" -> "query", "generator" -> "random"),
        plain :+ ("lgpassword" -> "x"),
        plain :+ ("centralauthtoken" -> "x")
      )
    do AskedRead.of(sent(refused*)) shouldBe None
  }

  it should "not be kept when it does not tell whose it is" in {
    val asserted = Vector("action" -> "query", "assert" -> "user")
    val named = asserted :+ ("assertuser" -> "ExampleUser")
    AskedRead.of(sent(asserted*)) shouldBe None
    AskedRead.of(sent(named*)) should not be empty
    AskedRead.of(sent("action" -> "query").header("Authorization", "Bearer x")) shouldBe None
    AskedRead.of(sent(named*).header("Authorization", "Bearer x")) should not be empty
  }

  it should "be the same whatever lag it bears" in {
    def key(params: (String, String)*) = AskedRead.of(sent(params*)).map(_.key.toVector)
    key("action" -> "query", "maxlag" -> "5") shouldBe key("action" -> "query")
    key("action" -> "query", "uselang" -> "uk") should not be key("action" -> "query")
  }

  "A write" should "be sent each time" in fixture { of =>
    val purge = ApiRequest("purge", "titles" -> ParamValue.Single("A")).copy(write = true)
    val step = Step.api("action" -> "purge", "titles" -> "A")(json("a"))
    val backend = ScriptedBackend.sync(step, step)
    val config = TestWiki.config.copy(anonymousWrites = true, writeInterval = Duration.Zero)
    val wiki = Wiki(config, of.answers.over(JsonAnswers(backend)))
    wiki.request(purge): Unit
    wiki.request(purge): Unit
    backend.assertExhausted()
  }

  "A timed read" should "tell when the oldest answer it was given was asked for" in fixture { of =>
    val other = Vector("action" -> "query", "meta" -> "allmessages")
    def age(read: => Any): Option[Instant] =
      val (_, oldest) = of.answers.timed(read)
      oldest
    of.wiki(Step.api(Info*)(json("a")))(wiki => age(wiki.request(siteInfo))) shouldBe None
    of.pass(1.hour)
    of.wiki(Step.api(other*)(json("b")))(_.request(request(other.drop(1)*))): Unit
    of.pass(1.hour)
    of.wiki() { wiki =>
      def newer = wiki.request(request(other.drop(1)*))
      def both() =
        newer: Unit
        wiki.request(siteInfo): Unit
      age(both()) shouldBe Some(Start)
      val (inner, outer) = of.answers.timed {
        wiki.request(siteInfo): Unit
        age(newer)
      }
      (inner, outer) shouldBe (Some(Start.plusSeconds(3600)), Some(Start))
      age(()) shouldBe None
      age(of.answers.untimed(both())) shouldBe None
    }
  }

object AnswerCacheSpec:
  private val Start = Instant.parse("2026-01-01T00:00:00Z")
  private val Info = Vector("action" -> "query", "meta" -> "siteinfo", "siprop" -> "namespaces")

  private def json(name: String): Reply =
    Reply.status(200, ujson.write(ujson.Obj("query" -> ujson.Obj("name" -> name))))

  private def request(params: (String, String)*): ApiRequest =
    ApiRequest("query", params.map((name, value) => name -> ParamValue.Single(value))*)

  private def siteInfo: ApiRequest = request(Info.drop(1)*)
