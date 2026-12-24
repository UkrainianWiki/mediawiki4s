package ua.org.wikimedia.mediawiki4s

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** Logs in to the disposable wiki with the main account's password, through `clientlogin`. The
  * password is generated when the container starts; no assertion here compares, prints or
  * interpolates it.
  */
class ClientLoginContainerSpec extends AnyFlatSpec with Matchers:

  /** An anonymous wiki on the container, after checking it is the container's wiki: every account
    * login of this spec starts here.
    */
  private def checkedWiki(): Wiki[Identity] =
    val wiki = ContainerWiki.wiki()
    ContainerWiki.requireExampleWiki(wiki)
    wiki

  "clientlogin" should "log in with the account password" taggedAs Container in {
    val wiki = checkedWiki()
    val info = wiki.session.login(ContainerWiki.account)
    (info.user, info.highLimits) shouldBe (UserTarget.Name(UserName("ExampleAdmin")), true)
    wiki.multiValueLimit shouldBe 500
    wiki.request(ApiRequest("query", "meta" -> Multi(Seq("siteinfo")))).batchComplete shouldBe true
  }

  it should "ask no question of an account without a second factor" taggedAs Container in {
    val wiki = checkedWiki()
    val info = wiki.session.clientLogin(ContainerWiki.account) { challenge =>
      fail(s"the wiki asked ${challenge.name}")
    }
    info.user shouldBe UserTarget.Name(UserName("ExampleAdmin"))
  }

  it should "fail with FAIL on a wrong password" taggedAs Container in {
    val wiki = checkedWiki()
    val wrong = Credentials.Account(ContainerWiki.account.user, "0" * 32)
    val e = intercept[LoginFailed](wiki.session.login(wrong))
    (e.result, e.reason) shouldBe ("FAIL", Some("wrongpassword"))
  }

  it should "log out to an anonymous session" taggedAs Container in {
    val wiki = checkedWiki()
    wiki.session.login(ContainerWiki.account)
    wiki.session.logout
    wiki.session.userInfo.user.account shouldBe None
  }
