package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.io.{
  ByteArrayInputStream,
  FilterInputStream,
  IOException,
  InputStream,
  SequenceInputStream
}
import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicLong, AtomicReference}
import java.util.concurrent.{ConcurrentHashMap, CountDownLatch, Semaphore, TimeUnit}

import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.{Bzip2, DumpError}

class PagePiecesSpec extends AnyFlatSpec with Matchers:

  private val Name = "examplewiki-2026-01-01-p1p9.xml.bz2"
  private val TimeoutSeconds = 30L

  private val CutShort = DumpError.Damaged(s"$Name: cut short or corrupt")
  private val NoExport =
    DumpError.Damaged(s"$Name: not an export of pages, or cut short before the first of them")

  /** Text that compresses badly and has what XML escapes. */
  private def madeUpText(seed: Int, length: Int): String =
    Random(seed).alphanumeric.take(length).mkString.grouped(60).mkString("Приклад <b> & ", "\n", "")

  private def pages(count: Int, length: Int): Vector[String] =
    Vector.tabulate(count)(i => MadeExport.page(i + 1L, s"Example $i", madeUpText(i, length)))

  /** Several blocks of 100 kB, each with a few pages. */
  private val several = MadeExport(pages(60, 12000))

  private def bytesOf(text: String): Array[Byte] = text.getBytes(UTF_8)

  /** The bytes as characters, one each, so that places in the text are places in the file. */
  private def latin(bytes: Array[Byte]): String = String(bytes, ISO_8859_1)

  private def input(bytes: Array[Byte]): InputStream = ByteArrayInputStream(bytes)

  /** Every piece, and what ended them if it was not the end of the file. */
  private def drained(pieces: PagePieces): (Vector[Array[Byte]], Option[Throwable]) =
    @tailrec
    def go(found: Vector[Array[Byte]]): (Vector[Array[Byte]], Option[Throwable]) =
      if !pieces.hasNext then (found, None)
      else
        val next =
          try Right(pieces.next())
          catch case e: Throwable => Left(e)
        next match
          case Right(piece) => go(found :+ piece)
          case Left(error)  => (found, Some(error))
    Using.resource(pieces)(_ => go(Vector.empty))

  private def read(file: Array[Byte]): (Vector[Array[Byte]], Option[Throwable]) =
    drained(PagePieces(input(file), Name, 2))

  /** The pieces are the file's `xml`, each ending where one must. */
  private def assertWhole(result: (Vector[Array[Byte]], Option[Throwable]), xml: String) =
    val (pieces, failure) = result
    failure shouldBe None
    val texts = pieces.map(latin)
    texts.mkString == latin(bytesOf(xml)) shouldBe true
    texts.head should endWith("</siteinfo>\n")
    texts.last shouldBe MadeExport.End
    texts.tail.init.foreach { text =>
      text should startWith("  <page>\n")
      text should endWith("</page>\n")
    }

  /** The whole pieces of what is there of a file: up to the last end of a page. */
  private def wholePart(text: String): String =
    val page = "</page>\n"
    val head = "</siteinfo>\n"
    Vector(page, head)
      .map(end => (text.lastIndexOf(end), end.length))
      .collectFirst { case (at, length) if at >= 0 => text.take(at + length) }
      .getOrElse("")

  private def blocksOf(file: Array[Byte]): Vector[Bzip2.Block] =
    val (cutter, blocks) = Bzip2.Cutter.start.next(file)
    blocks ++ cutter.end

  private def textOf(block: Bzip2.Block): String =
    latin(block.data.getOrElse(fail("a block did not unpack")))

  /** A block that is its own text: what a hook of the test "unpacks". */
  private def textBlock(text: String): Bzip2.Block = Bzip2.Block(bytesOf(text), 0, 0)

  private def ofTexts(texts: Seq[String]): PagePieces =
    PagePieces.ofBlocks(texts.iterator.map(textBlock), Name, 2, block => Some(block.bytes))

  private def await(latch: CountDownLatch): Unit =
    if !latch.await(TimeoutSeconds, TimeUnit.SECONDS) then
      throw IllegalStateException("the test waited too long")

  "PagePieces" should "give the whole file, packed or not, cut at the ends of its pages" in {
    val exports = Vector(
      "no page" -> MadeExport(Vector.empty),
      "one page" -> MadeExport(pages(1, 100)),
      "1,000 pages" -> MadeExport(pages(1000, 700)),
      "a page of 3 MB" -> MadeExport(
        pages(2, 100) ++ Vector(MadeExport.page(9, "Long", madeUpText(9, 3000000))) ++ pages(2, 100)
      )
    )
    for (what, made) <- exports do
      withClue(s"$what: ") {
        assertWhole(read(made.bzip2), made.xml)
        assertWhole(read(bytesOf(made.xml)), made.xml)
      }
  }

  it should "give the same for any number of threads" in {
    for threads <- Vector(1, 3, 8) do
      assertWhole(drained(PagePieces(input(several.bzip2), Name, threads)), several.xml)
  }

  it should "read two streams end to end, wherever the text is parted" in {
    val xml = bytesOf(MadeExport(pages(3, 300)).xml)
    val text = latin(xml)
    // Around the end of the top, of a page in the middle and of the last page.
    val ends = Vector(
      text.indexOf("</siteinfo>"),
      text.indexOf("</page>"),
      text.lastIndexOf("</page>")
    )
    for
      end <- ends
      at <- end - 1 to end + 14
    do
      val (first, second) = xml.splitAt(at)
      withClue(s"parted at $at: ") {
        assertWhole(
          read(MadeExport.bzip2(first) ++ MadeExport.bzip2(second)),
          String(xml, UTF_8)
        )
      }
  }

  it should "find the ends of pages in blocks of a few bytes" in {
    val xml = MadeExport(pages(3, 100)).xml
    // Whole characters, so that each part is a text of its own.
    for size <- Vector(1, 2, 3, 5, 8, 13) do
      withClue(s"blocks of $size: ") {
        assertWhole(drained(ofTexts(xml.grouped(size).toVector)), xml)
      }
  }

  it should "find an end of a page cut across two reads of a file that is not packed" in {
    val chunk = 1 << 20
    val without = MadeExport(Vector(MadeExport.page(1, "Example", "")))
    val end = latin(bytesOf(without.xml)).indexOf("</page>")
    for before <- 0 to 9 do
      // The length of the text is among the bytes before it, so the first try is a few too long.
      val text = "a" * (chunk - end - before)
      val drift = latin(bytesOf(MadeExport(Vector(MadeExport.page(1, "Example", text))).xml))
        .indexOf("</page>") - (chunk - before)
      val made =
        MadeExport(Vector(MadeExport.page(1, "Example", text.drop(drift))) ++ pages(1, 10))
      latin(bytesOf(made.xml)).indexOf("</page>") shouldBe chunk - before
      assertWhole(read(bytesOf(made.xml)), made.xml)
  }

  it should "read a file without a line end after its pages and at its end" in {
    val xml = MadeExport.Head + pages(2, 50).map(_.stripLineEnd).mkString + "</mediawiki>"
    for file <- Vector(bytesOf(xml), MadeExport.bzip2(bytesOf(xml))) do
      val (pieces, failure) = read(file)
      failure shouldBe None
      pieces.map(latin).mkString shouldBe latin(bytesOf(xml))
      latin(pieces.last) shouldBe "</mediawiki>"
  }

  it should "tell a packed file cut at any place, after the whole pieces before it" in {
    val file = several.bzip2
    val blocks = blocksOf(file)
    blocks.size should be > 5
    val texts = blocks.map(textOf)
    val spread = (0 until 100).map(i => (i.toLong * file.length / 100).toInt)
    val between = blocks.map(block => (block.until / 8).toInt)
    val inTrailer = file.length - 10 until file.length
    for cut <- (spread ++ between ++ inTrailer).distinct do
      withClue(s"cut at $cut of ${file.length}: ") {
        val (pieces, failure) = read(file.take(cut))
        // A block has come when the mark after it has.
        val come = blocks.count(_.until + 48 <= cut * 8L)
        pieces.map(latin).mkString shouldBe wholePart(texts.take(come).mkString)
        // Of a file cut inside "BZh" nothing tells that it was packed.
        failure shouldBe Some(if cut < 3 then NoExport else CutShort)
      }
  }

  it should "tell a file that is not packed cut at any place, after the whole pieces before it" in {
    val file = bytesOf(MadeExport(pages(20, 500)).xml)
    val pageEnd = latin(file).indexOf("</page>")
    // The last line end may be missing.
    val places = (0 until 100).map(_ * file.length / 100) ++
      (pageEnd to pageEnd + 8) ++ (file.length - 20 until file.length - 1)
    for cut <- places.distinct do
      withClue(s"cut at $cut of ${file.length}: ") {
        val there = latin(file.take(cut))
        val (pieces, failure) = read(file.take(cut))
        pieces.map(latin).mkString shouldBe wholePart(there)
        failure shouldBe Some(if there.contains("</siteinfo>\n") then CutShort else NoExport)
      }
  }

  it should "tell a flipped byte, wherever it is in a block" in {
    val file = several.bzip2
    val blocks = blocksOf(file)
    val texts = blocks.map(textOf)
    for
      (block, i) <- blocks.zipWithIndex
      at <- Vector(3, 8, 40, 5000)
    do
      withClue(s"block $i, byte $at: ") {
        val broken = file.clone()
        val index = (block.from / 8).toInt + at
        broken(index) = (broken(index) ^ 0x10).toByte
        val (pieces, failure) = read(broken)
        val got = pieces.map(latin).mkString
        // A block whose mark is damaged is taken for the rest of the one before it, and the first
        // block, with the top in it, is then not seen at all.
        val inMark = at < 6
        failure shouldBe Some(if inMark && i == 0 then NoExport else CutShort)
        got shouldBe wholePart(texts.take(if inMark then i - 1 else i).mkString)
      }
  }

  it should "tell bytes after the end of a packed file" in {
    val (_, failure) = read(several.bzip2 ++ bytesOf("more"))
    failure shouldBe Some(CutShort)
  }

  it should "tell what is not an export" in {
    val others = Vector(
      "an empty file" -> Array.emptyByteArray,
      "an empty file, packed" -> MadeExport.bzip2(Array.emptyByteArray),
      "a text" -> bytesOf("no export\n" * 1000),
      "a text, packed" -> MadeExport.bzip2(bytesOf("no export\n" * 1000)),
      "a web page" -> bytesOf("<!DOCTYPE html><html><body></body></html>"),
      "an export with something before it" -> bytesOf("x" + MadeExport(pages(1, 10)).xml)
    )
    for (what, file) <- others do
      withClue(s"$what: ") {
        val (pieces, failure) = read(file)
        pieces shouldBe empty
        failure shouldBe Some(NoExport)
      }
  }

  /** `start`, and then zeros without end, as a file whose place was kept before it was filled. */
  private def endless(start: Array[Byte]): InputStream =
    val zeros = new InputStream:
      override def read(): Int = 0
      override def read(into: Array[Byte], from: Int, length: Int): Int = length
    SequenceInputStream(input(start), zeros)

  it should "not hold a file without ends of blocks or of the top in memory" in {
    val file = several.bzip2
    drained(PagePieces(endless(file.take(file.length / 2)), Name, 2)) should matchPattern {
      case (_, Some(CutShort)) =>
    }
    drained(PagePieces(endless(Array.emptyByteArray), Name, 2)) should matchPattern {
      case (_, Some(NoExport)) =>
    }
  }

  /** The most of a page's XML that is read. */
  private val LongestPage = 64 << 20

  private val TooLong = DumpError.Damaged(
    s"$Name: over 64 MB without an end of a page: " +
      "the file seems to hold older revisions too, or no pages at all"
  )

  it should "tell a page without end before it fills the memory" in {
    val top = MadeExport.Head + MadeExport.page(1, "Example", "text") + "  <page>\n"
    val taken = AtomicLong()
    val counted = new FilterInputStream(endless(bytesOf(top))):
      override def read(into: Array[Byte], from: Int, length: Int): Int =
        val count = super.read(into, from, length)
        taken.addAndGet(count): Unit
        count
    val (pieces, failure) = drained(PagePieces(counted, Name, 2))
    failure shouldBe Some(TooLong)
    pieces.map(latin).mkString shouldBe latin(bytesOf(top.stripSuffix("  <page>\n")))
    // What is read at a time is 1 MB.
    taken.get should be <= LongestPage + (2L << 20)
  }

  it should "read a page of up to 64 MB, wherever its end is in what is read, and none longer" in {
    val start = bytesOf("  <page>\n")
    val end = bytesOf("</page>\n")
    def file(length: Int): InputStream =
      val text = Array.fill(length - start.length - end.length)('a'.toByte)
      val after = MadeExport.page(2, "Example", "text") + MadeExport.End
      SequenceInputStream(
        Iterator(bytesOf(MadeExport.Head), start, text, end, bytesOf(after))
          .map(input)
          .asJavaEnumeration
      )
    val (pieces, failure) = drained(PagePieces(file(LongestPage), Name, 2))
    failure shouldBe None
    pieces.map(_.length.toLong).sum should be > LongestPage.toLong
    // Its end comes with the page after it, in the part in which the limit is passed.
    val (before, refused) = drained(PagePieces(file(LongestPage + 1), Name, 2))
    refused shouldBe Some(TooLong)
    before.map(latin) shouldBe Vector(latin(bytesOf(MadeExport.Head)))
  }

  private def plantBlockMark(bytes: Array[Byte], at: Long): Unit =
    (0 until 48).foreach { i =>
      val index = ((at + i) / 8).toInt
      val one = 0x80 >> ((at + i) % 8).toInt
      bytes(index) =
        if ((0x314159265359L >> (47 - i)) & 1L) == 1L then (bytes(index) | one).toByte
        else (bytes(index) & ~one).toByte
    }

  /** The block parted at the bits `places` of the file, as marks by accident part it. */
  private def parted(block: Bzip2.Block, places: Seq[Long]): Vector[Bzip2.Block] =
    val ends = (block.from +: places.toVector) :+ block.until
    val start = block.from / 8
    ends.zip(ends.drop(1)).map { (from, until) =>
      Bzip2.Block(
        block.bytes.slice((from / 8 - start).toInt, ((until + 7) / 8 - start).toInt),
        from,
        until
      )
    }

  private def ofBlocks(blocks: Seq[Bzip2.Block]): PagePieces =
    PagePieces.ofBlocks(blocks.iterator, Name, 2, _.data)

  it should "join a block parted by marks that are none, up to three times" in {
    val blocks = blocksOf(several.bzip2)
    val texts = blocks.map(textOf)
    // The first block, one inside and the last.
    for
      index <- Vector(0, 2, blocks.size - 1)
      count <- 1 to 4
    do
      withClue(s"block $index parted $count times: ") {
        val block = blocks(index)
        val places = (1 to count).map(i => block.from + i * 9001L)
        val result = drained(ofBlocks(blocks.patch(index, parted(block, places), 1)))
        if count <= 3 then assertWhole(result, several.xml)
        else
          val (pieces, failure) = result
          failure shouldBe Some(CutShort)
          pieces.map(latin).mkString shouldBe wholePart(texts.take(index).mkString)
      }
  }

  it should "join no more when the next block unpacks by itself" in {
    val blocks = blocksOf(several.bzip2)
    val halves = parted(blocks(2), Vector(blocks(2).from + 9001))
    val asked = AtomicInteger()
    val (_, failure) = drained(
      PagePieces.ofBlocks(
        blocks.patch(2, halves.take(1), 1).iterator,
        Name,
        2,
        block =>
          asked.incrementAndGet()
          block.data
      )
    )
    failure shouldBe Some(CutShort)
    asked.get should be <= blocks.size
  }

  it should "get the uncut block back from a mark planted in its bits" in {
    val file = several.bzip2
    val whole = blocksOf(file)
    val block = whole(1)
    for offset <- 0 until 8 do
      val at = (block.from / 8 + 1000) * 8 + offset
      val planted = file.clone()
      plantBlockMark(planted, at)
      val inPlace = Bzip2.Block(
        planted.slice((block.from / 8).toInt, ((block.until + 7) / 8).toInt),
        block.from,
        block.until
      )
      val split = (at / 8).toInt
      // In one chunk, and with the mark cut across two.
      for first <- planted.length +: (1 to 7).map(split + _) do
        withClue(s"mark at $at, first chunk of $first: ") {
          val (cutter, one) = Bzip2.Cutter.start.next(planted.take(first))
          val (last, two) = cutter.next(planted.drop(first))
          last.finished shouldBe true
          val blocks = one ++ two ++ last.end
          blocks.map(_.from) shouldBe (whole.map(_.from) :+ at).sorted
          blocks(1).data shouldBe None
          val joined = blocks(1).joined(blocks(2)).getOrElse(fail("the halves do not touch"))
          (joined.from, joined.until) shouldBe (inPlace.from, inPlace.until)
          joined.bytes.sameElements(inPlace.bytes) shouldBe true
        }
  }

  it should "hold at most three unpacked blocks a thread, however slow its caller is" in {
    val made = MadeExport(pages(199, 10))
    val threads = 2
    val done = Semaphore(0)
    val taken = AtomicInteger()
    val held = AtomicInteger()
    val most = AtomicInteger()
    val pieces = PagePieces.ofBlocks(
      (MadeExport.Head +: made.pages).iterator.map { text =>
        taken.incrementAndGet()
        textBlock(text)
      },
      Name,
      threads,
      block =>
        most.accumulateAndGet(held.incrementAndGet(), math.max(_, _))
        done.release()
        Some(block.bytes)
    )
    @tailrec
    def take(count: Int, finished: Int): Unit =
      if count < 200 then
        pieces.next()
        // The caller is so slow that all that was begun is done before it goes on.
        val begun = taken.get
        if !done.tryAcquire(begun - finished, TimeoutSeconds, TimeUnit.SECONDS) then
          fail("the blocks were not unpacked")
        // Only now has the caller let go of the piece before.
        if count > 0 then held.decrementAndGet()
        take(count + 1, begun)
    Using.resource(pieces)(_ => take(0, 0))

    taken.get shouldBe 200
    most.get shouldBe 3 * threads
  }

  it should "keep the order when a later block is unpacked first" in {
    val made = MadeExport(pages(3, 10))
    val later = CountDownLatch(1)
    val pieces = PagePieces.ofBlocks(
      Vector(MadeExport.Head, made.pages.mkString, MadeExport.End).iterator.map(textBlock),
      Name,
      2,
      block =>
        if latin(block.bytes).startsWith("<mediawiki") then await(later)
        else later.countDown()
        Some(block.bytes)
    )
    assertWhole(drained(pieces), made.xml)
  }

  it should "leave no thread behind when it is closed in the middle, also twice" in {
    val threads = ConcurrentHashMap.newKeySet[Thread]()
    val started = CountDownLatch(2)
    val never = CountDownLatch(1)
    val pieces = PagePieces.ofBlocks(
      (MadeExport.Head +: pages(50, 10)).iterator.map(textBlock),
      Name,
      2,
      block =>
        if !latin(block.bytes).startsWith("<mediawiki") then
          threads.add(Thread.currentThread)
          started.countDown()
          await(never)
        Some(block.bytes)
    )
    latin(pieces.next()) shouldBe latin(bytesOf(MadeExport.Head))
    await(started)
    pieces.close()
    pieces.close()

    threads.asScala should have size 2
    threads.asScala.foreach { thread =>
      thread.getName should startWith("dump-pages-")
      thread.isDaemon shouldBe true
      thread.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds))
      thread.isAlive shouldBe false
    }
    // A file closed in the middle is never taken for one that has ended.
    pieces.hasNext shouldBe true
    an[IllegalStateException] should be thrownBy pieces.next()
  }

  it should "close the file with it, read or not" in {
    val open = AtomicBoolean(true)
    def file = new ByteArrayInputStream(several.bzip2):
      override def close(): Unit = open.set(false)
    PagePieces(file, Name, 2).close()
    open.get shouldBe false

    open.set(true)
    val pieces = PagePieces(file, Name, 2)
    pieces.next()
    pieces.close()
    open.get shouldBe false
  }

  it should "give the pieces before a failure of the file, and then that failure" in {
    val failure = IOException("connection reset")
    def broken(start: Array[Byte]) = SequenceInputStream(
      input(start),
      new InputStream:
        override def read(): Int = throw failure
    )
    val file = several.bzip2
    // More than is read at once, so that the failure is of a later read.
    val before = bytesOf(MadeExport(pages(100, 24000)).xml).take(2 << 20)
    for start <- Vector(file.take(4), before) do
      val pieces = PagePieces(broken(start), Name, 2)
      val (found, error) = drained(pieces)
      error.toVector should contain theSameElementsInOrderAs Vector(failure)
      found.isEmpty shouldBe start.length == 4
      // It has not ended, and says so again.
      pieces.hasNext shouldBe true
      (the[IOException] thrownBy pieces.next()) should be theSameInstanceAs failure
  }

  it should "pass on a failure of the unpacking as it is" in {
    val failure = IllegalStateException("mine")
    val (_, error) = drained(
      PagePieces.ofBlocks(Iterator(textBlock("a")), Name, 2, _ => throw failure)
    )
    error shouldBe Some(failure)
  }

  it should "end with an InterruptedException when its caller is interrupted" in {
    val started = CountDownLatch(1)
    val never = CountDownLatch(1)
    val result = AtomicReference[Option[Throwable]]()
    val caller = Thread.ofPlatform().daemon().start { () =>
      val (_, error) = drained(
        PagePieces.ofBlocks(
          Iterator(textBlock(MadeExport.Head)),
          Name,
          2,
          block =>
            started.countDown()
            await(never)
            Some(block.bytes)
        )
      )
      result.set(error)
    }
    await(started)
    caller.interrupt()
    caller.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds))
    caller.isAlive shouldBe false
    result.get.toVector.map(_.getClass) shouldBe Vector(classOf[InterruptedException])
  }

  it should "see an interrupt while it reads, packed or not" in {
    for file <- Vector(several.bzip2, bytesOf(several.xml)) do
      Thread.currentThread.interrupt()
      val (pieces, error) = drained(PagePieces(input(file), Name, 2))
      Thread.interrupted() shouldBe false
      pieces shouldBe empty
      error.toVector.map(_.getClass) shouldBe Vector(classOf[InterruptedException])
  }

  /** The first piece, and what `next` gives once the thread is interrupted after it. */
  private def interruptedAfterOne(pieces: PagePieces)(ready: => Unit): Option[Throwable] =
    Using.resource(pieces) { _ =>
      latin(pieces.next()) shouldBe latin(bytesOf(MadeExport.Head))
      ready
      Thread.currentThread.interrupt()
      val failure =
        try
          pieces.next()
          None
        catch case e: InterruptedException => Some(e)
      withClue("the flag is still set: ")(Thread.interrupted() shouldBe false)
      failure
    }

  it should "see an interrupt when nothing is left to be read or unpacked" in {
    val made = MadeExport(pages(3, 10))
    val texts = Vector(
      "a block for each piece" -> Vector(MadeExport.Head, made.pages.mkString, MadeExport.End),
      "a block for all of them" -> Vector(made.xml)
    )
    for (what, blocks) <- texts do
      withClue(s"$what: ") {
        val unpacked = CountDownLatch(blocks.size)
        val pieces = PagePieces.ofBlocks(
          blocks.iterator.map(textBlock),
          Name,
          2,
          block =>
            unpacked.countDown()
            Some(block.bytes)
        )
        interruptedAfterOne(pieces)(await(unpacked)) shouldBe defined
      }
    withClue("not packed: ") {
      interruptedAfterOne(PagePieces(input(bytesOf(made.xml)), Name, 2))(()) shouldBe defined
    }
  }

  it should "end with an InterruptedException when a damaged end is found just after an interrupt" in {
    val made = MadeExport(pages(3, 10))
    val blocks = Vector(MadeExport.Head, made.pages.mkString).map(textBlock)
    // The end is looked for while the blocks before it are begun and none was given.
    val cut = new Iterator[Bzip2.Block]:
      private val whole = blocks.iterator
      def hasNext: Boolean =
        if !whole.hasNext then
          Thread.currentThread.interrupt()
          throw CutShort
        true
      def next(): Bzip2.Block = whole.next()
    val (pieces, error) =
      drained(PagePieces.ofBlocks(cut, Name, 2, block => Some(block.bytes)))
    withClue("the flag is still set: ")(Thread.interrupted() shouldBe false)
    pieces shouldBe empty
    error.toVector.map(_.getClass) shouldBe Vector(classOf[InterruptedException])
  }

  it should "refuse fewer threads than one before it reads" in {
    val untouched = new InputStream:
      override def read(): Int = fail("the file was read")
    an[IllegalArgumentException] should be thrownBy PagePieces(untouched, Name, 0)
  }
