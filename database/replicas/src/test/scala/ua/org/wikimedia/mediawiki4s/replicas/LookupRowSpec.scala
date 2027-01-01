package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.sql.SQLException
import java.time.Instant

class LookupRowSpec extends AnyFlatSpec with Matchers:

  import FakeReplicas.text

  private val About = "the made-up rows"

  /** What `read` gives of a row that has `value` in its second column, `second`. */
  private def reading[A](value: AnyRef)(read: LookupRow => A): A =
    val result = FakeJdbc(_ => Vector.empty).result(Vector(Vector(Long.box(1), value)))
    result.next() shouldBe true
    val row = ResultRow(result, _ => ReplicaError.Lost(About))
    read(LookupRow(row, About, Vector("first", "second")))

  "a lookup's row" should "read its values" in:
    reading(Long.box(7))(_.long(1)) shouldBe 7L
    reading(text("Приклад"))(_.text(1)) shouldBe "Приклад"
    reading(text("ab"))(_.bytes(1)) shouldBe Array[Byte]('a', 'b')
    reading(text("ab"))(_.holds(1, Array[Byte]('a', 'b'))) shouldBe true
    reading(text("20260102030405"))(_.time(1)) shouldBe Instant.parse("2026-01-02T03:04:05Z")
    reading(Long.box(0))(_.flag(1)) shouldBe false
    reading(Long.box(1))(_.flag(1)) shouldBe true
    reading(text("ab"))(_.size) shouldBe 2
    reading(Long.box(7))(_.parsed(1)(_.toIntOption)) shouldBe 7

  it should "read a NULL as none only where it is asked to" in:
    reading(FakeJdbc.Null)(_.optional(1)(_.long(_))) shouldBe None
    reading(Long.box(7))(_.optional(1)(_.long(_))) shouldBe Some(7L)

  it should "name the column of a value that does not read, and not the value" in:
    val unread = Vector[LookupRow => Any](
      _.long(1),
      _.time(1),
      _.flag(1),
      _.optional(1)(_.time(_)),
      _.parsed(1)(_.toIntOption)
    )
    val none = Vector[LookupRow => Any](_.text(1), _.bytes(1), _.holds(1, Array.emptyByteArray))
    val failures = unread.map(read => the[ReplicaError] thrownBy reading(text("secret"))(read)) ++
      none.map(read => the[ReplicaError] thrownBy reading(FakeJdbc.Null)(read))

    failures.distinct shouldBe Vector(ReplicaError.Unreadable(About, "second"))
    failures.foreach(failure => Option(failure.getCause) shouldBe None)
    failures.head.getMessage should not include "secret"

  it should "keep the driver's failure" in:
    the[ReplicaError] thrownBy
      reading(SQLException("secret", "08S01", -1))(_.long(1)) shouldBe ReplicaError.Lost(About)
