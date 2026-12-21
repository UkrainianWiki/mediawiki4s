package ua.org.wikimedia.mediawiki4s.pageviews

import java.nio.charset.StandardCharsets.UTF_8

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class Bzip2Spec extends AnyFlatSpec with Matchers:

  private val lines = DumpBytes.rows("xx.example", 20000)
  private val text = lines.mkString("", "\n", "\n")
  private val file = DumpBytes.bzip2(lines)

  private def cut(bytes: Array[Byte], chunk: Int): (Bzip2.Cutter, Vector[Bzip2.Block]) =
    bytes.grouped(chunk).foldLeft((Bzip2.Cutter.start, Vector.empty[Bzip2.Block])) {
      case ((cutter, blocks), next) =>
        val (after, found) = cutter.next(next)
        (after, blocks ++ found)
    }

  private def decoded(blocks: Vector[Bzip2.Block]) =
    String(blocks.flatMap(_.data).toArray, UTF_8)

  "Cutter" should "give back the whole file whatever the size of the chunks" in {
    for size <- Vector(file.length, 100000, 65537, 4099) do
      val (cutter, blocks) = cut(file, size)
      blocks.size should be > 5
      cutter.insideBlock shouldBe false
      decoded(blocks) shouldBe text
  }

  it should "read across two streams in one file" in {
    decoded(cut(file ++ file, 100000) match { case (_, blocks) => blocks }) shouldBe text + text
  }

  it should "find whole blocks from any byte" in {
    val (_, blocks) = cut(file.drop(file.length / 2), 50000)
    text should endWith(decoded(blocks))
    blocks should not be empty
  }

  it should "say that a cut file ends inside a block" in {
    val (cutter, _) = cut(file.dropRight(1000), 100000)
    cutter.insideBlock shouldBe true
  }

  "decode" should "refuse a damaged block" in {
    val broken = file.clone()
    broken(file.length / 20) = (broken(file.length / 20) ^ 0x10).toByte
    a[PageviewsError.Damaged] should be thrownBy decoded(cut(broken, 100000) match {
      case (_, blocks) => blocks
    })
  }
