package ua.org.wikimedia.mediawiki4s.query

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors

/** The compile-time gate of the named-tuple row: a 30-field selection nested in a list inside a
  * page row must type-check quickly and give short diagnostics.
  */
object Wide:
  val f01 = Fields.optional[Long]("f01")
  val f02 = Fields.required[Long]("f02")
  val f03 = Fields.optional[Instant]("f03")
  val f04 = Fields.optional[String]("f04")
  val f05 = Fields.optional[Long]("f05")
  val f06 = Fields.required[Long]("f06")
  val f07 = Fields.optional[Instant]("f07")
  val f08 = Fields.optional[String]("f08")
  val f09 = Fields.optional[Long]("f09")
  val f10 = Fields.required[Long]("f10")
  val f11 = Fields.optional[Instant]("f11")
  val f12 = Fields.optional[String]("f12")
  val f13 = Fields.optional[Long]("f13")
  val f14 = Fields.required[Long]("f14")
  val f15 = Fields.optional[Instant]("f15")
  val f16 = Fields.optional[String]("f16")
  val f17 = Fields.optional[Long]("f17")
  val f18 = Fields.required[Long]("f18")
  val f19 = Fields.optional[Instant]("f19")
  val f20 = Fields.optional[String]("f20")
  val f21 = Fields.optional[Long]("f21")
  val f22 = Fields.required[Long]("f22")
  val f23 = Fields.optional[Instant]("f23")
  val f24 = Fields.optional[String]("f24")
  val f25 = Fields.optional[Long]("f25")
  val f26 = Fields.required[Long]("f26")
  val f27 = Fields.optional[Instant]("f27")
  val f28 = Fields.optional[String]("f28")
  val f29 = Fields.optional[Long]("f29")
  val f30 = Fields.required[Long]("f30")

  val all =
    f01 ++ f02 ++ f03 ++ f04 ++ f05 ++ f06 ++ f07 ++ f08 ++ f09 ++ f10 ++ f11 ++ f12 ++ f13 ++ f14 ++ f15 ++ f16 ++ f17 ++ f18 ++ f19 ++ f20 ++ f21 ++ f22 ++ f23 ++ f24 ++ f25 ++ f26 ++ f27 ++ f28 ++ f29 ++ f30

  val page = Fields.required[String]("title", Gate.Always) ++
    Fields.computed("revisions", Gate.Always)(p =>
      p("revisions").arr.iterator.map(r => all.decode(r.obj)).toVector
    )

class FieldsGateSpec extends AnyFlatSpec with Matchers:

  private val json = ujson.Obj(
    "title" -> "Example",
    "revisions" -> ujson.Arr(
      ujson.Obj(
        "f02" -> 2,
        "f06" -> 1,
        "f10" -> 1,
        "f14" -> 1,
        "f18" -> 1,
        "f22" -> 1,
        "f26" -> 1,
        "f30" -> 30,
        "f04" -> "four"
      )
    )
  )

  "a 30-field selection in a list inside a page row" should "decode with every field typed" in {
    val r = Wide.page.decode(json).revisions.head
    val a: Long = r.f02
    val b: Option[String] = r.f04
    val c: Option[Instant] = r.f03
    val d: Long = r.f30
    (a, b, c, d) shouldBe (2L, Some("four"), None, 30L)
  }

  it should "reject a field outside the selection in at most 12 lines" in {
    val e = typeCheckErrors("Wide.page.decode(ujson.Obj()).revisions.head.f31")
    e should have size 1
    e.head.message should startWith("value f31 is not a member of")
    e.head.message.linesIterator.size should be <= 12
  }

  it should "name a field selected twice" in {
    typeCheckErrors("Wide.all ++ Wide.f07").map(_.message) shouldBe List(
      "selected twice: f07. A field or prop may be selected once."
    )
  }
