package ua.org.wikimedia.mediawiki4s

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** Logs in to the disposable wiki. The bot password is generated when the container starts; no
  * assertion here compares, prints or interpolates it.
  */
class SessionContainerSpec extends AnyFlatSpec with Matchers:

  /** An anonymous wiki on the container, after checking it is the container's wiki. */
  private def checkedWiki(): Wiki[Identity] =
    val wiki = ContainerWiki.wiki()
    ContainerWiki.requireExampleWiki(wiki)
    wiki

  "login" should "succeed with the bot password and report rights" taggedAs Container in {
    val wiki = checkedWiki()
    val info = wiki.session.login(ContainerWiki.credentials)
    (info.user, info.highLimits) shouldBe (UserTarget.Name(UserName("ExampleAdmin")), true)
    wiki.multiValueLimit shouldBe 500
    wiki.request(ApiRequest("query", "meta" -> Multi(Seq("siteinfo")))).batchComplete shouldBe true
  }

  it should "fail with LoginFailed on a wrong password" taggedAs Container in {
    val wiki = checkedWiki()
    val wrong = Credentials.BotPassword(ContainerWiki.credentials.user, "0" * 32)
    val e = intercept[LoginFailed](wiki.session.login(wrong))
    e.result shouldBe "Failed"
    e.reason shouldBe defined
  }

  "logout" should "leave an anonymous session" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    wiki.session.logout
    wiki.session.userInfo.user.account shouldBe None
  }
