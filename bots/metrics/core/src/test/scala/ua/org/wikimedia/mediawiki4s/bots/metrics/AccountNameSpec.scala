package ua.org.wikimedia.mediawiki4s.bots.metrics

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class AccountNameSpec extends AnyFlatSpec with Matchers:

  "An account name" should "be written as the wiki writes it" in {
    AccountName.normal("exampleUser") shouldBe Some("ExampleUser")
    AccountName.normal("Example_User") shouldBe Some("Example User")
    AccountName.normal(" User:ExampleUser ") shouldBe Some("ExampleUser")
    AccountName.normal("  ") shouldBe None
    AccountName.normal("User:") shouldBe None
  }

  it should "keep a prefix in another language, which only a wiki tells" in {
    AccountName.normal("Benutzer:ExampleUser") shouldBe Some("Benutzer:ExampleUser")
  }

  it should "be told from an IP address and a temporary account" in {
    for name <- Vector("192.0.2.1", "192.0.2.xxx", "2001:DB8:0:0:0:0:0:1", "2001:db8::1", "::1") do
      AccountName.isAddress(name) shouldBe true
      AccountName.isUnregistered(name) shouldBe true
    AccountName.isUnregistered("~2025-12345-67") shouldBe true
    for name <- Vector("ExampleUser", "12:30:45", "Example 192.0.2.1", "~Example", "Abe") do
      AccountName.isUnregistered(name) shouldBe false
  }
