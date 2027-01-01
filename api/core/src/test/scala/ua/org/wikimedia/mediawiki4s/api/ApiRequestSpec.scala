package ua.org.wikimedia.mediawiki4s.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ParamValue.*

class ApiRequestSpec extends AnyFlatSpec with Matchers:

  "ApiRequest.apply" should "accept parameters as varargs" in {
    ApiRequest("query", "list" -> Single("categorymembers")).params shouldBe Vector(
      "list" -> Single("categorymembers")
    )
    ApiRequest("query").params shouldBe empty
  }

  "toString" should "redact every parameter that can hold a secret, and file bytes" in {
    val login = ApiRequest(
      "login",
      Vector(
        "lgname" -> Single("ExampleAdmin@ExampleBot"),
        "lgpassword" -> Single("not-a-real-password"),
        "lgtoken" -> Single("login-1+\\")
      ),
      post = true
    )
    val write = ApiRequest(
      "upload",
      Vector(
        "filename" -> Single("Example.png"),
        "Token" -> Single("csrf-1+\\"),
        "password" -> Single("secret-a"),
        "retype" -> Single("secret-b"),
        "logintoken" -> Single("secret-c")
      ),
      files = Vector(FilePart("file", "Example.png", "image/png", Array[Byte](1, 2, 3))),
      write = true,
      token = Some("csrf")
    )
    val text = Seq(login.toString, write.toString).mkString("\n")
    for secret <- Seq("not-a-real-password", "login-1+", "csrf-1+", "secret-") do
      text should not include secret
    text should (include("login") and include("lgname") and include("ExampleAdmin@ExampleBot"))
    text should (include("upload") and include("filename") and include("Example.png"))
    text should (include("<redacted>") and include("3 bytes") and include("csrf"))
  }

  "equality" should "still compare the real values of redacted parameters" in {
    def r(token: String) = ApiRequest("edit", "token" -> Single(token))
    r("a") shouldBe r("a")
    r("a") should not be r("b")
    r("a").toString shouldBe r("b").toString
    r("a").copy(write = true).params shouldBe Vector("token" -> Single("a"))
  }

  "param" should "replace a parameter of the same name in place and append a new one" in {
    ApiRequest("query", "a" -> Single("1"), "b" -> Single("2"))
      .param("a", Single("3"))
      .param("c", Flag)
      .params shouldBe Vector("a" -> Single("3"), "b" -> Single("2"), "c" -> Flag)
  }

  it should "omit None and a flag that is off" in {
    ApiRequest("query").param("a", None).flag("b", on = false).params shouldBe empty
    ApiRequest("query")
      .param("a", Some(Flag))
      .flag("b", on = true)
      .params
      .map((name, _) => name) shouldBe Vector("a", "b")
  }

  "continued" should "set every key of the continuation" in {
    ApiRequest("query", "continue" -> Single("old"))
      .continued(Continuation(Map("cmcontinue" -> "page|X|1", "continue" -> "-||")))
      .params
      .toMap shouldBe Map("continue" -> Single("-||"), "cmcontinue" -> Single("page|X|1"))
  }

  it should "leave out the library's own keys, which are never sent" in {
    val own =
      Map("mediawiki4s-wiki" -> "https://example.org/w/api.php", "mediawiki4s-batch" -> "50")
    ApiRequest("query")
      .continued(Continuation(own + ("continue" -> "-||")))
      .params shouldBe Vector("continue" -> Single("-||"))
  }

  "Continuation.fromJson" should "keep every key and render a number without a fraction" in {
    Continuation
      .fromJson(ujson.read("""{"sroffset":10,"continue":"-||"}"""))
      .params shouldBe Map("sroffset" -> "10", "continue" -> "-||")
  }

  "PagedCall.apply" should "evaluate the request on access, not at construction" in {
    val call = PagedCall[Int](throw new IllegalArgumentException("no targets"))(_ => Vector.empty)
    an[IllegalArgumentException] should be thrownBy call.request
  }
