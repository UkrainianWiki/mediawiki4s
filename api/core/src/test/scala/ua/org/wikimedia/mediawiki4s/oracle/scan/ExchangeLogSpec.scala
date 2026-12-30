package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.testkit.Reply
import ua.org.wikimedia.mediawiki4s.testkit.ScriptedBackend
import ua.org.wikimedia.mediawiki4s.testkit.Step
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki

class ExchangeLogSpec extends AnyFlatSpec with Matchers:

  private val Padding = 5000

  "ExchangeLog" should "keep the last exchange per thread, its secrets redacted and its body cut" in {
    // the token first, then the padding that the cut drops
    val body = s"""{"login":{"result":"Failed","lgtoken":"abc+\\\\"},"pad":"${"x" * Padding}"}"""
    val scripted = ScriptedBackend.sync(
      Step.api("action" -> "login", "lgname" -> "ExampleUser", "lgpassword" -> "secret")(
        Reply.json(body)
      ),
      Step.api("action" -> "query", "meta" -> "siteinfo")(Reply.json("""{"query":{}}"""))
    )
    val log = ExchangeLog(scripted)
    val wiki = Wiki(ScanTarget.config(TestWiki.config.endpoint), log)
    log.last shouldBe None
    wiki.request(
      ApiRequest("login", "lgname" -> Single("ExampleUser"), "lgpassword" -> Single("secret"))
    )
    val exchange = log.last.get
    exchange.method shouldBe "POST"
    exchange.status shouldBe Some(200)
    exchange.params should contain("lgpassword" -> "<redacted>")
    exchange.params should contain("lgname" -> "ExampleUser")
    exchange.body.get.length shouldBe Evidence.MaxBody
    exchange.body.get should not include "abc"
    exchange.body.get should include("<redacted>")

    val pool = Executors.newSingleThreadExecutor()
    val other =
      try
        pool
          .submit(() =>
            wiki.request(ApiRequest("query", "meta" -> Single("siteinfo")))
            log.last
          )
          .get(10, TimeUnit.SECONDS)
      finally pool.shutdown()
    other.map(_.method) shouldBe Some("GET")
    log.last shouldBe Some(exchange)
    scripted.assertExhausted()
  }

  it should "record an exchange that failed without an answer" in {
    val scripted = ScriptedBackend.sync(
      Step.api("action" -> "query")(Reply.fail(IllegalStateException("no route")))
    )
    val log = ExchangeLog(scripted)
    val wiki = Wiki(RequestProbe.config(TestWiki.config.endpoint), log)
    an[Exception] should be thrownBy wiki.request(ApiRequest("query"))
    log.last.map(e => (e.status, e.body)) shouldBe Some((None, None))
  }

  "Evidence.body" should "hide a secret in an answer that is not JSON" in {
    val text = """Warning: x<br>{"login":{"lgtoken":"abc"},"ok":"y"}"""
    Evidence.body(text) shouldBe """Warning: x<br>{"login":{"lgtoken":"<redacted>"},"ok":"y"}"""
  }

  it should "hide the session id of an older login's answer" in {
    // REL1_27's ApiLogin answers a successful login with lgtoken, cookieprefix and sessionid.
    val answer =
      """{"login":{"result":"Success","lgtoken":"t1","cookieprefix":"wiki","sessionid":"s1"}}"""
    Evidence.body(answer) shouldBe
      """{"login":{"result":"Success","lgtoken":"<redacted>","cookieprefix":"wiki",""" +
      """"sessionid":"<redacted>"}}"""
    Evidence.body(s"Notice: x<br>$answer") should not include "s1"
    Evidence.params(Vector("sessionid" -> "s1")) shouldBe Vector("sessionid" -> Evidence.Redacted)
  }
