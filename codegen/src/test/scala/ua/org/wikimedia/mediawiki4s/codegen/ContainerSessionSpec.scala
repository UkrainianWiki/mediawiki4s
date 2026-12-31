package ua.org.wikimedia.mediawiki4s.codegen

import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.{ResponseStub, StubBody, SyncBackendStub}
import sttp.client4.{GenericRequest, Response, StringBody, SyncBackend, UriContext}
import sttp.model.{Header, StatusCode}

import TestModules.{action, listModule, param}

/** The container session and `snapshot-groups` against a stub wiki: the login, the cookies, the
  * token, the raw errors read as names, and the command's refusals before any request.
  */
class ContainerSessionSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val temp = TempDirs()
  override def afterAll(): Unit = temp.deleteAll()

  private val endpoint = uri"http://localhost:8090/api.php"
  private val User = "ExampleAdmin"
  private val Password = "not-a-real-password"
  private val Token = "token+\\"

  private def decode(s: String) = URLDecoder.decode(s, StandardCharsets.UTF_8)

  private def form(request: GenericRequest[?, ?]): Map[String, String] =
    request.body match
      case StringBody(body, _, _) =>
        body
          .split('&')
          .filter(_.nonEmpty)
          .map { pair =>
            pair.split("=", 2) match
              case Array(key, value) => decode(key) -> decode(value)
              case parts             => decode(parts.mkString) -> ""
          }
          .toMap
      case _ => Map.empty

  private def json(value: ujson.Value): Response[StubBody] =
    ResponseStub.adjust(ujson.write(value), StatusCode.Ok)

  private final class FakeWiki(
      status: String = "PASS",
      generator: String = "MediaWiki 1.47.1",
      userIds: Iterator[Int] = Iterator.continually(1),
      error: ujson.Value = ujson.Obj(),
      probeStatus: StatusCode = StatusCode.Ok,
      probeBody: Option[String] = None
  ):
    val requests: ArrayBuffer[Map[String, String]] = ArrayBuffer.empty
    val cookieHeaders: ArrayBuffer[Option[String]] = ArrayBuffer.empty
    def actions: Vector[String] = requests.toVector.flatMap(_.get("action"))

    val backend: SyncBackend = SyncBackendStub.whenRequestMatchesPartial { case request =>
      val f = form(request)
      requests += f
      cookieHeaders += request.header("Cookie")
      (f.get("action"), f.get("meta")) match
        case (Some("query"), Some("tokens")) =>
          json(
            ujson.Obj("query" -> ujson.Obj("tokens" -> ujson.Obj(s"${f("type")}token" -> Token)))
          )
        case (Some("clientlogin"), _) =>
          ResponseStub.adjust(
            ujson.write(ujson.Obj("clientlogin" -> ujson.Obj("status" -> status))),
            StatusCode.Ok,
            Seq(Header("Set-Cookie", "examplewiki_session=s1; path=/"))
          )
        case (Some("query"), Some("userinfo")) =>
          json(ujson.Obj("query" -> ujson.Obj("userinfo" -> ujson.Obj("id" -> userIds.next()))))
        case (Some("query"), Some("siteinfo")) =>
          json(ujson.Obj("query" -> ujson.Obj("general" -> ujson.Obj("generator" -> generator))))
        case _ =>
          ResponseStub.adjust(probeBody.getOrElse(ujson.write(error)), probeStatus)
    }

  private def session(wiki: FakeWiki) = ContainerSession(endpoint, "agent", wiki.backend)

  "ContainerSession.login" should "log in through clientlogin with a login token" in {
    val wiki = FakeWiki()
    session(wiki).login(User, Password)
    val login = wiki.requests.find(_.get("action").contains("clientlogin")).getOrElse(fail())
    (login("username"), login("password"), login("logintoken")) shouldBe (User, Password, Token)
    login.get("loginreturnurl") shouldBe defined
    login("errorformat") shouldBe "raw"
  }

  it should "fail naming the status, and neither the account nor the password" in {
    val thrown = the[CrawlError] thrownBy session(FakeWiki(status = "FAIL")).login(User, Password)
    thrown.getMessage should include("FAIL")
    thrown.getMessage should (not include User and not include Password)
  }

  it should "send the session's cookie back" in {
    val wiki = FakeWiki()
    val s = session(wiki)
    s.login(User, Password)
    s.loggedIn shouldBe true
    wiki.cookieHeaders.last.getOrElse("") should include("examplewiki_session=s1")
  }

  "ContainerSession.send" should "read a list of names and plain names from a raw error" in {
    val list = FakeWiki(error =
      ujson.read(
        """{"errors":[{"code":"invalidparammix","key":"apierror-invalidparammix","params":""" +
          """[{"list":["<var>xxa</var>","<var>xxb</var>"],"type":"text"},2]}]}"""
      )
    )
    session(list).send(listModule("example"), Map("xxa" -> "1")) shouldBe Some(
      ProbeError(
        "invalidparammix",
        "apierror-invalidparammix",
        Vector(Vector("xxa", "xxb"), Vector())
      )
    )
    val plain = FakeWiki(error =
      ujson.read(
        """{"errors":[{"code":"invalidparammix","key":"apierror-invalidparammix-cannotusewith",""" +
          """"params":["rvexpandtemplates",{"plaintext":"rvslots"}]}]}"""
      )
    )
    session(plain).send(listModule("example"), Map.empty) shouldBe Some(
      ProbeError(
        "invalidparammix",
        "apierror-invalidparammix-cannotusewith",
        Vector(Vector("rvexpandtemplates"), Vector("rvslots"))
      )
    )
  }

  it should "read the error of an answer of another status than 200" in {
    val wiki = FakeWiki(
      probeStatus = StatusCode.BadRequest,
      error =
        ujson.read("""{"errors":[{"code":"badvalue","key":"apierror-badvalue","params":[]}]}""")
    )
    session(wiki).send(listModule("example"), Map.empty) shouldBe
      Some(ProbeError("badvalue", "apierror-badvalue", Vector.empty))
  }

  it should "give an answer of another status without errors as an error of that status" in {
    val wiki = FakeWiki(probeStatus = StatusCode.BadRequest, probeBody = Some("bad report"))
    session(wiki).send(listModule("example"), Map.empty) shouldBe
      Some(ProbeError("http-400", "", Vector.empty))
  }

  it should "take an answer of 200 in a feed's own format as no error" in {
    val wiki = FakeWiki(probeBody = Some("<?xml version=\"1.0\"?><rss/>"))
    val feed = listModule("example", param(0, "feedformat", "enum", Vector("rss", "atom")))
    session(wiki).send(feed, Map.empty) shouldBe None
  }

  it should "give another module's answer of 200 that is not JSON as an error" in {
    val wiki = FakeWiki(probeBody = Some("<mediawiki/>"))
    session(wiki).send(listModule("example"), Map.empty) shouldBe
      Some(ProbeError("not-json", "", Vector.empty))
  }

  it should "be none for an answer without errors" in {
    session(FakeWiki()).send(listModule("example"), Map.empty) shouldBe None
  }

  it should "send a list module through action=query with its token" in {
    val wiki = FakeWiki()
    val module =
      listModule("example", param(0, "a"), param(1, "token").copy(tokenType = Some("csrf")))
    session(wiki).send(module, Map("xxa" -> "1"))
    val sent = wiki.requests.last
    (sent("action"), sent("list"), sent("xxa"), sent("xxtoken")) shouldBe (
      "query",
      "example",
      "1",
      Token
    )
  }

  it should "send no session token for a token that is no session's, as watchlist's" in {
    val wiki = FakeWiki()
    session(wiki).send(listModule("example", param(0, "token")), Map.empty)
    wiki.requests.last.contains("xxtoken") shouldBe false
  }

  it should "send a csrf token for a required token without a type, as checktoken's" in {
    val wiki = FakeWiki()
    session(wiki).send(action("checktoken", param(0, "token").copy(required = true)), Map.empty)
    wiki.requests.last.get("token") shouldBe Some(Token)
  }

  it should "send a token under the module's prefix, as clientlogin's logintoken" in {
    val wiki = FakeWiki()
    val module = action("clientlogin", param(0, "token").copy(tokenType = Some("login")))
      .copy(prefix = "login")
    session(wiki).send(module, Map.empty)
    val sent = wiki.requests.last
    (sent.get("logintoken"), sent.contains("token")) shouldBe (Some(Token), false)
  }

  private val Admin = Map(
    "MEDIAWIKI4S_CONTAINER" -> "1",
    "MEDIAWIKI4S_CONTAINER_ADMIN_USER" -> User,
    "MEDIAWIKI4S_CONTAINER_ADMIN_PASSWORD" -> Password
  )

  /** A repository root with the golden sample set as `snapshots/sample/`, of `source`. */
  private def root(source: String = "stock-container"): Path =
    val golden = Path.of(getClass.getResource("/golden/snapshots/sample/set.json").toURI).getParent
    val dir = temp.create("groups-root")
    val set = dir.resolve("snapshots").resolve("sample")
    Using.resource(Files.walk(golden)) { paths =>
      paths.iterator.asScala.foreach { p =>
        val target = set.resolve(golden.relativize(p).toString)
        if Files.isDirectory(p) then Files.createDirectories(target) else Files.copy(p, target)
      }
    }
    val config = ujson.read(Files.readString(set.resolve("set.json")))
    config("source") = source
    config("mediawiki") = "1.47"
    Files.writeString(set.resolve("set.json"), ujson.write(config))
    dir

  private def record(
      wiki: FakeWiki,
      env: Map[String, String] = Admin,
      at: Path = root(),
      address: Option[String] = None
  ): String =
    Main.snapshotGroups(at, "sample", address, env, wiki.backend)

  "snapshotGroups" should "refuse, before any request, what is not the local container" in {
    val wiki = FakeWiki()
    (the[CrawlError] thrownBy record(wiki, env = Admin - "MEDIAWIKI4S_CONTAINER")).getMessage should
      include("MEDIAWIKI4S_CONTAINER=1")
    (the[CrawlError] thrownBy record(
      wiki,
      address = Some("https://example.org/w/api.php")
    )).getMessage should include("loopback")
    (the[CrawlError] thrownBy record(wiki, at = root("hand-made"))).getMessage should
      include("stock-container")
    for name <- Seq("MEDIAWIKI4S_CONTAINER_ADMIN_USER", "MEDIAWIKI4S_CONTAINER_ADMIN_PASSWORD") do
      (the[CrawlError] thrownBy record(wiki, env = Admin - name)).getMessage should include(name)
    wiki.requests shouldBe empty
  }

  it should "refuse a wiki of another version after siteinfo" in {
    val wiki = FakeWiki(generator = "MediaWiki 1.43.0")
    val thrown = the[CrawlError] thrownBy record(wiki)
    thrown.getMessage should (include("1.47") and include("1.43.0"))
    wiki.requests.map(_.get("meta")) shouldBe Vector(Some("siteinfo"))
  }

  it should "log in again when a module ended the session" in {
    val wiki = FakeWiki(userIds = Iterator(0) ++ Iterator.continually(1))
    record(wiki)
    wiki.actions.count(_ == "clientlogin") shouldBe 2
  }

  it should "write groups.json and leave the recorded files as they were" in {
    val at = root()
    val set = at.resolve("snapshots").resolve("sample")
    def files = Using.resource(Files.walk(set)) { paths =>
      paths.iterator.asScala
        .filter(Files.isRegularFile(_))
        .filterNot(_.getFileName.toString == Groups.FileName)
        .map(p => set.relativize(p).toString -> Files.readString(p))
        .toMap
    }
    val before = files
    record(FakeWiki(), at = at)
    files shouldBe before
    val written = Groups.read(set).getOrElse(fail("no groups.json"))
    written.mediawiki shouldBe "1.47.1"
    written.modules.map(_.path) should (contain("query+samples") and not contain "main")
  }
