package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.lang.Boolean as JBoolean
import java.math.{BigDecimal, BigInteger}
import java.nio.charset.StandardCharsets.UTF_8
import java.sql.{ResultSet, SQLException}

class ResultRowSpec extends AnyFlatSpec with Matchers:

  private val Word = "Приклад"

  private def over(result: ResultSet): ResultRow = ResultRow(result, identity)

  private def row(values: AnyRef*): ResultRow =
    val result = FakeJdbc(_ => Vector.empty).result(Vector(values.toVector))
    result.next() shouldBe true
    over(result)

  private def usual(): ResultRow =
    row(Long.box(7001), Word.getBytes(UTF_8), FakeJdbc.Null, "20261225".getBytes(UTF_8))

  "a row" should "read a number, also from digits" in:
    val read = usual()

    read.size shouldBe 4
    read.long(0) shouldBe 7001L
    read.long(3) shouldBe 20261225L
    row("-5", BigDecimal("12")).long(0) shouldBe -5L
    row("-5", BigDecimal("12")).long(1) shouldBe 12L

  it should "read a flag, which the driver may give as a boolean, as 0 or 1" in:
    val read = row(JBoolean.TRUE, JBoolean.FALSE)

    read.long(0) shouldBe 1L
    read.long(1) shouldBe 0L

  it should "read text and bytes" in:
    val read = usual()

    read.text(1) shouldBe Word
    read.bytes(1) shouldBe Word.getBytes(UTF_8)
    read.text(0) shouldBe "7001"
    row(Word).bytes(0) shouldBe Word.getBytes(UTF_8)
    row(Word).text(0) shouldBe Word

  it should "say which values are NULL" in:
    val read = usual()

    Vector.tabulate(read.size)(read.isNull) shouldBe Vector(false, false, true, false)

  it should "have no number, text or bytes for NULL" in:
    val read = usual()

    a[NumberFormatException] should be thrownBy read.long(2)
    a[NoSuchElementException] should be thrownBy read.text(2)
    a[NoSuchElementException] should be thrownBy read.bytes(2)
    a[NoSuchElementException] should be thrownBy read.holds(2, Array.emptyByteArray)
    // A column whose type is a number's.
    val numbers = FakeJdbc(_ => Vector.empty).result(
      Vector(Vector(FakeJdbc.Null), Vector(Long.box(1)))
    )
    numbers.next() shouldBe true
    a[NumberFormatException] should be thrownBy over(numbers).long(0)

  it should "tell whether it holds some bytes" in:
    val read = usual()

    read.holds(1, Word.getBytes(UTF_8)) shouldBe true
    read.holds(1, "other".getBytes(UTF_8)) shouldBe false

  it should "keep values out of its messages" in:
    val large = BigInteger("18446744073709551615")
    val read = row("secret", "secret".getBytes(UTF_8), large)

    for column <- 0 until read.size do
      val refused = the[NumberFormatException] thrownBy read.long(column)
      refused.getMessage should (not include "secret" and not include large.toString)
      Option(refused.getCause) shouldBe None

  it should "give bytes that are not text unchanged" in:
    val raw = Array(0xff.toByte, 0x00.toByte)
    val read = row(raw)

    read.bytes(0) shouldBe raw
    read.holds(0, raw) shouldBe true

  it should "leave a failure that is not the value's to its caller" in:
    val failure = SQLException("made up", "08000")

    the[SQLException] thrownBy row(failure).long(0) shouldBe failure

  it should "refuse a column it has not" in:
    an[IndexOutOfBoundsException] should be thrownBy usual().text(4)
    an[IndexOutOfBoundsException] should be thrownBy usual().isNull(-1)
