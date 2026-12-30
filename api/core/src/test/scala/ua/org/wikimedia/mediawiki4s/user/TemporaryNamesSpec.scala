package ua.org.wikimedia.mediawiki4s.user

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class TemporaryNamesSpec extends AnyFlatSpec with Matchers:

  private def matches(patterns: String*)(name: String): Boolean =
    TemporaryNames(patterns.toVector).matches(UserName(name))

  "A temporary account's name" should "begin as the wiki's pattern does" in {
    val wikimedia = matches("~2$1")
    wikimedia("~2025-12345-67") shouldBe true
    wikimedia("~2") shouldBe true
    for name <- Vector("ExampleUser", "~Example", "~1", "2025-12345", "Example ~2025-1") do
      wikimedia(name) shouldBe false
  }

  it should "end as the pattern does too, without counting a character twice" in {
    val wiki = matches("*Unregistered $1*")
    wiki("*Unregistered 5*") shouldBe true
    wiki("*Unregistered 5") shouldBe false
    matches("ab$1ba")("aba") shouldBe false
    matches("ab$1ba")("abba") shouldBe true
  }

  it should "match any of several patterns, one of an earlier year too" in {
    val wiki = matches("~2$1", "*$1")
    wiki("~2025-1") shouldBe true
    wiki("*Example") shouldBe true
    wiki("Example") shouldBe false
  }

  it should "be nobody's without a pattern, and with one that MediaWiki refuses" in {
    TemporaryNames.None.matches(UserName("~2025-1")) shouldBe false
    matches("~2")("~2") shouldBe false
  }
