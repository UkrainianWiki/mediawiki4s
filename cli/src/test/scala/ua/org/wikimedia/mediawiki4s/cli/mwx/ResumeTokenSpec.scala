package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.Continuation

class ResumeTokenSpec extends AnyFlatSpec with Matchers with EitherValues:

  "ResumeToken" should "encode as compact JSON of its continue object and its skip" in {
    ResumeToken(ujson.Obj("apcontinue" -> "B", "continue" -> "-||"), 3).encode shouldBe
      """{"continue":{"apcontinue":"B","continue":"-||"},"skip":3}"""
    ResumeToken(ujson.Obj(), 0).encode shouldBe """{"continue":{},"skip":0}"""
  }

  it should "decode what it encodes" in {
    val token = ResumeToken(ujson.Obj("apcontinue" -> "O'Brien \"x\" ü", "continue" -> "-||"), 7)
    ResumeToken.decode(token.encode).value shouldBe token
  }

  it should "be made from a continuation with its keys in order" in {
    val continuation = Continuation(Map("continue" -> "-||", "apcontinue" -> "B"))
    ResumeToken.at(Some(continuation), 2).encode shouldBe
      """{"continue":{"apcontinue":"B","continue":"-||"},"skip":2}"""
    ResumeToken.at(None, 0) shouldBe ResumeToken(ujson.Obj(), 0)
    ResumeToken.at(Some(continuation), 0).continuation shouldBe Some(continuation)
    ResumeToken(ujson.Obj(), 0).continuation shouldBe None
  }

  it should "refuse text that is not a token without showing it" in {
    val secretLooking = "s3cr3t-looking"
    val refused = Vector(
      s"not json $secretLooking",
      s"""["$secretLooking"]""",
      s"""{"continue":{},"skip":0,"extra":"$secretLooking"}""",
      s"""{"continue":"$secretLooking","skip":0}""",
      s"""{"continue":{"a":1},"skip":0,"x":"$secretLooking"}""",
      s"""{"continue":{"a":{"b":"$secretLooking"}},"skip":0}""",
      """{"continue":{},"skip":-1}""",
      """{"continue":{},"skip":1.5}""",
      """{"continue":{},"skip":"1"}""",
      """{"continue":{}}"""
    )
    refused.foreach { text =>
      val error = ResumeToken.decode(text).left.value
      error.render should not include secretLooking
      error.render should include("resume")
    }
  }

  it should "say what is wrong with the continue object and the skip" in {
    ResumeToken.decode("""{"continue":[],"skip":0}""").left.value.message shouldBe
      "the resume token's continue must be an object of strings, as a read prints it"
    ResumeToken.decode("""{"continue":{},"skip":-2}""").left.value.message shouldBe
      "the resume token's skip must be a whole number of rows, 0 or more"
  }

  it should "refuse a continue that names a parameter holding a secret, without showing it" in {
    Vector("lgpassword", "csrftoken", "retype").foreach { key =>
      val error = ResumeToken.decode(s"""{"continue":{"$key":"Zq9"},"skip":0}""").left.value
      error.render should not include "Zq9"
      error.render should not include key
      error.message should include("secret")
    }
  }
