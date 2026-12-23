package ua.org.wikimedia.mediawiki4s.id

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.Fields
import scala.compiletime.testing.typeCheckErrors

class LogIdSpec extends AnyFlatSpec with Matchers:

  "LogId" should "hold its number" in {
    LogId(7001).value shouldBe 7001L
  }

  it should "read and write the number" in {
    upickle.default.write(LogId(7001)) shouldBe "7001"
    upickle.default.read[LogId]("7001") shouldBe LogId(7001)
  }

  it should "sort as its number" in {
    Vector(LogId(3), LogId(1)).sorted shouldBe Vector(LogId(1), LogId(3))
  }

  it should "not be taken for a Long, nor for another id" in {
    typeCheckErrors("val n: Long = LogId(5)") should not be empty
    typeCheckErrors("val l: LogId = 1L") should not be empty
    typeCheckErrors("val l: LogId = RevisionId(1)") should not be empty
    typeCheckErrors("val r: RevisionId = LogId(1)") should not be empty
  }

  it should "compare with a log id only" in {
    typeCheckErrors("LogId(1) == LogId(1)") shouldBe empty
    typeCheckErrors("LogId(1) == RevisionId(1)") should not be empty
    typeCheckErrors("LogId(1) == 1L") should not be empty
    typeCheckErrors("LogId(1) == PageId(1)") should not be empty
  }

  it should "match by its number in a pattern" in {
    val matched = LogId(5) match
      case LogId(5L) => true
      case _         => false
    matched shouldBe true
  }

  "optionalId" should "read a log id as a LogId, and 0 as none" in {
    val field = Fields.optionalId[LogId]("logid")
    field.decode(ujson.Obj("logid" -> 7001)).logid shouldBe Some(LogId(7001))
    field.decode(ujson.Obj("logid" -> 0)).logid shouldBe None
    field.decode(ujson.Obj()).logid shouldBe None
  }
