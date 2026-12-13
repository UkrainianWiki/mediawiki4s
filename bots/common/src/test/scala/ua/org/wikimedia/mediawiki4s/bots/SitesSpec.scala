package ua.org.wikimedia.mediawiki4s.bots

import scala.concurrent.duration.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.session.UserInfo
import ua.org.wikimedia.mediawiki4s.testkit.{ScriptedBackend, TestSession, TestWiki, VirtualTime}

class SitesSpec extends AnyFlatSpec with Matchers:

  private val config = TestWiki.config
  private val site = Site("local", config.endpoint)
  private given ua.org.wikimedia.mediawiki4s.api.ApiRuntime[Identity] = VirtualTime[Identity]

  private def open(user: UserInfo, writers: Int, logins: Int): OpenSite =
    val backend = ScriptedBackend.sync(Seq.fill(logins)(TestSession.login(user)).flatten*)
    val opened = Sites.open(site, TestSession.credentials, config, backend, writers)
    backend.assertExhausted()
    opened

  "Sites.open" should "log in and give the user's rights, with one writer and the paced writes" in {
    val opened = open(TestSession.user, writers = 4, logins = 1)
    opened.site shouldBe site
    opened.user shouldBe TestSession.user
    opened.user.hasRight("apihighlimits") shouldBe true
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

  "Sites.anonymous" should "open a wiki that sends nothing until asked" in {
    val backend = ScriptedBackend.sync()
    Sites.anonymous(site, config, backend).config shouldBe config
    backend.sent shouldBe empty
  }
