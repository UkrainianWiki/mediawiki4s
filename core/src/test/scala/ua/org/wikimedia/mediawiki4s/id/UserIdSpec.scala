package ua.org.wikimedia.mediawiki4s.id

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.Fields
import scala.compiletime.testing.typeCheckErrors

class UserIdSpec extends AnyFlatSpec with Matchers:

  "UserId and GlobalUserId" should "hold their number" in {
    UserId(1001).value shouldBe 1001L
    GlobalUserId(7001).value shouldBe 7001L
  }

  they should "read and write the number" in {
    upickle.default.write(UserId(1001)) shouldBe "1001"
    upickle.default.read[UserId]("1001") shouldBe UserId(1001)
    upickle.default.write(GlobalUserId(7001)) shouldBe "7001"
    upickle.default.read[GlobalUserId]("7001") shouldBe GlobalUserId(7001)
  }

  they should "sort as their numbers" in {
    Vector(UserId(3), UserId(1)).sorted shouldBe Vector(UserId(1), UserId(3))
    Vector(GlobalUserId(3), GlobalUserId(1)).sorted shouldBe
      Vector(GlobalUserId(1), GlobalUserId(3))
  }

  they should "not be taken for a Long, nor for each other" in {
    typeCheckErrors("val n: Long = UserId(5)") should not be empty
    typeCheckErrors("val u: UserId = 1L") should not be empty
    typeCheckErrors("val g: GlobalUserId = 1L") should not be empty
    typeCheckErrors("val g: GlobalUserId = UserId(1)") should not be empty
    typeCheckErrors("val u: UserId = GlobalUserId(1)") should not be empty
  }

  they should "compare with their own type only" in {
    typeCheckErrors("UserId(1) == UserId(1)") shouldBe empty
    typeCheckErrors("GlobalUserId(1) == GlobalUserId(1)") shouldBe empty
    typeCheckErrors("UserId(1) == GlobalUserId(1)") should not be empty
    typeCheckErrors("UserId(1) == 1L") should not be empty
    typeCheckErrors("GlobalUserId(1) == 1L") should not be empty
    typeCheckErrors("UserId(1) == PageId(1)") should not be empty
    typeCheckErrors("GlobalUserId(1) != PageId(1)") should not be empty
  }

  they should "match by their number in a pattern" in {
    val user = UserId(5) match
      case UserId(5L) => true
      case _          => false
    val global = GlobalUserId(7001) match
      case GlobalUserId(7001L) => true
      case _                   => false
    (user, global) shouldBe (true, true)
  }

  "optionalId" should "read a user id as a UserId, and 0 as none" in {
    val field = Fields.optionalId[UserId]("userid")
    field.decode(ujson.Obj("userid" -> 1001)).userid shouldBe Some(UserId(1001))
    field.decode(ujson.Obj("userid" -> 0)).userid shouldBe None
    field.decode(ujson.Obj()).userid shouldBe None
  }

  it should "read a global user id the same way, as a GlobalUserId" in {
    val field = Fields.optionalId[GlobalUserId]("id")
    field.decode(ujson.Obj("id" -> 7001)).id shouldBe Some(GlobalUserId(7001))
    field.decode(ujson.Obj("id" -> 0)).id shouldBe None
    field.decode(ujson.Obj()).id shouldBe None
  }
