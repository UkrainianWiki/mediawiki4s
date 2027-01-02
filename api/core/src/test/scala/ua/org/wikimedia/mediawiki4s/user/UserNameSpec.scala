package ua.org.wikimedia.mediawiki4s.user

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, SiteInfo, TitleCodec}

class UserNameSpec extends AnyFlatSpec with Matchers:

  private def typed(text: String): Option[String] = UserName.typed(text).map(_.value)

  "A typed name" should "be written as the wiki writes it" in {
    typed("exampleUser") shouldBe Some("ExampleUser")
    typed("Example_User") shouldBe Some("Example User")
    typed(" User:ExampleUser ") shouldBe Some("ExampleUser")
    typed("  ") shouldBe None
    typed("User:") shouldBe None
  }

  it should "be one name however its spaces are typed" in {
    for text <- Vector("Example__User", "Example _User", "Example\u00A0User", " Example \t User_")
    do typed(text) shouldBe Some("Example User")
  }

  it should "be one name whether its letters are typed composed or not" in {
    typed("Example\u0438\u0306") shouldBe Some("Example\u0439")
    typed("\u0456\u0308 Example") shouldBe Some("\u0407 Example")
  }

  it should "begin with a capital as a wiki makes it, which Georgian names do not have" in {
    typed("\u10DB\u10D0\u10D2 Example") shouldBe Some("\u10DB\u10D0\u10D2 Example")
    typed("\u0457\u0436\u0430\u043A") shouldBe Some("\u0407\u0436\u0430\u043A")
  }

  it should "lose the direction marks of a pasted name" in {
    for mark <- Vector('\u200E', '\u200F', '\u202A', '\u202E', '\u2066', '\u2069') do
      typed(s"${mark.toString}ExampleUser${mark.toString}") shouldBe Some("ExampleUser")
  }

  it should "lose the canonical prefix in any case, with the spaces around its colon" in {
    for text <- Vector("user:exampleUser", "USER : ExampleUser", "User_:_ExampleUser") do
      typed(text) shouldBe Some("ExampleUser")
    typed("Example:User") shouldBe Some("Example:User")
    typed("Користувач:ExampleUser") shouldBe Some("Користувач:ExampleUser")
  }

  it should "begin as a wiki writes it" in {
    for (asked, name) <- Vector("ßx" -> "ßx", "ǆx" -> "ǅx", "აx" -> "აx", "ix" -> "Ix") do
      UserName.typed(asked).map(_.value) shouldBe Some(name)
  }

  it should "lose a wiki's own prefix by that wiki's codec, those for a gender too" in {
    val user =
      NamespaceInfo(Namespace.User, "Користувач", Some("User"), NamespaceInfo.Case.FirstLetter)
    val talk = NamespaceInfo(
      Namespace.UserTalk,
      "Обговорення користувача",
      Some("User talk"),
      NamespaceInfo.Case.FirstLetter
    )
    val codec = TitleCodec(
      Vector(user, talk),
      Vector(SiteInfo.NamespaceAlias(Namespace.User, "Користувачка"))
    )
    for text <- Vector(
        "Користувач:exampleUser",
        "КОРИСТУВАЧКА : ExampleUser",
        "user:ExampleUser",
        "ExampleUser"
      )
    do codec.userName(text).map(_.value) shouldBe Some("ExampleUser")
    codec.userName("Benutzer:ExampleUser").map(_.value) shouldBe Some("Benutzer:ExampleUser")
    codec.userName("User talk:ExampleUser").map(_.value) shouldBe Some("User talk:ExampleUser")
    codec.userName("Користувач:") shouldBe None
  }

  "A name" should "be told from an IP address of version 6 that ends as one of version 4" in {
    for name <- Vector("0:0:0:0:0:ffff:192.0.2.1", "::ffff:192.0.2.1") do
      UserTarget.Ip.isLike(name) shouldBe true
    for name <- Vector("0:0:0:0:ffff:192.0.2.1", "0:0:0:0:0:0:ffff:192.0.2.1", "12:192.0.2.1") do
      UserTarget.Ip.isLike(name) shouldBe false
  }

  it should "be told from an IP address, one with its end hidden too" in {
    for name <- Vector("192.0.2.1", "192.0.2.xxx", "2001:DB8:0:0:0:0:0:1", "2001:db8::1", "::1") do
      UserTarget.Ip.isLike(name) shouldBe true
    for name <- Vector("ExampleUser", "12:30:45", "Example 192.0.2.1", "~2025-12345-67", "Abe") do
      UserTarget.Ip.isLike(name) shouldBe false
  }

  "A name that is valid on any wiki" should "be one that MediaWiki reads as an account's" in {
    for text <- Vector(
        "ExampleUser",
        "Example User",
        "~2027-1",
        "Example.org",
        "12-34",
        "2011-12",
        "1.5-2",
        "A" * 85
      )
    do withClue(text)(UserName.isValidAnywhere(text) shouldBe true)
  }

  it should "be no address, no range and no text that a title or a name cannot hold" in {
    val refused = Vector(
      "",
      "192.0.2.1",
      "192.0.2.xxx",
      "_192.0.2.1_",
      " 2001:DB8::1",
      "_192.0.2.1-192.0.2.9 ",
      " . ",
      "_ _",
      "300.300.300.300",
      "2001:DB8::1",
      "192.0.2.0/24",
      "192.0.2.1-192.0.2.9",
      "300.300.300.300-192.0.2.xxx",
      "Old/name",
      "Example#1",
      "en>Example",
      "Example|User",
      "Example%41",
      "Example&amp;",
      "Example~~~",
      "..",
      "Example\u0085",
      "Example\u200BUser",
      "Example\uE000",
      "Example\uFFFD"
    )
    for text <- refused do withClue(text)(UserName.isValidAnywhere(text) shouldBe false)
  }

  it should "hold no colon, which may end a namespace or another wiki's prefix, and 85 bytes" in {
    UserName.isValidAnywhere("Example: User") shouldBe false
    UserName.isValidAnywhere("A" * 86) shouldBe false
    UserName.isValidAnywhere("\u0416" * 43) shouldBe false
  }
