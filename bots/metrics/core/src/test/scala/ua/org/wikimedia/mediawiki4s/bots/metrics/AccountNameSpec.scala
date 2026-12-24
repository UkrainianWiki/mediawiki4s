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

  it should "be one name however its spaces are typed" in {
    for typed <- Vector("Example__User", "Example _User", "Example\u00A0User", " Example \t User_")
    do AccountName.normal(typed) shouldBe Some("Example User")
  }

  it should "be one name whether its letters are typed composed or not" in {
    AccountName.normal("Example\u0438\u0306") shouldBe Some("Example\u0439")
    AccountName.normal("\u0456\u0308 Example") shouldBe Some("\u0407 Example")
  }

  it should "begin with a capital as a wiki makes it, which Georgian names do not have" in {
    AccountName.normal("\u10DB\u10D0\u10D2 Example") shouldBe Some("\u10DB\u10D0\u10D2 Example")
    AccountName.normal("\u0457\u0436\u0430\u043A") shouldBe Some("\u0407\u0436\u0430\u043A")
  }

  it should "lose the direction marks of a pasted name" in {
    for mark <- Vector('\u200E', '\u200F', '\u202A', '\u202E', '\u2066', '\u2069') do
      AccountName.normal(s"${mark.toString}ExampleUser${mark.toString}") shouldBe
        Some("ExampleUser")
  }

  it should "lose the user prefix in any case, with the spaces around its colon" in {
    for typed <- Vector("user:exampleUser", "USER : ExampleUser", "User_:_ExampleUser") do
      AccountName.normal(typed) shouldBe Some("ExampleUser")
  }

  it should "lose the user prefix of a wiki's own language" in {
    for typed <- Vector(
        "Користувач:exampleUser",
        "КОРИСТУВАЧКА : ExampleUser",
        "Thành_viên:ExampleUser"
      )
    do AccountName.normal(typed) shouldBe Some("ExampleUser")
    AccountName.normal("Example:User") shouldBe Some("Example:User")
  }

  it should "be told from an IP address of version 6 that ends as one of version 4" in {
    for name <- Vector("0:0:0:0:0:ffff:192.0.2.1", "::ffff:192.0.2.1") do
      AccountName.isAddress(name) shouldBe true
    for name <- Vector("0:0:0:0:ffff:192.0.2.1", "0:0:0:0:0:0:ffff:192.0.2.1", "12:192.0.2.1") do
      AccountName.isAddress(name) shouldBe false
  }

  it should "be told from an IP address and a temporary account" in {
    for name <- Vector("192.0.2.1", "192.0.2.xxx", "2001:DB8:0:0:0:0:0:1", "2001:db8::1", "::1") do
      AccountName.isAddress(name) shouldBe true
      AccountName.isUnregistered(name) shouldBe true
    AccountName.isUnregistered("~2025-12345-67") shouldBe true
    for name <- Vector("ExampleUser", "12:30:45", "Example 192.0.2.1", "~Example", "Abe") do
      AccountName.isUnregistered(name) shouldBe false
  }
