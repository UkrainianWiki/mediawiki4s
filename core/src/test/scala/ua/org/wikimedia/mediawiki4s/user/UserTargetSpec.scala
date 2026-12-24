package ua.org.wikimedia.mediawiki4s.user

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.id.UserId

class UserTargetSpec extends AnyFlatSpec with Matchers:

  "UserName" should "read an underscore as a space and fold nothing else" in {
    UserName("Example_User") shouldBe UserName("Example User")
    UserName("Example_User").value shouldBe "Example User"
    UserName("ExampleUser") should not be UserName("exampleUser")
    Map(UserName("Example_User") -> 1).get(UserName("Example User")) shouldBe Some(1)
    UserName("Example_User_2").value shouldBe "Example User 2"
  }

  it should "compare with a user name only" in {
    typeCheckErrors("""UserName("ExampleUser") == "ExampleUser"""") should not be empty
  }

  "UserTarget.wire" should "write each form as a user parameter takes it" in {
    UserTarget.wire(UserName("Example_User")) shouldBe "Example User"
    UserTarget.Name(UserName("ExampleUser")).wire shouldBe "ExampleUser"
    UserTarget.Temp(UserName("~2026-12345-6")).wire shouldBe "~2026-12345-6"
    UserTarget.Ip("192.0.2.5").wire shouldBe "192.0.2.5"
    UserTarget.Interwiki("imported>Example").wire shouldBe "imported>Example"
    UserTarget.Range("192.0.2.0/24").wire shouldBe "192.0.2.0/24"
    UserTarget.Id(UserId(1001)).wire shouldBe "#1001"
    UserTarget.wire(UserTarget.Id(UserId(1001))) shouldBe "#1001"
  }

  "UserTarget.Ip.parse" should "take IPv4 and IPv6 addresses and nothing else" in {
    UserTarget.Ip.parse("192.0.2.5") shouldBe Some(UserTarget.Ip("192.0.2.5"))
    UserTarget.Ip.parse("2001:db8::1") shouldBe Some(UserTarget.Ip("2001:db8::1"))
    UserTarget.Ip.parse("2001:DB8:0:0:0:0:0:1").isDefined shouldBe true
    UserTarget.Ip.parse("::1").isDefined shouldBe true
    UserTarget.Ip.parse("2001:db8::").isDefined shouldBe true
    Seq(
      "192.0.2.256",
      "192.0.2",
      "ExampleUser",
      "example.org",
      "2001:db8::1::2",
      "192.0.2.0/24",
      "",
      "1:2:3:4:5:6:7:8:9",
      "1:2:3:4:5:6:7::8",
      "2001:db8::12345"
    ).map(UserTarget.Ip.parse) shouldBe Seq.fill(10)(None)
  }

  "UserTarget.Range.parse" should "take an address with a prefix within its size" in {
    UserTarget.Range.parse("192.0.2.0/24") shouldBe Some(UserTarget.Range("192.0.2.0/24"))
    UserTarget.Range.parse("2001:db8::/32").isDefined shouldBe true
    Seq(
      "192.0.2.0/33",
      "2001:db8::/129",
      "192.0.2.0",
      "192.0.2.0/",
      "ExampleUser/24",
      "192.0.2.0/2a"
    )
      .map(UserTarget.Range.parse) shouldBe Seq.fill(6)(None)
  }

  "UserTarget.parse" should "tell the forms apart by MediaWiki's rule, a name otherwise" in {
    UserTarget.parse("#7") shouldBe UserTarget.Id(UserId(7))
    UserTarget.parse("192.0.2.0/24") shouldBe UserTarget.Range("192.0.2.0/24")
    UserTarget.parse("2001:db8::/32") shouldBe UserTarget.Range("2001:db8::/32")
    UserTarget.parse("192.0.2.5") shouldBe UserTarget.Ip("192.0.2.5")
    UserTarget.parse("2001:db8::1") shouldBe UserTarget.Ip("2001:db8::1")
    UserTarget.parse("imported>Example") shouldBe UserTarget.Interwiki("imported>Example")
    UserTarget.parse("Example_User") shouldBe UserTarget.Name(UserName("Example User"))
    UserTarget.parse("~2026-12345-6") shouldBe UserTarget.Name(UserName("~2026-12345-6"))
  }

  it should "read a text that only looks like another form as a name" in {
    UserTarget.parse("#") shouldBe UserTarget.Name(UserName("#"))
    UserTarget.parse("#7a") shouldBe UserTarget.Name(UserName("#7a"))
    UserTarget.parse("#99999999999999999999") shouldBe UserTarget.Name(
      UserName("#99999999999999999999")
    )
    UserTarget.parse("192.0.2.256") shouldBe UserTarget.Name(UserName("192.0.2.256"))
    UserTarget.parse("192.0.2.0/33") shouldBe UserTarget.Name(UserName("192.0.2.0/33"))
  }

  "UserTarget.Actor.parse" should "give an actor, and nothing for a range or an id" in {
    UserTarget.Actor.parse("192.0.2.5") shouldBe Some(UserTarget.Ip("192.0.2.5"))
    UserTarget.Actor.parse("Example_User") shouldBe Some(UserTarget.Name(UserName("Example User")))
    UserTarget.Actor.parse("imported>Example") shouldBe Some(
      UserTarget.Interwiki("imported>Example")
    )
    UserTarget.Actor.parse("192.0.2.0/24") shouldBe None
    UserTarget.Actor.parse("#7") shouldBe None
  }

  "Actor.account" should "give the name of an account only" in {
    UserTarget.Name(UserName("ExampleUser")).account shouldBe Some(UserName("ExampleUser"))
    UserTarget.Temp(UserName("~2026-12345-6")).account shouldBe Some(UserName("~2026-12345-6"))
    UserTarget.Ip("192.0.2.5").account shouldBe None
    UserTarget.Interwiki("imported>Example").account shouldBe None
  }
