package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.session.RateLimit
import ua.org.wikimedia.mediawiki4s.session.UserInfo
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class WhoAmISpec extends AnyFlatSpec with Matchers:

  private val admin = UserInfo(
    id = Some(UserId(7)),
    user = UserTarget.Name(UserName("ExampleBot")),
    groups = Set("user", "*", "bot"),
    rights = Set("read", "edit", "apihighlimits"),
    rateLimits = Map(
      "move" -> Map("user" -> RateLimit(8, 60)),
      "edit" -> Map("user" -> RateLimit(90, 60), "ip" -> RateLimit(8, 60))
    )
  )

  "WhoAmI.lines" should "show the account, its sorted groups, rights and rate limits, high limits" in {
    WhoAmI.lines(admin) shouldBe Vector(
      "name: ExampleBot",
      "id: 7",
      "anonymous: no",
      "groups: *, bot, user",
      "rights: apihighlimits, edit, read",
      "rate limits: edit: ip 8/60s",
      "             edit: user 90/60s",
      "             move: user 8/60s",
      "high limits: yes (500)"
    )
  }

  it should "show the anonymous view: no groups' rights beyond its own, no limits, low limits" in {
    val anonymous = UserInfo(None, UserTarget.Ip("192.0.2.1"), Set("*"), Set("read"), Map.empty)
    WhoAmI.lines(anonymous) shouldBe Vector(
      "name: 192.0.2.1",
      "id: none",
      "anonymous: yes",
      "groups: *",
      "rights: read",
      "rate limits: none",
      "high limits: no (50)"
    )
  }

  it should "say none for no groups and no rights" in {
    val bare = UserInfo(
      Some(UserId(3)),
      UserTarget.Name(UserName("ExampleUser")),
      Set.empty,
      Set.empty,
      Map.empty
    )
    WhoAmI
      .lines(bare)
      .filter(line => line.startsWith("groups") || line.startsWith("rights")) shouldBe
      Vector("groups: none", "rights: none")
    WhoAmI.lines(bare) should contain("id: 3")
  }

  it should "wrap the rights to the width, the following lines under the first" in {
    val rights = (1 to 30).map(n => f"right$n%02d").toSet
    val lines = WhoAmI.lines(admin.copy(rights = rights), 40)
    val shown = lines.dropWhile(!_.startsWith("rights: ")).takeWhile(!_.startsWith("rate"))
    shown.size should be > 1
    every(shown.map(_.length)) should be <= 40
    every(shown.tail) should startWith("        right")
    shown.mkString(" ").split("[ ,]+").filter(_.matches("right[0-9]+")).toVector shouldBe
      rights.toVector.sorted
  }
