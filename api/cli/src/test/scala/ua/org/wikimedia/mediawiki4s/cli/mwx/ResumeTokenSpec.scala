package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.Continuation
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.WikiMark
import sttp.client4.UriContext
import sttp.model.Uri

class ResumeTokenSpec extends AnyFlatSpec with Matchers with EitherValues:

  private val Digest = "0123456789abcdef"

  private def single(value: String): ParamValue = ParamValue.Single(value)

  private val allPages =
    ApiRequest("query", Vector("list" -> single("allpages"), "aplimit" -> single("5")))

  private def readOf(request: ApiRequest, secrets: Set[String] = Set.empty): ResumeToken.Read =
    TestReads.anonymous(request, Rows.mode(request, raw = false), secrets)

  "ResumeToken" should "encode as compact JSON of its continue object, its read and its skip" in {
    ResumeToken(ujson.Obj("apcontinue" -> "B", "continue" -> "-||"), Digest, 3).encode shouldBe
      s"""{"continue":{"apcontinue":"B","continue":"-||"},"read":"$Digest","skip":3}"""
    ResumeToken(ujson.Obj(), Digest, 0).encode shouldBe
      s"""{"continue":{},"read":"$Digest","skip":0}"""
  }

  it should "decode what it encodes" in {
    val token =
      ResumeToken(ujson.Obj("apcontinue" -> "O'Brien \"x\" ü", "continue" -> "-||"), Digest, 7)
    ResumeToken.decode(token.encode).value shouldBe token
  }

  it should "be made from a continuation with its keys in order and the read's digest" in {
    val continuation = Continuation(Map("continue" -> "-||", "apcontinue" -> "B"))
    val token = readOf(allPages).at(Some(continuation), 2)
    token.encode should fullyMatch regex
      """\{"continue":\{"apcontinue":"B","continue":"-\|\|"\},"read":"[0-9a-f]{16}","skip":2\}"""
    token.continuation shouldBe Some(continuation)
    readOf(allPages).at(None, 0).continue shouldBe ujson.Obj()
    readOf(allPages).at(None, 0).atStart shouldBe true
    readOf(allPages).at(None, 1).atStart shouldBe false
  }

  it should "refuse text that is not a token without showing it" in {
    val secretLooking = "s3cr3t-looking"
    val refused = Vector(
      s"not json $secretLooking",
      s"""["$secretLooking"]""",
      s"""{"continue":{},"read":"$Digest","skip":0,"extra":"$secretLooking"}""",
      s"""{"continue":"$secretLooking","read":"$Digest","skip":0}""",
      s"""{"continue":{"a":1},"read":"$Digest","skip":0,"x":"$secretLooking"}""",
      s"""{"continue":{"a":{"b":"$secretLooking"}},"read":"$Digest","skip":0}""",
      s"""{"continue":{},"read":"$Digest","skip":-1}""",
      s"""{"continue":{},"read":"$Digest","skip":1.5}""",
      s"""{"continue":{},"read":"$Digest","skip":"1"}""",
      s"""{"continue":{},"read":"$Digest"}""",
      s"""{"continue":{},"read":"$secretLooking","skip":0}""",
      s"""{"continue":{},"read":"${Digest.toUpperCase}","skip":0}""",
      s"""{"continue":{},"read":7,"skip":0}"""
    )
    refused.foreach { text =>
      val error = ResumeToken.decode(text).left.value
      error.render should not include secretLooking
      error.render should include("resume")
    }
  }

  it should "refuse a token without its read as not a token" in {
    ResumeToken.decode("""{"continue":{},"skip":0}""").left.value.message shouldBe
      """--resume takes the token a read printed: {"continue":{…},"read":"…","skip":n}, nothing else"""
  }

  it should "say what is wrong with the continue object and the skip" in {
    ResumeToken.decode(s"""{"continue":[],"read":"$Digest","skip":0}""").left.value.message shouldBe
      "the resume token's continue must be an object of strings, as a read prints it"
    ResumeToken
      .decode(s"""{"continue":{},"read":"$Digest","skip":-2}""")
      .left
      .value
      .message shouldBe
      "the resume token's skip must be a whole number of rows, 0 or more"
  }

  it should "refuse a continue that names a parameter holding a secret, without showing it" in {
    Vector("lgpassword", "csrftoken", "retype").foreach { key =>
      val error =
        ResumeToken.decode(s"""{"continue":{"$key":"Zq9"},"read":"$Digest","skip":0}""").left.value
      error.render should not include "Zq9"
      error.render should not include key
      error.message should include("secret")
    }
  }

  "ResumeToken.Read" should "own the tokens it makes, and no read's but its own" in {
    val continuation = Some(Continuation(Map("apcontinue" -> "B", "continue" -> "-||")))
    val token = readOf(allPages).at(continuation, 1)
    readOf(allPages).owns(token) shouldBe true
    val otherFilter =
      ApiRequest("query", Vector("list" -> single("allpages"), "aplimit" -> single("6")))
    readOf(otherFilter).owns(token) shouldBe false
    val otherAction = ApiRequest("parse", allPages.params)
    readOf(otherAction).owns(readOf(allPages).at(None, 1)) shouldBe false
  }

  it should "not depend on the order of the parameters, maxlag or the library's parameters" in {
    val token = readOf(allPages).at(None, 3)
    val reordered = ApiRequest("query", allPages.params.reverse)
    readOf(reordered).owns(token) shouldBe true
    val withLibrary = ApiRequest(
      "query",
      allPages.params ++ Vector(
        "maxlag" -> single("5"),
        "format" -> single("json"),
        "formatversion" -> single("2"),
        "errorformat" -> single("plaintext"),
        "assert" -> single("user"),
        "assertuser" -> single("ExampleBot"),
        "token" -> single("t0ken")
      )
    )
    readOf(withLibrary).owns(token) shouldBe true
  }

  it should "leave out the keys a token's continue sets" in {
    val continued = Some(Continuation(Map("apcontinue" -> "B", "continue" -> "-||")))
    val typed = ApiRequest("query", allPages.params :+ ("apcontinue" -> single("A")))
    readOf(allPages).owns(readOf(typed).at(continued, 0)) shouldBe true
    readOf(allPages).owns(readOf(typed).at(None, 0)) shouldBe false
  }

  it should "name a read by 16 hex digits of the SHA-256 of its wiki, account, mode and request" in {
    // SHA-256 of ["https://example.org/w/api.php",null,"query","list:allpages",
    // [["list","allpages"]]], cut to 16 digits.
    val read = ApiRequest("query", Vector("list" -> single("allpages")))
    readOf(read).at(None, 2).encode shouldBe
      """{"continue":{},"read":"5ece2b9d1cacafba","skip":2}"""
  }

  it should "be the token printed before continuations named their wiki" in {
    val continuation = Continuation(Map("apcontinue" -> "B", "continue" -> "-||"))
    readOf(allPages).at(Some(continuation), 1).encode shouldBe
      """{"continue":{"apcontinue":"B","continue":"-||"},"read":"5f0695218a1ffac1","skip":1}"""
  }

  it should "leave out the key that names the wiki" in {
    val continuation = Continuation(Map("apcontinue" -> "B", "continue" -> "-||"))
    val marked = WikiMark(TestReads.Endpoint).marked(continuation)
    readOf(allPages).at(Some(marked), 1) shouldBe readOf(allPages).at(Some(continuation), 1)
  }

  it should "depend on the row mode" in {
    val token = readOf(allPages).at(None, 3)
    TestReads.anonymous(allPages, RowMode.Responses, Set.empty).owns(token) shouldBe false
  }

  it should "take a secret's name but not its value" in {
    def validate(password: String) =
      ApiRequest("validatepassword", Vector("password" -> single(password)))
    val token = readOf(validate("v4lue"), Set("password")).at(None, 1)
    readOf(validate("other-v4lue"), Set("password")).owns(token) shouldBe true
    readOf(ApiRequest("validatepassword"), Set("password")).owns(token) shouldBe false
    // Without the name a secret, its value counts.
    readOf(validate("other-v4lue")).owns(readOf(validate("v4lue")).at(None, 1)) shouldBe false
  }

  it should "take a multi-value in its sent form" in {
    val joined = ApiRequest("query", Vector("list" -> single("allpages|allusers")))
    val several =
      ApiRequest("query", Vector("list" -> ParamValue.Multi(Vector("allpages", "allusers"))))
    readOf(joined).owns(readOf(several).at(None, 1)) shouldBe true
  }

  it should "depend on the wiki's endpoint, without the user info of its address" in {
    val mode = Rows.mode(allPages, raw = false)
    val token = readOf(allPages).at(None, 3)
    val other = uri"https://other.example.org/w/api.php"
    ResumeToken.Read(allPages, mode, Set.empty, other, None).owns(token) shouldBe false
    val withUser = uri"https://ExampleUser:x7Secret@example.org/w/api.php"
    ResumeToken.Read(allPages, mode, Set.empty, withUser, None).owns(token) shouldBe true
  }

  it should "read the scheme and host in any case, a default port and a fragment as the same" in {
    val mode = Rows.mode(allPages, raw = false)
    val token = readOf(allPages).at(None, 3)
    Vector(
      uri"HTTPS://Example.ORG/w/api.php",
      uri"https://example.org:443/w/api.php",
      uri"https://example.org/w/api.php#top"
    ).foreach { endpoint =>
      withClue(endpoint.toString) {
        ResumeToken.Read(allPages, mode, Set.empty, endpoint, None).owns(token) shouldBe true
      }
    }
    Vector(
      uri"http://example.org/w/api.php",
      uri"https://example.org:8443/w/api.php",
      uri"https://example.org/W/api.php"
    ).foreach { endpoint =>
      withClue(endpoint.toString) {
        ResumeToken.Read(allPages, mode, Set.empty, endpoint, None).owns(token) shouldBe false
      }
    }
    def onHttp(endpoint: Uri) = ResumeToken.Read(allPages, mode, Set.empty, endpoint, None)
    onHttp(uri"http://localhost:80/api.php")
      .owns(onHttp(uri"http://LocalHost/api.php").at(None, 1)) shouldBe true
  }

  it should "depend on the account the wiki reports, none for an anonymous read" in {
    val mode = Rows.mode(allPages, raw = false)
    val token = TestReads.as(allPages, mode, "ExampleUser").at(None, 3)
    TestReads.as(allPages, mode, "ExampleUser").owns(token) shouldBe true
    TestReads.as(allPages, mode, "ExampleOther").owns(token) shouldBe false
    readOf(allPages).owns(token) shouldBe false
    TestReads.as(allPages, mode, "ExampleUser").owns(readOf(allPages).at(None, 3)) shouldBe false
  }
