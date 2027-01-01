package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.{ByteArrayInputStream, ByteArrayOutputStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

import scala.util.{Random, Try, Using}

import com.github.luben.zstd.Zstd
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, TextParts}

import MadeItems.*

class BlocksSpec extends AnyFlatSpec with Matchers:

  private val KiB = 1 << 10
  private val MiB = 1 << 20

  private def noise(seed: Int, length: Int): String =
    Random(seed).alphanumeric.take(length).mkString

  /** 3,000 entities, one of them of 3 MiB. */
  private val lines: Vector[String] = (1 to 3000).toVector.map: number =>
    item(s"Q$number", Map("uk" -> noise(number, if number == 1500 then 3 * MiB else 900)))

  private val text = dump(lines)

  /** `text` in parts of a length, as a file gives it; `cut` when the packed file ended early. */
  private final class Parts(text: Array[Byte], length: Int, cut: Boolean = false) extends TextParts:
    private val parts = text.grouped(length)
    private var early = false // scalafix:ok DisableSyntax.var
    override def endsEarly: Boolean = early
    def next(): Option[Array[Byte]] =
      if !parts.hasNext && cut then
        early = true
        throw DumpError.Damaged("cut")
      parts.nextOption()
    def close(): Unit = ()

  private def blocks(text: Array[Byte], size: Int, part: Int = 70001): Vector[Array[Byte]] =
    LineBlocks(Parts(text, part), size, "dump").toVector

  "The blocks of a dump" should "be its text to the byte, each of whole lines" in {
    for size <- Vector(64 * KiB, MiB) do
      val all = blocks(text, size)
      all.reduce(_ ++ _).sameElements(text) shouldBe true
      all.foreach(_.last shouldBe '\n')
  }

  it should "end each with the line that brings it to the size" in {
    val size = 64 * KiB
    for (block, next) <- blocks(text, size).zip(blocks(text, size).drop(1)) do
      val lastLine = block.length - 1 - block.lastIndexOf('\n'.toByte, block.length - 2)
      if next.length < 3 * MiB then
        block.length should be >= size
        if block.length < 3 * MiB then block.length - lastLine should be < size
  }

  it should "have a line alone that is as long as a block" in {
    for size <- Vector(64 * KiB, MiB, 3 * MiB) do
      blocks(text, size).count(_.length > 3 * MiB) shouldBe 1
      blocks(text, size).find(_.length > 3 * MiB).map(String(_, UTF_8)) shouldBe
        Some(lines(1499) + ",\n")
  }

  it should "have one alone that is exactly as long, and not one that is a byte shorter" in {
    // The line has a line end of its own, which counts
    def ofLength(length: Int) = "x" * (length - 1) + "\n"
    def lengths(line: Int) =
      blocks(s"[\nab\n${ofLength(line)}cd\n]\n".getBytes, 100).map(_.length)
    lengths(100) shouldBe Vector(5, 100, 5)
    lengths(99) shouldBe Vector(104, 5)
  }

  it should "not depend on how the text comes" in {
    val small = text.take(300000)
    val one = blocks(small, 64 * KiB, small.length).map(_.length)
    for part <- Vector(1000, 65536, 65537) do
      blocks(small, 64 * KiB, part).map(_.length) shouldBe one
    for part <- Vector(1, 2, 3, 7) do
      blocks(small.take(5000), 1500, part).map(_.length) shouldBe
        blocks(small.take(5000), 1500, 5000).map(_.length)
  }

  it should "keep a last line without its end" in {
    for cut <- Vector(1, 2, 3, 500) do
      val rest = text.dropRight(cut)
      blocks(rest, 64 * KiB).reduce(_ ++ _).sameElements(rest) shouldBe true
  }

  it should "end where a file is cut" in {
    def early(text: String) =
      val all = LineBlocks(Parts(text.getBytes, 3, cut = true), 100, "dump")
      val found = all.toVector.map(String(_, UTF_8))
      all.endsEarly shouldBe true
      found
    early("[\nabc\nde") shouldBe Vector("[\nabc\nde")
    early("[") shouldBe Vector("[")
    early("") shouldBe Vector.empty
  }

  it should "be refused of what is no dump" in {
    for other <- Vector("", "[", "[1,2]\n", "<html>\n") do
      a[DumpError.Damaged] should be thrownBy blocks(other.getBytes, 100)
  }

  private def written(blocks: Vector[Array[Byte]]): (Array[Byte], Array[Long]) =
    val out = ByteArrayOutputStream()
    val writer = BlockWriter(out)
    blocks.map(BlockFrame.packed(_)).map(writer.add) shouldBe blocks.indices.toVector
    writer.length shouldBe out.size.toLong
    (out.toByteArray, writer.bounds)

  "A packed dump" should "have each block as a frame with a checksum, found by its number" in {
    for size <- Vector(64 * KiB, MiB) do
      temporary: root =>
        val all = blocks(text, size)
        val (packed, bounds) = written(all)
        bounds.length shouldBe all.size + 1
        for (block, number) <- all.zipWithIndex do
          val frame = packed.slice(bounds(number).toInt, bounds(number + 1).toInt)
          Zstd.getFrameContentSize(frame) shouldBe block.length.toLong
          // The bit of the frame's header that tells of a checksum
          (frame(4) & 4) shouldBe 4
        val file = Files.write(root.resolve("dump.zst"), packed)
        Using.resource(DumpBlocks(file, bounds(_))): read =>
          for number <- Random(1).shuffle(all.indices.toVector) do
            read.read(number).sameElements(all(number)) shouldBe true
  }

  it should "be unpacked by the program zstd" in {
    assume(Try(ProcessBuilder("zstd", "--version").start().waitFor()).toOption.contains(0))
    temporary: root =>
      val (packed, _) = written(blocks(text, 64 * KiB))
      val file = Files.write(root.resolve("dump.zst"), packed)
      val out = root.resolve("dump")
      ProcessBuilder("zstd", "-dcq", file.toString)
        .redirectOutput(out.toFile)
        .start()
        .waitFor() shouldBe 0
      Files.readAllBytes(out).sameElements(text) shouldBe true
  }

  it should "tell a block that is damaged, or that is not where the index says" in {
    temporary: root =>
      val all = blocks(text.take(400000), 64 * KiB)
      val (packed, bounds) = written(all)
      val file = root.resolve("dump.zst")
      def failure(packed: Array[Byte], bounds: Int => Long): String =
        Files.write(file, packed): Unit
        Using.resource(DumpBlocks(file, bounds)): read =>
          (the[DumpError.Damaged] thrownBy read.read(1)).getMessage
      val start = bounds(1).toInt
      for at <- (start until start + 20) ++ (start + 20 until bounds(2).toInt by 997) do
        withClue(s"a flipped bit at ${at - start}: "):
          val flipped = packed.updated(at, (packed(at) ^ 1).toByte)
          failure(flipped, bounds(_)) should include("dump.zst")
      failure(packed.take(bounds(2).toInt - 1), bounds(_)) should include("dump.zst")
      failure(packed, block => bounds(block) + 1) should include("dump.zst")
      failure(packed, block => -bounds(block)) should include("dump.zst")
      failure(packed, block => bounds(block) << 32) should include("dump.zst")
  }

  "The frames of a file" should "be those that were written, however long they are" in {
    for size <- Vector(64 * KiB, MiB, 16 * MiB) do
      val frames = blocks(text, size).map(BlockFrame.packed(_))
      val file = frames.reduce(_ ++ _)
      withClue(s"blocks of $size: "):
        val read = DumpFrames(ByteArrayInputStream(file), "dump.zst").toVector
        read.map(_.toVector) shouldBe frames.map(_.toVector)
        for cut <- Vector(1, 5, 20) do
          val some = DumpFrames(ByteArrayInputStream(file.dropRight(cut)), "dump.zst")
          for _ <- 1 until frames.size do some.next(): Unit
          (the[DumpError.Damaged] thrownBy some.next()).getMessage should include("cut short")
  }

  "The size of the blocks" should "be none that their lengths speak against" in {
    def found(blocks: (Int, Int)*): Int =
      val size = BlockSize()
      for (length, lastLine) <- blocks do size.add(length, lastLine)
      size.found
    // The last block has the closing bracket alone, the one before it a line that is alone
    found((70002, 1000), (70000, 70000), (2, 2)) shouldBe 70000
    found((70002, 1000), (2, 2)) shouldBe 70002
    // A short block before a line that is alone
    found((200, 100), (300000, 300000), (140000, 1000), (90, 50)) shouldBe 140000
    found((132000, 1000), (90, 50)) shouldBe 128 * KiB
    // A short line between two that are alone
    val alone = (300000, 300000)
    found((262500, 1000), alone, (982, 982), alone, (262300, 1000), (90, 50)) shouldBe 256 * KiB
  }

  "The frames of a file, one of them damaged," should "fail, and not be read on to the end" in {
    val frame = BlockFrame.packed(noise(5, 300000).getBytes)
    val file = ByteArrayInputStream(frame.patch(9, Vector.fill[Byte](100)(-1), 100) ++ text ++ text)
    a[DumpError.Damaged] should be thrownBy DumpFrames(file, "dump.zst").next()
    file.available should be > MiB
  }

  "A line's end" should "be the first one, wherever it stands" in {
    val bytes = Random(3).nextBytes(100).map(byte => if byte == '\n' then 'n'.toByte else byte)
    for
      from <- 0 to 20
      at <- 0 to 100
      until <- Vector(40, 97, 100)
    do
      val text = if at < 100 then bytes.updated(at, '\n'.toByte) else bytes
      Lines.endOf(text, from, until) shouldBe (if at >= from && at < until then at else until)
    // Two, and the byte that differs from a line end by one bit
    Lines.endOf("abc\u000b\u000b\n\nde".getBytes, 0, 9) shouldBe 5
  }
