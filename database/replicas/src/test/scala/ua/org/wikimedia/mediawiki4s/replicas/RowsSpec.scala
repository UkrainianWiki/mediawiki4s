package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.util.concurrent.atomic.AtomicInteger

class RowsSpec extends AnyFlatSpec with Matchers:

  /** Rows of `values`, which counts its runs and the rows read. */
  private class Source(values: Vector[Int]):
    val runs: AtomicInteger = AtomicInteger()
    val read: AtomicInteger = AtomicInteger()

    val rows: Rows[Int] = Rows: step =>
      runs.incrementAndGet(): Unit
      val before = read.get
      values.indexWhere: value =>
        read.incrementAndGet(): Unit
        !step(value)
      : Unit
      (read.get - before).toLong

  private def five(): Source = Source(Vector(1, 2, 3, 4, 5))

  "rows" should "run again at each call" in:
    val source = five()

    source.rows.toVector shouldBe Vector(1, 2, 3, 4, 5)
    source.rows.toVector shouldBe Vector(1, 2, 3, 4, 5)
    source.runs.get shouldBe 2

  it should "not run before they are asked" in:
    val source = five()
    source.rows.map(_ * 2): Unit

    source.runs.get shouldBe 0

  it should "ask for no row after those taken" in:
    val source = five()

    source.rows.take(2) shouldBe Vector(1, 2)
    source.read.get shouldBe 2
    source.rows.take(9) shouldBe Vector(1, 2, 3, 4, 5)

  it should "not run to take none" in:
    val source = five()

    source.rows.take(0) shouldBe Vector.empty
    source.rows.take(-1) shouldBe Vector.empty
    source.runs.get shouldBe 0

  it should "give foreach the count" in:
    val seen = Vector.newBuilder[Int]

    five().rows.foreach(seen += _) shouldBe 5L
    seen.result() shouldBe Vector(1, 2, 3, 4, 5)
    Source(Vector.empty).rows.foreach(_ => fail("a row")) shouldBe 0L

  it should "fold from the left" in:
    five().rows.foldLeft("")(_ + _) shouldBe "12345"

  it should "keep early stops through map" in:
    val source = five()

    source.rows.map(_ * 10).take(2) shouldBe Vector(10, 20)
    source.read.get shouldBe 2

  it should "pass a failure of the caller on as it is" in:
    val failure = IllegalStateException("made up")
    val source = five()

    the[IllegalStateException] thrownBy source.rows.foreach(_ => throw failure) shouldBe failure
    source.read.get shouldBe 1
