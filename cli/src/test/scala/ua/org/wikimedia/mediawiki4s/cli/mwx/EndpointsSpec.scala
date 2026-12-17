package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.cli.UsageError

class EndpointsSpec extends AnyFlatSpec with Matchers with EitherValues:

  private val aliases = Map(
    "local" -> "http://localhost:8080/api.php",
    "example" -> "example.org"
  )

  private def resolved(wiki: String): String = Endpoints.resolve(wiki, aliases).value.toString

  private def error(wiki: String): UsageError = Endpoints.resolve(wiki, aliases).left.value

  "Endpoints.resolve" should "make a bare host the api.php of its /w/ folder, over https" in {
    resolved("example.org") shouldBe "https://example.org/w/api.php"
  }

  it should "keep a host's port" in {
    resolved("example.org:8443") shouldBe "https://example.org:8443/w/api.php"
  }

  it should "use an https address as given" in {
    resolved("https://example.org/w/api.php") shouldBe "https://example.org/w/api.php"
  }

  it should "use an http address on a loopback host as given" in {
    resolved("http://localhost:8080/api.php") shouldBe "http://localhost:8080/api.php"
  }

  it should "remove a trailing /" in {
    resolved("https://example.org/w/api.php/") shouldBe "https://example.org/w/api.php"
    resolved("example.org/") shouldBe "https://example.org/w/api.php"
  }

  it should "read an alias first, its value by the same rules" in {
    resolved("local") shouldBe "http://localhost:8080/api.php"
    resolved("example") shouldBe "https://example.org/w/api.php"
  }

  it should "refuse an unknown alias, with the nearest aliases" in {
    val refused = error("locl")
    refused.message should startWith("unknown wiki alias locl; ")
    refused.suggestions shouldBe Vector("local")
  }

  it should "refuse a scheme other than http and https" in {
    error("ftp://example.org/w/api.php").message should include("http or https")
  }

  it should "refuse an address with a user name or a password, without showing them" in {
    val refused = error("https://ExampleUser:s3cret@example.org/w/api.php")
    refused.message should not include "s3cret"
    refused.message should not include "ExampleUser"
    refused.message should include("user name or password")
  }

  it should "refuse a host with a user name and password but no scheme, without showing them" in {
    val refused = error("ExampleUser:s3cret@example.org")
    refused.message should not include "s3cret"
    refused.message should include("a host (example.org), an api.php address or an alias")
  }

  it should "refuse a host followed by a path, which needs its scheme" in {
    error("example.org/w/api.php").message should include(
      "a host (example.org), an api.php address or an alias"
    )
  }

  it should "say that a host of one label is given as its address" in {
    error("localhost").message should include("http://localhost:8080/api.php")
    error("localhost:8080").message should include("http://localhost:8080/api.php")
    error("wiki:8080").message should not include "wiki:8080"
  }

  "Endpoints.secure" should "allow https, and http only to a loopback host" in {
    def secure(address: String) = Endpoints.secure(Endpoints.resolve(address, Map.empty).value)
    secure("https://example.org/w/api.php") shouldBe true
    secure("http://localhost:8080/api.php") shouldBe true
    secure("http://127.0.0.1:8080/api.php") shouldBe true
    secure("http://[::1]:8080/api.php") shouldBe true
    secure("http://example.org/w/api.php") shouldBe false
  }

  it should "take as loopback only an IPv4 address of 127, localhost and ::1, by their text" in {
    def secure(address: String) = Endpoints.secure(Endpoints.resolve(address, Map.empty).value)
    secure("http://127.10.20.30/api.php") shouldBe true
    secure("http://LocalHost:8080/api.php") shouldBe true
    secure("http://127.example.org/w/api.php") shouldBe false
    secure("http://127.0.0.1.example.org/w/api.php") shouldBe false
    secure("http://127.0.0.256/api.php") shouldBe false
    secure("http://127.0.0/api.php") shouldBe false
    secure("http://localhost.example.org/w/api.php") shouldBe false
    secure("http://[::2]/api.php") shouldBe false
  }

  "Endpoints.resolve" should "refuse an address with a query" in {
    error("https://example.org/w/api.php?action=query").message should include("query")
  }

  it should "refuse an alias whose value is not an endpoint, naming the alias" in {
    Endpoints.resolve("bad", Map("bad" -> "not an endpoint")).left.value.message shouldBe
      "the alias bad names no endpoint: give a host (example.org) or an api.php address"
  }
