package ua.org.wikimedia.mediawiki4s.model

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import upickle.default._

class CategoryMembersSpec extends AnyFlatSpec with Matchers {

  "CategoryMember" should "parse from a JSON object" in {
    val json = """{"pageid": 42, "ns": 0, "title": "TestPage"}"""
    val result = read[CategoryMember](json)
    result shouldBe CategoryMember(42, 0, "TestPage")
  }
}
