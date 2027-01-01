package ua.org.wikimedia.mediawiki4s.session

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}
import ua.org.wikimedia.mediawiki4s.testkit.TestSession
import ua.org.wikimedia.mediawiki4s.{DecodeError, LoginFailed, TestFixtures}
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiResponse}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi

class UserInfoSpec extends AnyFlatSpec with Matchers:

  private def response(json: String): ApiResponse =
    ApiResponse(ujson.read(json), Nil, None, batchComplete = true)

  private def fixture(name: String): UserInfo =
    UserInfo.decode(response(TestFixtures.loadFixture("session", name)))

  "UserInfo.decode" should "read identity, groups, rights and rate limits" in {
    val user = fixture("userinfo")
    user shouldBe UserInfo(
      Some(UserId(1)),
      UserTarget.Name(UserName("ExampleAdmin")),
      Set("*", "user", "sysop"),
      Set("read", "edit", "upload", "writeapi", "apihighlimits"),
      Map("edit" -> Map("user" -> RateLimit(90, 60)))
    )
    user.highLimits shouldBe true
    user.multiValueLimit shouldBe UserInfo.HighMultiValueLimit
    user.hasRight(UserRight.Upload) shouldBe true
    user.hasRight(UserRight.Delete) shouldBe false
    user.hasRight(UserRight.of("writeapi")) shouldBe true
    user.hasRight(UserRight.Other("centralauth-lock")) shouldBe false
    user.inGroup(UserGroup.Sysop) shouldBe true
    user.inGroup(UserGroup.Bot) shouldBe false
  }

  "UserRight" should "name a stock right by its wiki name and keep any other as it is" in {
    UserRight.Suppressrevision.wire shouldBe "suppressrevision"
    UserRight.of("noratelimit") shouldBe UserRight.Noratelimit
    UserRight.of("centralauth-lock") shouldBe UserRight.Other("centralauth-lock")
    UserGroup.of("interface-admin") shouldBe UserGroup.InterfaceAdmin
  }

  it should "decode the userinfo fixture to the test kit's user" in {
    fixture("userinfo") shouldBe TestSession.user
  }

  it should "mark an anonymous user" in {
    val user = fixture("userinfo_anon")
    (user.id, user.user, user.highLimits, user.rateLimits) shouldBe
      (None, UserTarget.Ip("192.0.2.1"), false, Map.empty)
    user.multiValueLimit shouldBe UserInfo.MultiValueLimit
  }

  it should "read the user as an address, a name or a temporary account by the wiki's flags" in {
    def user(json: String) = UserInfo.decode(response(s"""{"query":{"userinfo":$json}}""")).user
    user("""{"id":0,"name":"127.0.0.1","anon":true}""") shouldBe UserTarget.Ip("127.0.0.1")
    user("""{"id":1001,"name":"Example_User"}""") shouldBe UserTarget.Name(UserName("Example User"))
    user("""{"id":1002,"name":"~2026-12345-6","temp":true}""") shouldBe
      UserTarget.Temp(UserName("~2026-12345-6"))
  }

  it should "read the wiki's 0 as no id, and any other as the user's" in {
    UserInfo
      .decode(response("""{"query":{"userinfo":{"id":0,"name":"127.0.0.1","anon":true}}}"""))
      .id shouldBe None
    UserInfo
      .decode(response("""{"query":{"userinfo":{"id":1,"name":"ExampleUser"}}}"""))
      .id shouldBe Some(UserId(1))
  }

  it should "tolerate absent groups, rights and rate limits" in {
    val user = UserInfo.decode(response("""{"query":{"userinfo":{"id":2,"name":"ExampleUser"}}}"""))
    user shouldBe UserInfo(
      Some(UserId(2)),
      UserTarget.Name(UserName("ExampleUser")),
      Set.empty,
      Set.empty,
      Map.empty
    )
  }

  it should "read rate limits that are not an object as none" in {
    val user = UserInfo.decode(
      response("""{"query":{"userinfo":{"id":2,"name":"ExampleUser","ratelimits":[]}}}""")
    )
    user.rateLimits shouldBe Map.empty
  }

  it should "skip a rate limit without numeric hits and seconds and keep the others" in {
    val user = UserInfo.decode(
      response(
        """{"query":{"userinfo":{"id":2,"name":"ExampleUser","ratelimits":{"edit":{"user":{"hits":90,"seconds":60},"newbie":{"hits":8}},"move":{"user":{"hits":"x","seconds":60}}}}}}"""
      )
    )
    user.rateLimits.get("edit") shouldBe Some(Map("user" -> RateLimit(90, 60)))
    user.rateLimits.get("move").forall(_.isEmpty) shouldBe true
  }

  it should "fail without userinfo, an id or a name" in {
    for json <- Seq(
        """{"query":{}}""",
        """{"query":{"userinfo":{"name":"ExampleUser"}}}""",
        """{"query":{"userinfo":{"id":null,"name":"ExampleUser"}}}""",
        """{"query":{"userinfo":{"id":"x","name":"ExampleUser"}}}""",
        """{"query":{"userinfo":{"id":2}}}"""
      )
    do a[DecodeError] should be thrownBy UserInfo.decode(response(json))
  }

  "UserInfo.request" should "be a meta-only query" in {
    UserInfo.request shouldBe ApiRequest(
      "query",
      "meta" -> Multi(Seq("userinfo")),
      "uiprop" -> Multi(Seq("groups", "rights", "ratelimits"))
    )
  }

  "LoginFailed" should "say why" in {
    LoginFailed("Failed", Some("Incorrect password")).getMessage shouldBe
      "login failed: Failed: Incorrect password"
    LoginFailed("NeedToken", None).getMessage shouldBe "login failed: NeedToken"
  }
