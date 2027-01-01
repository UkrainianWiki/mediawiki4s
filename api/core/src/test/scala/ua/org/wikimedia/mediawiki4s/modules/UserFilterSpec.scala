package ua.org.wikimedia.mediawiki4s.modules

import scala.compiletime.testing.typeCheckErrors

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class UserFilterSpec extends AnyFlatSpec with Matchers:

  "UserFilter" should "take a name or an actor where a list takes names, actors and ids" in {
    val kept: UserFilter[UserName | UserTarget.Actor | UserTarget.Id] =
      UserFilter.Only(UserName("ExampleUser"))
    val left: UserFilter[UserName | UserTarget.Actor | UserTarget.Id] =
      UserFilter.Except(UserTarget.Ip("192.0.2.1"))
    Vector(kept, left) shouldBe
      Vector(
        UserFilter.Only(UserName("ExampleUser")),
        UserFilter.Except(UserTarget.Ip("192.0.2.1"))
      )
  }

  it should "not take a range where a list takes no ranges" in {
    typeCheckErrors(
      "val f: UserFilter[UserName | UserTarget.Actor] = " +
        "UserFilter.Only(UserTarget.Range(\"192.0.2.0/24\"))"
    ) should not be empty
  }
