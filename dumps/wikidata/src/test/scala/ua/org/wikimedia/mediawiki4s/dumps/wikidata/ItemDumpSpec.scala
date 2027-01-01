package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import java.util.concurrent.{ConcurrentHashMap, CountDownLatch, TimeUnit}

import scala.jdk.CollectionConverters.*
import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.{bzip2, temporary}

import MadeItems.*
import ZstdTesting.*

class ItemDumpSpec extends AnyFlatSpec with Matchers:

  private val TimeoutSeconds = 30L
  private val Name = "wikidata-20260102-all.json.bz2"
  private val ZstdName = "wikidata-20260102-all.json.zst"

  /** A frame of zstd that holds something else than text, as `pzstd` writes before each other. */
  private val Skipped = Array[Byte](0x50, 0x2a, 0x4d, 0x18, 4, 0, 0, 0, 1, 2, 3, 4)

  /** Text that compresses badly. */
  private def noise(seed: Int, length: Int): String =
    Random(seed).alphanumeric.take(length).mkString

  /** 5,000 entities, one of them of 3 MB, in no order of their numbers. */
  private val lines: Vector[String] = Random(1)
    .shuffle((1 to 5000).toVector)
    .map: number =>
      if number % 100 == 0 then property(s"P$number", "string", Map("en" -> noise(number, 20)))
      else item(s"Q$number", Map("uk" -> noise(number, if number == 2500 then 3000000 else 60)))

  private val text = dump(lines)

  private def withFile[A](bytes: Array[Byte], name: String = Name)(test: ItemDump => A): A =
    temporary { folder =>
      test(ItemDump(Files.write(folder.resolve(name), bytes)))
    }

  private def textsOf(dump: ItemDump, threads: Int): DumpRead[Vector[String]] =
    dump.fold(threads)(Vector.empty[String])(
      (before, line) => before :+ String(line.json, UTF_8),
      _ ++ _
    )

  private def whole(value: Vector[String]) = DumpRead(value, value.size.toLong, isWhole = true)

  "A dump" should "give every entity in the file's order, for any number of threads" in {
    val packed = bzip2(text)
    // As several programs pack at once: a stream for each part, cut anywhere
    val inStreams = text.grouped(70001).map(bzip2).reduce(_ ++ _)
    for
      file <- Vector(packed, inStreams, text)
      threads <- Vector(1, 4)
    do withFile(file)(read => textsOf(read, threads) == whole(lines) shouldBe true)
  }

  it should "tell which entity a line is" in {
    withFile(bzip2(dump(lines.take(300)))): file =>
      file
        .fold(2)(Vector.empty[String])((before, line) => before :+ line.id.value, _ ++ _)
        .value shouldBe lines.take(300).map(line => ujson.read(line)("id").str)
  }

  it should "have none between brackets alone" in {
    for bytes <- Vector(dump(Vector.empty), "[\n]".getBytes, "[\n]\n".getBytes) do
      withFile(bzip2(bytes))(textsOf(_, 2) shouldBe whole(Vector.empty))
  }

  it should "give what is whole of a file that is cut, and say so" in {
    val packed = bzip2(text)
    val cuts = Vector(4, 5000) ++ (1 to 9).map(_ * packed.length / 10) ++
      Vector(packed.length - 11, packed.length - 1)
    for cut <- cuts do
      withClue(s"cut at $cut of ${packed.length}: "):
        withFile(packed.take(cut)): file =>
          val read = textsOf(file, 3)
          read.isWhole shouldBe false
          read.entities shouldBe read.value.size.toLong
          lines.startsWith(read.value) shouldBe true
          // The last block of all is lost with the end, and no more
          if cut == packed.length - 1 then read.value.size should be > 4000
  }

  it should "say so of one cut between two streams, or of one that is not packed" in {
    val (first, second) = text.splitAt(text.length / 2)
    withFile(bzip2(first)): file =>
      val read = textsOf(file, 2)
      read.isWhole shouldBe false
      lines.startsWith(read.value) shouldBe true
      read.value should not be empty
    withFile(first)(textsOf(_, 2).isWhole shouldBe false)
    withFile(bzip2(first) ++ bzip2(second))(textsOf(_, 2).isWhole shouldBe true)
    // The last line may be whole, which nothing tells
    withFile(text.dropRight(3))(textsOf(_, 2) shouldBe DumpRead(lines.init, 4999, isWhole = false))
  }

  it should "tell a flipped byte with more behind it, and never take it for the end" in {
    val packed = bzip2(text)
    for at <- Vector(packed.length / 5, packed.length / 2) do
      val broken = packed.clone()
      broken(at) = (broken(at) ^ 0x10).toByte
      for file <- Vector(broken, broken.dropRight(100)) do
        withFile(file): read =>
          the[DumpError.Damaged] thrownBy textsOf(read, 2) shouldBe
            DumpError.Damaged(s"$Name: cut short or corrupt")
  }

  it should "tell what is no dump of entities" in {
    val others = Vector(
      "nothing" -> Array.emptyByteArray,
      "a web page" -> "<!DOCTYPE html>\n<html></html>\n".getBytes,
      "a list of other things" -> "[\n1,\n2\n]\n".getBytes,
      "a list in one line" -> "[1,2]\n".getBytes,
      "lines after its end" -> (text ++ "more\n".getBytes)
    )
    for
      (what, bytes) <- others
      file <- Vector(bytes, bzip2(bytes))
    do
      withClue(s"$what: "):
        withFile(file)(read => a[DumpError.Damaged] should be thrownBy textsOf(read, 2))
  }

  it should "tell an entity after its end, in a later part of the file too" in {
    withFile(bzip2(text) ++ bzip2(s"${lines.head}\n".getBytes(UTF_8))): file =>
      the[DumpError.Damaged] thrownBy textsOf(file, 2) shouldBe
        DumpError.Damaged(
          s"$Name: something after the end of the dump, line ${text.count(_ == '\n') + 1}"
        )
  }

  it should "be NoFile when it is not there" in {
    temporary: folder =>
      val file = folder.resolve(Name)
      the[DumpError.NoFile] thrownBy textsOf(ItemDump(file), 1) shouldBe
        DumpError.NoFile(file.toString)
  }

  it should "work on threads of its own, which end with it" in {
    val threads = ConcurrentHashMap.newKeySet[Thread]()
    val both = CountDownLatch(2)
    val joining = ConcurrentHashMap.newKeySet[Thread]()
    withFile(bzip2(text)): file =>
      file.fold(2)(0)(
        (count, _) =>
          threads.add(Thread.currentThread)
          both.countDown()
          if !both.await(TimeoutSeconds, TimeUnit.SECONDS) then
            throw IllegalStateException("the test waited too long")
          count + 1
        ,
        (one, two) =>
          joining.add(Thread.currentThread)
          one + two
      ) shouldBe DumpRead(5000, 5000, isWhole = true)
    threads.asScala should have size 2
    threads.asScala.foreach: thread =>
      thread.getName should startWith("dump-items-")
      // It has done all its work, and may be a moment from its end
      thread.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds))
      thread.isAlive shouldBe false
    joining.asScala shouldBe Set(Thread.currentThread)
  }

  it should "pass on what the caller's functions throw, and an interrupt" in {
    val mine = IllegalStateException("mine")
    withFile(bzip2(text)): file =>
      (the[IllegalStateException] thrownBy file.fold(2)(0)(
        (_, _) => throw mine,
        _ + _
      )) should be theSameInstanceAs mine
      val seen = AtomicInteger()
      val result = AtomicReference[Option[Throwable]](None)
      val caller = Thread.currentThread
      try
        file.fold(2)(0)(
          (count, _) =>
            if seen.incrementAndGet() == 1 then caller.interrupt()
            count + 1
          ,
          _ + _
        ): Unit
      catch case e: Throwable => result.set(Some(e))
      Thread.interrupted(): Unit
      result.get.map(_.getClass) shouldBe Some(classOf[InterruptedException])
  }

  "A dump packed with zstd" should "give what the same dump unpacked gives" in {
    val packed = Vector(
      "one frame" -> zstd(text),
      "one that does not tell its size" -> zstdStream(text),
      "small frames" -> text.grouped(70001).map(zstd).reduce(_ ++ _),
      "frames of both kinds" -> text
        .grouped(900001)
        .zipWithIndex
        .map((part, number) => if number % 2 == 0 then zstd(part) else zstdStream(part))
        .reduce(_ ++ _),
      "frames that are passed over" -> (Skipped ++ zstd(text) ++ Skipped)
    )
    for
      (what, bytes) <- packed
      threads <- Vector(1, 4)
    do
      withClue(s"$what, $threads threads: "):
        withFile(bytes, ZstdName)(textsOf(_, threads) == whole(lines) shouldBe true)
  }

  it should "be read after any of the sixteen frames that are passed over" in {
    for start <- 0x50 to 0x5f do
      withClue(s"$start: "):
        withFile(Skipped.updated(0, start.toByte) ++ zstd(text), ZstdName)(
          textsOf(_, 2) == whole(lines) shouldBe true
        )
  }

  it should "give what is whole of a file that is cut, and say so" in {
    val files = Vector(
      zstd(text),
      zstdStream(text),
      text.grouped(70001).map(zstd).reduce(_ ++ _)
    )
    for
      packed <- files
      cut <- Vector(4, 5, 5000) ++ (1 to 9).map(_ * packed.length / 10) :+ (packed.length - 1)
    do
      withClue(s"cut at $cut of ${packed.length}: "):
        withFile(packed.take(cut), ZstdName): file =>
          val read = textsOf(file, 3)
          read.isWhole shouldBe false
          read.entities shouldBe read.value.size.toLong
          lines.startsWith(read.value) shouldBe true
  }

  it should "say so of one cut between two frames" in {
    withFile(zstd(text.take(text.length / 2)), ZstdName): file =>
      val read = textsOf(file, 2)
      read.isWhole shouldBe false
      lines.startsWith(read.value) shouldBe true
      read.value should not be empty
  }

  it should "tell bytes in the middle that do not unpack, and never take them for the end" in {
    val files =
      Vector(zstd(text), zstdStream(text), text.grouped(70001).map(zstd).reduce(_ ++ _))
    for
      packed <- files
      at <- Vector(packed.length / 5, packed.length / 2)
    do
      val broken = packed.patch(at, Array.fill[Byte](200)(0x55), 200)
      withFile(broken, ZstdName): read =>
        the[DumpError.Damaged] thrownBy textsOf(read, 2) shouldBe
          DumpError.Damaged(s"$ZstdName: cut short or corrupt")
    withFile(zstd(text) ++ "no frame".getBytes, ZstdName): read =>
      a[DumpError.Damaged] should be thrownBy textsOf(read, 2)
  }

  "The day of a dump" should "be that of its name, or the one it is given" in {
    ItemDump(Path.of("x", Name)).date shouldBe LocalDate.of(2026, 1, 2)
    ItemDump(Path.of(s"$Name.part")).date shouldBe LocalDate.of(2026, 1, 2)
    ItemDump(Path.of("x"), LocalDate.of(2026, 3, 4)).date shouldBe LocalDate.of(2026, 3, 4)
    an[IllegalArgumentException] should be thrownBy ItemDump(Path.of("all.json"))
    ItemDump.in(Path.of("root"), LocalDate.of(2026, 1, 2)).file shouldBe
      Path.of("root", "wikidatawiki", "entities", "20260102", Name)
  }
