package ua.org.wikimedia.mediawiki4s.dumps

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Random

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class Bzip2Spec extends AnyFlatSpec with Matchers:

  private val text = madeUpText(1, 20000)
  private val file = bzip2(text)

  /** Lines that compress badly, as many as asked. */
  private def madeUpText(seed: Int, count: Int): String =
    val random = Random(seed)
    Vector
      .tabulate(count)(i => s"Приклад_${random.alphanumeric.take(20).mkString} $i\n")
      .mkString

  /** One stream with blocks of 100 kB, so that a small file has many. */
  private def bzip2(text: String): Array[Byte] =
    val bytes = ByteArrayOutputStream()
    val out = BZip2CompressorOutputStream(bytes, 1)
    out.write(text.getBytes(UTF_8))
    out.close()
    bytes.toByteArray

  /** The cutter after the chunks of a whole file, and every block, the one that the file's end
    * closes too.
    */
  private def feed(chunks: Seq[Array[Byte]]): (Bzip2.Cutter, Vector[Bzip2.Block]) =
    val (cutter, blocks) =
      chunks.foldLeft((Bzip2.Cutter.start, Vector.empty[Bzip2.Block])) {
        case ((before, found), next) =>
          val (after, more) = before.next(next)
          (after, found ++ more)
      }
    (cutter, blocks ++ cutter.end)

  private def cut(bytes: Array[Byte], chunk: Int): (Bzip2.Cutter, Vector[Bzip2.Block]) =
    feed(bytes.grouped(chunk).toVector)

  private def places(blocks: Vector[Bzip2.Block]): Vector[(Long, Long)] =
    blocks.map(block => (block.from, block.until))

  /** Where the file's trailer starts. */
  private def trailerOf(bytes: Array[Byte]): Long =
    Bzip2.marks(bytes).filterNot(_.isBlock).map(_.at).last

  private def blocksOf(bytes: Array[Byte]): Vector[Bzip2.Block] =
    val (_, blocks) = cut(bytes, 100000)
    blocks

  private def decoded(blocks: Vector[Bzip2.Block]): String =
    String(
      blocks.flatMap(block => block.data.getOrElse(fail("a block did not unpack"))).toArray,
      UTF_8
    )

  private def textOf(data: Option[Array[Byte]]): Option[String] = data.map(String(_, UTF_8))

  /** The two blocks that a cut at the bit `at` of the file, inside `block`, would give. */
  private def halves(block: Bzip2.Block, at: Long): (Bzip2.Block, Bzip2.Block) =
    val start = block.from / 8
    def part(from: Long, until: Long) =
      val bytes = block.bytes.slice((from / 8 - start).toInt, ((until + 7) / 8 - start).toInt)
      Bzip2.Block(bytes, from, until)
    (part(block.from, at), part(at, block.until))

  private def plant(bytes: Array[Byte], mark: Bzip2.Mark): Unit =
    val value = if mark.isBlock then 0x314159265359L else 0x177245385090L
    (0 until 48).foreach { i =>
      val at = mark.at + i
      val index = (at / 8).toInt
      val one = 0x80 >> (at % 8).toInt
      bytes(index) =
        if ((value >> (47 - i)) & 1L) == 1L then (bytes(index) | one).toByte
        else (bytes(index) & ~one).toByte
    }

  "marks" should "find a mark at any bit, the first and the last possible one too" in {
    val bytes = new Array[Byte](1024 * 1024)
    Random(7).nextBytes(bytes)
    val inside = Vector.tabulate(16)(i => Bzip2.Mark((i + 1) * 8000L + i % 8, isBlock = i < 8))
    val planted =
      Bzip2.Mark(0, isBlock = true) +: inside :+
        Bzip2.Mark(bytes.length * 8L - 48, isBlock = false)
    planted.foreach(plant(bytes, _))

    Bzip2.marks(bytes) shouldBe planted
  }

  it should "find none in fewer bytes than a mark has" in {
    val bytes = new Array[Byte](6)
    plant(bytes, Bzip2.Mark(0, isBlock = true))

    Bzip2.marks(bytes) shouldBe Vector(Bzip2.Mark(0, isBlock = true))
    Bzip2.marks(bytes.take(5)) shouldBe empty
  }

  "Cutter" should "give back the whole file whatever the size of the chunks" in {
    for size <- Vector(file.length, 100000, 65537, 4099) do
      val (cutter, blocks) = cut(file, size)
      blocks.size should be > 5
      cutter.insideBlock shouldBe false
      decoded(blocks) shouldBe text
  }

  it should "say where each block lies in the file, and hold no more than it" in {
    val blocks = blocksOf(file)

    for (block, after) <- blocks.zip(blocks.drop(1)) do block.until shouldBe after.from
    for block <- blocks do block.bytes.length.toLong shouldBe (block.until + 7) / 8 - block.from / 8
  }

  it should "read across two streams in one file" in {
    decoded(blocksOf(file ++ file)) shouldBe text + text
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

  it should "be finished when a stream's trailer was the last mark" in {
    for size <- Vector(file.length, file.length - 3, 4099, 7) do
      val (cutter, _) = cut(file, size)
      cutter.finished shouldBe true
    val (two, _) = cut(file ++ file, 100000)
    two.finished shouldBe true
  }

  it should "not be finished before the trailer" in {
    Bzip2.Cutter.start.finished shouldBe false
    // The trailer is the last 10 or 11 bytes: its mark, a checksum and the padding.
    for dropped <- Vector(11, 1000) do
      val (cutter, _) = cut(file.dropRight(dropped), 100000)
      cutter.finished shouldBe false
  }

  it should "leave an end mark that is none inside its block" in {
    val whole = places(blocksOf(file))
    val (from, _) = whole(1)

    for offset <- 0 until 8 do
      val at = (from / 8 + 1000) * 8 + offset
      val planted = file.clone()
      plant(planted, Bzip2.Mark(at, isBlock = false))
      val split = (at / 8).toInt
      // In one chunk, and with the mark and what follows it cut across two.
      val chunkings = Vector(planted.length) ++ (6 to 24).map(split + _)
      for first <- chunkings do
        val (cutter, blocks) = feed(Vector(planted.take(first), planted.drop(first)))
        places(blocks) shouldBe whole
        cutter.finished shouldBe true
  }

  it should "not take for an end a mark with a header after it but no stream" in {
    val whole = places(blocksOf(file))
    val (from, _) = whole(1)
    val byte = (from / 8 + 1000).toInt
    val planted = file.clone()
    plant(planted, Bzip2.Mark(byte * 8L, isBlock = false))
    // The mark, a checksum of 4 bytes, a stream's header, and then no mark.
    "BZh9".getBytes(UTF_8).copyToArray(planted, byte + 10): Unit

    places(blocksOf(planted)) shouldBe whole
  }

  it should "know a real end wherever two chunks part it from what follows" in {
    val two = file ++ file
    val trailer = (trailerOf(file) / 8).toInt
    // From the mark through the checksum, the padding, the next header and its first mark.
    for first <- trailer to file.length + 10 do
      val (cutter, blocks) = feed(Vector(two.take(first), two.drop(first)))
      decoded(blocks) shouldBe text + text
      cutter.finished shouldBe true
    for first <- trailer to file.length do
      val (cutter, blocks) = feed(Vector(file.take(first), file.drop(first)))
      decoded(blocks) shouldBe text
      cutter.finished shouldBe true
    val (byByte, blocks) = feed(
      two.take(trailer) +: two.slice(trailer, file.length + 10).grouped(1).toVector :+
        two.drop(file.length + 10)
    )
    decoded(blocks) shouldBe text + text
    byByte.finished shouldBe true
  }

  it should "give the last block of a file cut inside its trailer, but not be finished" in {
    // The trailer is the mark's 6 bytes, the checksum's 4 and at most one of padding.
    for dropped <- 2 to 4 do
      val (cutter, blocks) = cut(file.dropRight(dropped), 100000)
      decoded(blocks) shouldBe text
      cutter.insideBlock shouldBe false
      cutter.finished shouldBe false
  }

  it should "not be finished when a second stream is cut in its header" in {
    val (cutter, blocks) = cut(file ++ file.take(3), 100000)

    decoded(blocks) shouldBe text
    cutter.finished shouldBe false
  }

  it should "be finished after a stream of no blocks" in {
    val (cutter, blocks) = cut(bzip2(""), 100000)

    blocks shouldBe empty
    cutter.finished shouldBe true
  }

  "A block" should "not unpack when it is damaged" in {
    val broken = file.clone()
    broken(file.length / 20) = (broken(file.length / 20) ^ 0x10).toByte

    blocksOf(broken).map(_.data.isDefined) should contain(false)
  }

  it should "be whole again when the halves of a cut at a wrong place are joined" in {
    val block = blocksOf(file)(1)
    val whole = textOf(block.data)
    whole shouldBe defined
    val places = (0 until 8).map(block.from + 5000 + _) ++
      Vector(block.from + 48, block.from + 81, block.until - 1, block.until - 9000)

    for at <- places do
      val (first, second) = halves(block, at)
      first.data shouldBe None
      second.data shouldBe None
      textOf(first.joined(second).flatMap(_.data)) shouldBe whole
  }

  it should "be whole again after two wrong cuts" in {
    val block = blocksOf(file)(1)
    val (first, rest) = halves(block, block.from + 1003)
    val (second, third) = halves(rest, block.from + 40001)

    textOf(first.joined(second).flatMap(_.joined(third)).flatMap(_.data)) shouldBe
      textOf(block.data)
  }

  it should "not be joined with a block that does not touch it" in {
    val blocks = blocksOf(file)

    blocks(0).joined(blocks(2)) shouldBe None
    blocks(1).joined(blocks(0)) shouldBe None
    blocks(0).joined(blocks(0)) shouldBe None
  }

  it should "give no other text when joined with what is not its rest" in {
    val blocks = blocksOf(file)
    // Another file's blocks stand at places of their own, which may happen to touch.
    val others = blocksOf(bzip2(madeUpText(2, 20000)))
    val block = blocks(1)
    val stranger = others(1)
    // Cut where the stranger's bits fit: its mark starts at the same bit of a byte.
    val at = block.from + 5000 + Math.floorMod(stranger.from - block.from - 5000, 8L)
    val (first, _) = halves(block, at)
    val moved = Bzip2.Block(stranger.bytes, at, at + (stranger.until - stranger.from))

    first.joined(moved).flatMap(_.data) shouldBe None
    blocks(0).joined(blocks(1)).flatMap(_.data) shouldBe None
  }
