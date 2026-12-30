package ua.org.wikimedia.mediawiki4s.session

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*

class CookieJarSpec extends AnyFlatSpec with Matchers:

  private val jar = CookieJar.forEndpoint(uri"https://example.org/w/api.php")
  private val t0 = Instant.parse("2026-01-01T00:00:00Z")
  private def set(values: String*): CookieJar = jar.updated(values, t0)

  "CookieJar" should "return stored cookies in name order" in {
    jar.header(t0) shouldBe None
    set("b=2; path=/; HttpOnly", "a=1").header(t0) shouldBe Some("a=1; b=2")
  }

  it should "replace a cookie of the same name" in {
    set("a=1").updated(Seq("a=2"), t0).header(t0) shouldBe Some("a=2")
  }

  it should "expire by Max-Age, which wins over Expires" in {
    val j = set("s=1; Max-Age=60; Expires=Thu, 01 Jan 2026 01:00:00 GMT")
    j.header(t0.plusSeconds(59)) shouldBe Some("s=1")
    j.header(t0.plusSeconds(60)) shouldBe None
  }

  it should "cap Max-Age at 400 days instead of failing on a value out of range" in {
    val j = set("s=1; Max-Age=9223372036854775807")
    j.header(t0.plusSeconds(400L * 86400 - 1)) shouldBe Some("s=1")
    j.header(t0.plusSeconds(400L * 86400)) shouldBe None
  }

  it should "read the dashed Expires form MediaWiki sends" in {
    val j = set("s=1; expires=Thu, 01-Jan-2026 00:00:30 GMT")
    j.header(t0.plusSeconds(29)) shouldBe Some("s=1")
    j.header(t0.plusSeconds(30)) shouldBe None
  }

  it should "delete on Max-Age=0 and on an Expires in the past" in {
    set("a=1", "b=2")
      .updated(Seq("a=; Max-Age=0", "b=; Expires=Wed, 31 Dec 2025 23:59:00 GMT"), t0)
      .header(t0) shouldBe None
  }

  it should "accept its own domain and parent domains only" in {
    CookieJar
      .forEndpoint(uri"https://uk.example.org/w/api.php")
      .updated(
        Seq(
          "a=1; Domain=.example.org",
          "b=2; Domain=uk.example.org",
          "c=3; Domain=other.org",
          "d=4; Domain=ample.org"
        ),
        t0
      )
      .header(t0) shouldBe Some("a=1; b=2")
  }

  it should "accept a path that covers the endpoint" in {
    set("a=1; Path=/w", "b=2; Path=/w/", "c=3; Path=/wiki", "d=4; Path=/w/api.php", "e=5; Path=/")
      .header(t0) shouldBe Some("a=1; b=2; d=4; e=5")
  }

  it should "ignore a secure cookie on a plain http endpoint" in {
    CookieJar
      .forEndpoint(uri"http://localhost:8080/api.php")
      .updated(Seq("s=1; Secure", "t=2"), t0)
      .header(t0) shouldBe Some("t=2")
    set("s=1; Secure").header(t0) shouldBe Some("s=1")
  }

  it should "skip what cannot be parsed and what has no name" in {
    set("", "=x", "a=1; Max-Age=abc", "b=2").header(t0) shouldBe Some("b=2")
    set(";", "b=2").header(t0) shouldBe Some("b=2")
  }

  it should "skip or store any value, never throw" in {
    val long = "v" * 10000
    val values = Seq(";", ";;", "=", "=x", s"long=$long", "ctl=a\u0000b\r\nX-Injected: 1", "c\tx=1")
    val j = set(values*)
    j.header(t0) shouldBe Some(s"long=$long")
    values.foreach(v => noException should be thrownBy jar.updated(Seq(v), t0))
  }

  it should "keep at most 50 names, keeping the stored ones and skipping new names beyond" in {
    val full = set((1 to 60).map(i => f"n$i%02d=$i")*)
    full.cookies.keySet shouldBe (1 to 50).map(i => f"n$i%02d").toSet
    val next = full.updated(Seq("n01=changed", "extra=1"), t0)
    next.cookies.keySet shouldBe full.cookies.keySet
    next.cookies("n01").value shouldBe "changed"
    full.updated(Seq("n01=; Max-Age=0", "extra=1"), t0).cookies.keySet should contain("extra")
  }

  it should "not show a cookie value in toString" in {
    val secret = "secret-cookie-value-42"
    val j = set(s"examplewiki_session=$secret; Max-Age=60")
    j.toString should (include("examplewiki_session") and include("example.org"))
    j.toString should not include secret
    j.cookies.values.foreach(_.toString should not include secret)
  }

  "cleared" should "drop every cookie and keep the endpoint" in {
    set("a=1").cleared.updated(Seq("b=2"), t0).header(t0) shouldBe Some("b=2")
  }

  it should "start a new epoch, which updated keeps and the header does not show" in {
    jar.epoch shouldBe 0
    set("a=1").epoch shouldBe 0
    val next = set("a=1").cleared
    next.epoch shouldBe 1
    next.cleared.epoch shouldBe 2
    next.updated(Seq("b=2"), t0).epoch shouldBe 1
    next.updated(Seq("b=2"), t0).header(t0) shouldBe Some("b=2")
  }

  it should "tell an empty jar after a clear from the fresh one: they are not equal" in {
    jar.cleared.cookies shouldBe jar.cookies
    jar.cleared should not be jar
  }
