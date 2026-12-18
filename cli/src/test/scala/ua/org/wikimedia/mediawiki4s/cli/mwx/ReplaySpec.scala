package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalactic.Prettifier
import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.cli.UsageError

class ReplaySpec extends AnyFlatSpec with Matchers with EitherValues:

  private def read(query: String, env: Map[String, String] = Map.empty) =
    Replay.read(query, Facts.default, env)

  private def error(query: String, env: Map[String, String] = Map.empty): UsageError =
    read(query, env).left.value

  "Replay.read" should "drop what the library sets, in the query's order" in {
    val replayed = read("action=edit&title=X&text=Y&token=abc%2B%5C&format=json").value
    replayed.action shouldBe "edit"
    replayed.params shouldBe Vector(
      "title" -> ParamValue.Single("X"),
      "text" -> ParamValue.Single("Y")
    )
    replayed.dropped shouldBe Vector("token", "format")
    replayed.maxLag shouldBe None
    replayed.secrets shouldBe empty
  }

  it should "drop every parameter the library sets, each once" in {
    read(
      "action=query&assert=user&list=allpages&assertuser=ExampleBot&formatversion=2&" +
        "errorformat=plaintext&assert=bot"
    ).value.dropped shouldBe Vector("assert", "assertuser", "formatversion", "errorformat")
  }

  it should "take maxlag into the wiki's configuration" in {
    val replayed = read("action=query&maxlag=5&list=allpages").value
    replayed.maxLag shouldBe Some(5)
    replayed.params.map((name, _) => name) shouldBe Vector("list")
    error("action=query&maxlag=soon").message shouldBe "maxlag takes a whole number of seconds"
  }

  it should "leave out an address's fragment and keep an escaped # as data" in {
    val expected = Vector(
      "list" -> ParamValue.Multi(Seq("allpages")),
      "apfrom" -> ParamValue.Single("A#B")
    )
    read(
      "https://example.org/w/api.php?action=query&list=allpages&apfrom=A%23B#section"
    ).value.params shouldBe expected
    // A # before the ? starts the fragment: the address has no query.
    error("https://example.org/w/api.php#x?action=query").message shouldBe
      "the query string has no action"
  }

  it should "leave out a fragment of a bare query string, as a browser would not send it" in {
    val expected = Vector(
      "list" -> ParamValue.Multi(Seq("allpages")),
      "apfrom" -> ParamValue.Single("A")
    )
    read("action=query&list=allpages&apfrom=A#section").value.params shouldBe expected
    read("?action=query&list=allpages&apfrom=A#section").value.params shouldBe expected
  }

  it should "read values as the docs know them" in {
    read("action=query&list=allpages&prop=info|revisions&redirects=").value.params shouldBe Vector(
      "list" -> ParamValue.Multi(Seq("allpages")),
      "prop" -> ParamValue.Multi(Seq("info", "revisions")),
      "redirects" -> ParamValue.Flag
    )
  }

  it should "read a query string copied from an address" in {
    val expected = Vector("list" -> ParamValue.Multi(Seq("allpages")))
    read("?action=query&list=allpages").value.params shouldBe expected
    read("https://example.org/w/api.php?action=query&list=allpages").value.params shouldBe expected
    read("http://localhost:8080/api.php?action=query&list=allpages").value.params shouldBe expected
    read("HTTPS://example.org/w/api.php?action=query&list=allpages").value.params shouldBe expected
    read("Http://example.org/w/api.php?action=query&list=allpages").value.params shouldBe expected
    error("https://example.org/w/api.php").message shouldBe "the query string has no action"
  }

  it should "type the fields by the action it sends, the first that is not empty" in {
    val expected = Vector(
      "list" -> ParamValue.Multi(Vector("allpages")),
      "redirects" -> ParamValue.Flag
    )
    read("action=query&list=allpages&redirects=1").value.params shouldBe expected
    val replayed = read("action=&list=allpages&action=query&redirects=1").value
    replayed.action shouldBe "query"
    replayed.params shouldBe expected
    read("action=&action=query&action=parse&redirects=1").value.params shouldBe
      Vector("redirects" -> ParamValue.Flag)
  }

  it should "refuse a query without an action" in {
    error("list=allpages").message shouldBe "the query string has no action"
    error("action=&list=allpages").message shouldBe "the query string has no action"
  }

  it should "read a redacted or empty secret from its variable" in {
    val env = Map("MWX_LGPASSWORD" -> "s3cret-from-env")
    val redacted = read("action=login&lgname=ExampleBot&lgpassword=%3Credacted%3E", env).value
    redacted.params should contain("lgpassword" -> ParamValue.Single("s3cret-from-env"))
    redacted.secrets shouldBe Set("lgpassword")
    read("action=login&lgname=ExampleBot&lgpassword=<redacted>", env).value.params should
      contain("lgpassword" -> ParamValue.Single("s3cret-from-env"))
    read("action=login&lgname=ExampleBot&lgpassword=", env).value.params should
      contain("lgpassword" -> ParamValue.Single("s3cret-from-env"))
  }

  it should "refuse a redacted secret whose variable is unset, naming the variable" in {
    error("action=login&lgname=ExampleBot&lgpassword=<redacted>").message shouldBe
      "lgpassword is secret: set MWX_LGPASSWORD to its value"
  }

  it should "refuse a secret's value in the query without showing it" in {
    val e = error("action=login&lgname=ExampleBot&lgpassword=hunter2")
    e.message shouldBe "lgpassword is secret: set MWX_LGPASSWORD and write lgpassword=<redacted>"
    e.render should not include "hunter2"
  }

  it should "never show a secret from the environment in its text or a test failure's" in {
    val env = Map("MWX_LGPASSWORD" -> "s3cret-from-env")
    val replayed = read("action=login&lgname=ExampleBot&lgpassword=<redacted>", env).value
    replayed.toString should not include "s3cret"
    replayed.toString should include("(lgpassword,<redacted>)")
    replayed.toString should include("(lgname,Single(ExampleBot))")
    Prettifier.default(replayed) should not include "s3cret"
    Prettifier.default(Right(replayed)) should not include "s3cret"
  }
