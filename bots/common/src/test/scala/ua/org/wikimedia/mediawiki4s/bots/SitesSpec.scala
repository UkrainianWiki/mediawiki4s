package ua.org.wikimedia.mediawiki4s.bots

import ua.org.wikimedia.mediawiki4s.LoginFailed
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime

import scala.concurrent.duration.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.session.{UserInfo, UserRight}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}
import ua.org.wikimedia.mediawiki4s.testkit.{
  Reply,
  ScriptedBackend,
  Step,
  TestSession,
  TestWiki,
  VirtualTime
}

class SitesSpec extends AnyFlatSpec with Matchers:

  private val config = TestWiki.config
  private val site = Site("local", config.endpoint)
  private given ApiRuntime[Identity] = VirtualTime[Identity]

  private def open(user: UserInfo, writers: Int, logins: Int): OpenSite =
    val backend = ScriptedBackend.sync(Seq.fill(logins)(TestSession.login(user)).flatten*)
    val opened = Sites.open(site, TestSession.credentials, config, backend, writers)
    backend.assertExhausted()
    opened

  "Sites.open" should "log in and give the user's rights, with one writer and the paced writes" in {
    val opened = open(TestSession.user, writers = 4, logins = 1)
    opened.site shouldBe site
    opened.user shouldBe TestSession.user
    opened.user.hasRight(UserRight.Apihighlimits) shouldBe true
    opened.writers shouldBe Vector(opened.wiki)
    opened.wiki.config.writeInterval shouldBe config.writeInterval
    config.writeInterval should be > Duration.Zero
  }

  it should "open as many logged-in writers without a write interval where the user has noratelimit" in {
    val fast = TestSession.user.copy(rights = TestSession.user.rights + "noratelimit")
    val opened = open(fast, writers = 3, logins = 4)
    opened.user shouldBe fast
    opened.writers should have size 3
    opened.writers.distinct should have size 3
    opened.writers.foreach(_.config.writeInterval shouldBe Duration.Zero)
    opened.wiki.config.writeInterval shouldBe config.writeInterval
  }

  it should "default to four writers" in {
    Sites.DefaultWriters shouldBe 4
    val fast = TestSession.user.copy(rights = TestSession.user.rights + "noratelimit")
    val backend = ScriptedBackend.sync(Seq.fill(5)(TestSession.login(fast)).flatten*)
    Sites.open(site, TestSession.credentials, config, backend).writers should have size 4
    backend.assertExhausted()
  }

  it should "refuse fewer than one writer before anything is sent" in {
    val backend = ScriptedBackend.sync()
    an[IllegalArgumentException] should be thrownBy
      Sites.open(site, TestSession.credentials, config, backend, 0)
    backend.sent shouldBe empty
  }

  private val fast = TestSession.user.copy(rights = TestSession.user.rights + "noratelimit")

  /** The logout of a session logged in as `name`: its csrf token, then `action=logout`. */
  private def logout(name: String = TestSession.user.user.wire): Seq[Step] = Seq(
    Step.api(
      "action" -> "query",
      "meta" -> "tokens",
      "type" -> "csrf",
      "assert" -> "user",
      "assertuser" -> name
    )(
      Reply.json(
        ujson.write(
          ujson.Obj(
            "batchcomplete" -> true,
            "query" -> ujson.Obj("tokens" -> ujson.Obj("csrftoken" -> TestSession.CsrfToken))
          )
        )
      )
    ),
    Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}"))
  )

  it should "refuse a writer that logs in as another account and log out the sessions it opened" in {
    val other = fast.copy(id = Some(UserId(7)), user = UserTarget.Name(UserName("ExampleOther")))
    val backend = ScriptedBackend.sync(
      (TestSession.login(fast) ++ TestSession.login(fast) ++ TestSession.login(other) ++
        logout("ExampleOther") ++ logout() ++ logout())*
    )
    val e = intercept[Exception](Sites.open(site, TestSession.credentials, config, backend, 3))
    e.getMessage should not include "ExampleOther"
    backend.assertExhausted()
  }

  it should "log out the sessions it opened when a writer's login fails, and keep that failure" in {
    val refused = Reply.json(
      """{"login":{"result":"Failed","reason":"Incorrect username or password entered."}}"""
    )
    val failing =
      TestSession.login(fast).take(1) :+ TestSession.login(fast)(1).copy(reply = refused)
    // The first writer's logout fails; the probe is still logged out.
    val lostLogout = logout().take(1) :+ logout()(1).copy(reply =
      Reply.json("""{"errors":[{"code":"permissiondenied","text":"x","module":"logout"}]}""")
    )
    val backend = ScriptedBackend.sync(
      (TestSession.login(fast) ++ TestSession.login(fast) ++ failing ++ lostLogout ++ logout())*
    )
    intercept[LoginFailed](
      Sites.open(site, TestSession.credentials, config, backend, 3)
    )
    backend.assertExhausted()
  }

  it should "pass an interrupt on without logging out" in {
    val interrupted =
      TestSession.login(fast).take(1) :+
        TestSession.login(fast)(1).copy(reply = Reply.fail(InterruptedException()))
    val backend = ScriptedBackend.sync((TestSession.login(fast) ++ interrupted)*)
    intercept[InterruptedException](Sites.open(site, TestSession.credentials, config, backend, 2))
    backend.sent should have size (TestSession.login(fast).size + interrupted.size)
    backend.assertExhausted()
  }

  "Sites.paced" should "log in once and write through that wiki, paced, noratelimit or not" in {
    for user <- Vector(TestSession.user, fast) do
      withClue(s"${user.rights.contains("noratelimit")}: ") {
        val backend = ScriptedBackend.sync(TestSession.login(user)*)
        val opened = Sites.paced(site, TestSession.credentials, config, backend)
        backend.assertExhausted()
        opened.site shouldBe site
        opened.user shouldBe user
        opened.writers shouldBe Vector(opened.wiki)
        opened.wiki.config.writeInterval shouldBe config.writeInterval
      }
  }

  "Sites.anonymous" should "open a wiki that sends nothing until asked" in {
    val backend = ScriptedBackend.sync()
    Sites.anonymous(config, backend).config shouldBe config
    backend.sent shouldBe empty
  }

  "Sites.reader" should "log in when credentials are given, and say whether the account has high limits" in {
    val backend = ScriptedBackend.sync(TestSession.login(TestSession.user)*)
    val reading = Sites.reader(Some(TestSession.credentials), config, backend)
    reading.user shouldBe Some(TestSession.user)
    reading.highLimits shouldBe true
    backend.assertExhausted()
  }

  it should "not have high limits for an account without apihighlimits" in {
    val plain = TestSession.user.copy(rights = TestSession.user.rights - "apihighlimits")
    val backend = ScriptedBackend.sync(TestSession.login(plain)*)
    Sites.reader(Some(TestSession.credentials), config, backend).highLimits shouldBe false
    backend.assertExhausted()
  }

  it should "read anonymously without credentials, sending nothing, and close without a logout" in {
    val backend = ScriptedBackend.sync()
    val reading = Sites.reader(None, config, backend)
    reading.user shouldBe None
    reading.highLimits shouldBe false
    reading.close()
    backend.sent shouldBe empty
  }

  it should "log out a logged-in session when closed, ignoring a failed logout" in {
    val failed = logout().take(1) :+ logout()(1).copy(reply =
      Reply.json("""{"errors":[{"code":"permissiondenied","text":"x","module":"logout"}]}""")
    )
    val backend = ScriptedBackend.sync((TestSession.login(TestSession.user) ++ failed)*)
    Sites.reader(Some(TestSession.credentials), config, backend).close()
    backend.assertExhausted()
  }

  it should "fail when the login fails" in {
    val refused = Reply.json(
      """{"login":{"result":"Failed","reason":"Incorrect username or password entered."}}"""
    )
    val backend = ScriptedBackend.sync(
      (TestSession.login(TestSession.user).take(1) :+
        TestSession.login(TestSession.user)(1).copy(reply = refused))*
    )
    intercept[LoginFailed](Sites.reader(Some(TestSession.credentials), config, backend))
  }

  it should "show neither the account nor the credentials in its text" in {
    val backend = ScriptedBackend.sync(TestSession.login(TestSession.user)*)
    val text = Sites.reader(Some(TestSession.credentials), config, backend).toString
    text shouldBe "ReadingSite(logged in)"
    Sites.reader(None, config, ScriptedBackend.sync()).toString shouldBe "ReadingSite(anonymous)"
  }
