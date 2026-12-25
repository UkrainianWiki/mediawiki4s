package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{ByteArrayInputStream, IOException, InputStream, SequenceInputStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import java.util.concurrent.{ConcurrentHashMap, CountDownLatch, TimeUnit}

import scala.annotation.tailrec
import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*
import scala.util.{Failure, Success, Try}

import org.scalatest.Assertion
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.tables.PageTable
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.TitleText

class FoldSpec extends AnyFlatSpec with Matchers:

  private val TimeoutSeconds = 30L

  /** Blocks of a statement or a few: each grows from here until it holds a whole one. */
  private val Smallest = 1

  private val BlockSizes = Vector(Smallest, 64, 1000, 10000, 1000000)

  private val Header =
    """-- MySQL dump
      |/*!40101 SET NAMES utf8mb4 */;
      |DROP TABLE IF EXISTS `page`;
      |CREATE TABLE `page` (
      |  `page_id` int(8) unsigned NOT NULL AUTO_INCREMENT,
      |  `page_title` varbinary(255) NOT NULL DEFAULT '',
      |  PRIMARY KEY (`page_id`)
      |) ENGINE=InnoDB;
      |
      |LOCK TABLES `page` WRITE;
      |/*!40000 ALTER TABLE `page` DISABLE KEYS */;
      |""".stripMargin

  private val Trailer =
    """/*!40000 ALTER TABLE `page` ENABLE KEYS */;
      |UNLOCK TABLES;
      |
      |/*!40101 SET NAMES utf8mb4 */;
      |-- Dump completed on 2026-12-02  0:54:31
      |""".stripMargin

  private val Fields = PageTable.id ++ PageTable.title

  private type Page = (PageId, TitleText)

  /** A statement with a row on each line, as current dumps have them. */
  private def insert(rows: Seq[String]): String =
    rows.mkString("INSERT INTO `page` VALUES\n", ",\n", ";\n")

  private def dump(rows: String*): String = Header + insert(rows) + Trailer

  /** The dump of another table, whose rows look like this one's. */
  private def other(table: String, statements: Seq[String]*): String =
    (Header + statements.map(insert).mkString + Trailer).replace("`page`", s"`$table`")

  private val ManyCount = 1000
  private val StatementRows = 150
  private val Titles =
    Vector("It\\'s", "Line\\nbreak", "(", "),", ";", "),(1,\\'x\\');", "Назва\\\\")

  private val Many: String =
    val rows = (1 to ManyCount).map(id => s"($id,'${Titles(id % Titles.size)}_$id')")
    Header + rows.grouped(StatementRows).map(insert).mkString + Trailer

  private def input(text: String): InputStream = ByteArrayInputStream(text.getBytes(UTF_8))

  private def textOf(sql: String): TableReader = TableFile(() => input(sql))

  private def oneByOne(reader: TableReader): Vector[Page] =
    val rows = Vector.newBuilder[Page]
    reader.foreach(PageTable)(Fields)(page => rows += ((page.id, page.title))): Unit
    rows.result()

  /** Adds into a buffer that can be changed, a new one for each block. */
  private def folded(reader: TableReader, threads: Int, blockSize: Int): Vector[Page] =
    reader
      .foldBlocks(PageTable, threads, blockSize)(Fields)(ArrayBuffer.empty[Page])(
        (rows, page) => rows += ((page.id, page.title)),
        _ ++= _
      )
      .toVector

  /** The pages read, or how the dump is damaged. */
  private def outcome(read: => Vector[Page]): Either[String, Vector[Page]] =
    try Right(read)
    catch case e: DumpError.Damaged => Left(e.getMessage)

  private def await(latch: CountDownLatch): Unit =
    if !latch.await(TimeoutSeconds, TimeUnit.SECONDS) then
      throw IllegalStateException("the test waited too long")

  "fold" should "give foreach's rows in order for any number of threads and size of blocks" in {
    val expected = oneByOne(textOf(Many))
    expected should have size ManyCount.toLong
    for
      threads <- Vector(1, 2, 8)
      blockSize <- BlockSizes
    do
      withClue(s"$threads threads, blocks of $blockSize: ") {
        folded(textOf(Many), threads, blockSize) shouldBe expected
      }
  }

  it should "read a dump whose statements are a line each" in {
    val text = Header + "INSERT INTO `page` VALUES (1,'A'),(2,'B');\n" +
      "INSERT INTO `page` VALUES (3,'C');\n" + Trailer
    folded(textOf(text), 2, Smallest) shouldBe oneByOne(textOf(text))
  }

  it should "fold on two threads or as many as it is told" in {
    val count: (Int, Any) => Int = (rows, _) => rows + 1
    textOf(Many).fold(PageTable)(PageTable.id)(0)(count, _ + _) shouldBe ManyCount
    textOf(Many).fold(PageTable, 1)(PageTable.id)(0)(count, _ + _) shouldBe ManyCount
  }

  it should "agree with foreach on a dump of several tables cut at every byte" in {
    val text = other("notes", Vector("(8,'X')", "(9,'Y')")) +
      Header + insert(Vector("(1,'A,')", "(2,'It\\'s;')")) + insert(Vector("(3,'C')")) + Trailer +
      other("pages", Vector("(4,'D')", "(5,'E')"), Vector("(6,'F')"))
    // Room for the whole text and more, so that it is not cut.
    val uncut = text.getBytes(UTF_8).length + 1
    val outcomes =
      for
        cut <- 0 to text.length
        blockSize <- Vector(Smallest, 100, uncut)
      yield
        val reader = textOf(text.take(cut))
        val expected = outcome(oneByOne(reader))
        withClue(s"cut at $cut, blocks of $blockSize: ") {
          outcome(folded(reader, 2, blockSize)) shouldBe expected
        }
        expected
    outcomes.count(_.isLeft) should be > 0
    outcomes.count(_.isRight) should be > 0
  }

  it should "tell a dump that ends after a row's comma as damaged" in {
    val cut = Header + "INSERT INTO `page` VALUES\n(1,'A'),\n"
    outcome(folded(textOf(cut), 2, Smallest)) shouldBe
      Left("damaged dump: page table: the text ends inside a statement")
  }

  it should "tell a block that starts inside a value as damaged" in {
    outcome(folded(textOf(dump("(1,'A;\n(2,B')", "(3,'C')")), 2, Smallest)) shouldBe
      Left("damaged dump: page table: a string is not closed")
  }

  it should "read a value with a line break after a comma" in {
    val reader = textOf(dump("(1,'A,\n(2,B')", "(3,'C')"))
    folded(reader, 2, Smallest) shouldBe oneByOne(reader)
  }

  it should "pass over the tables before and after its own, each larger than a block" in {
    val rows = (1 to ManyCount).map(id => s"($id,'Other_$id')").grouped(StatementRows).toVector
    val before = other("notes", rows*)
    val reader = textOf(before + Many + other("pages", rows*))
    val expected = oneByOne(textOf(Many))
    oneByOne(reader) shouldBe expected
    BlockSizes.foreach { blockSize =>
      withClue(s"blocks of $blockSize: ")(folded(reader, 2, blockSize) shouldBe expected)
    }
    before.length should be > 10000
  }

  it should "give zero for a table without rows, and refuse a column the dump lacks" in {
    val calls = AtomicInteger()
    def lengths(sql: String): Long =
      textOf(sql).fold(PageTable)(PageTable.length)(0L)(
        (sum, _) =>
          calls.incrementAndGet()
          sum
        ,
        _ + _
      )
    val empty = textOf(Header + Trailer)
    empty.fold(PageTable)(PageTable.id)(7)((sum, _) => sum + 1, _ + _) shouldBe 7
    Vector(Header + Trailer, Many).foreach { sql =>
      (the[DumpError.NoColumn] thrownBy lengths(sql)) shouldBe
        DumpError.NoColumn("page", "page_len")
    }
    calls.get shouldBe 0
  }

  it should "refuse fewer threads than one before it opens the table" in {
    val opened = AtomicInteger()
    val reader = TableFile { () =>
      opened.incrementAndGet()
      input(Many)
    }
    an[IllegalArgumentException] should be thrownBy
      reader.fold(PageTable, 0)(PageTable.id)(0)((sum, _) => sum + 1, _ + _)
    opened.get shouldBe 0
  }

  /** The threads that ran something, which must all have ended. */
  private final class Workers:
    private val threads = ConcurrentHashMap.newKeySet[Thread]()
    private val running = AtomicInteger()

    def run[A](body: => A): A =
      threads.add(Thread.currentThread)
      running.incrementAndGet()
      try body
      finally running.decrementAndGet(): Unit

    /** `none` is running as soon as the fold is over; the threads then end by themselves. */
    def assertEnded(none: Int): Assertion =
      none shouldBe 0
      threads.asScala should not be empty
      threads.asScala.foreach(_.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds)))
      threads.asScala.filter(_.isAlive) shouldBe empty

    def now: Int = running.get

  it should "pass on what add throws as it is, once every worker has stopped" in {
    val failures = Vector[Throwable](
      IllegalStateException("mine"),
      IOException("mine"),
      DumpError.Damaged("mine"),
      InterruptedException("mine"),
      AssertionError("mine")
    )
    failures.foreach { failure =>
      withClue(s"$failure: ") {
        val workers = Workers()
        val otherRuns = CountDownLatch(1)
        val never = CountDownLatch(1)
        val thrown = the[Throwable] thrownBy
          textOf(Many).foldBlocks(PageTable, 2, Smallest)(PageTable.id)(0)(
            (_, page) =>
              workers.run {
                if page.id == PageId(1) then
                  await(otherRuns)
                  throw failure
                otherRuns.countDown()
                await(never)
                0
              },
            _ + _
          )
        val running = workers.now
        thrown should be theSameInstanceAs failure
        workers.assertEnded(running)
      }
    }
  }

  it should "join on the caller's thread and pass on what join throws as it is" in {
    val failure = IllegalStateException("mine")
    val workers = Workers()
    val joiner = AtomicReference[Thread]()
    val thrown = the[Throwable] thrownBy
      textOf(Many).foldBlocks(PageTable, 2, Smallest)(PageTable.id)(0)(
        (sum, _) => workers.run(sum + 1),
        (_, _) =>
          joiner.set(Thread.currentThread)
          throw failure
      )
    val running = workers.now
    thrown should be theSameInstanceAs failure
    joiner.get should be theSameInstanceAs Thread.currentThread
    workers.assertEnded(running)
  }

  it should "tell the first failure in the dump's order, not in time" in {
    val laterFailed = CountDownLatch(1)
    val first = IllegalStateException("first")
    val thrown = the[Throwable] thrownBy
      textOf(Many).foldBlocks(PageTable, 2, Smallest)(PageTable.id)(0)(
        (_, page) =>
          if page.id == PageId(1) then
            await(laterFailed)
            throw first
          laterFailed.countDown()
          throw IllegalStateException("later")
        ,
        _ + _
      )
    thrown should be theSameInstanceAs first
  }

  it should "tell a failure of the rows before that of the text after them" in {
    val textFailed = CountDownLatch(1)
    val broken = new InputStream:
      override def read(): Int =
        textFailed.countDown()
        throw IOException("connection reset")
    def reader = TableFile { () =>
      // More than the scanner of the header reads at once, so that the text fails after it.
      val space = " " * SqlScanner.BufferSize
      SequenceInputStream(input(s"${Header}INSERT INTO `page` VALUES (1,'A');\n$space"), broken)
    }
    val mine = IllegalStateException("mine")
    val thrown = the[Throwable] thrownBy
      reader.foldBlocks(PageTable, 2, Smallest)(PageTable.id)(0)(
        (_, _) =>
          await(textFailed)
          throw mine
        ,
        _ + _
      )
    thrown should be theSameInstanceAs mine
    (the[IOException] thrownBy folded(reader, 2, Smallest)).getMessage shouldBe "connection reset"
  }

  it should "end with its workers when the caller is interrupted" in {
    val workers = Workers()
    val started = CountDownLatch(2)
    val never = CountDownLatch(1)
    val result = AtomicReference[(Try[Int], Int)]()
    val caller = Thread.ofPlatform().daemon().start { () =>
      val ended =
        try
          Success(
            textOf(Many).foldBlocks(PageTable, 2, Smallest)(PageTable.id)(0)(
              (_, _) =>
                workers.run {
                  started.countDown()
                  await(never)
                  0
                },
              _ + _
            )
          )
        catch case e: Throwable => Failure(e)
      result.set((ended, workers.now))
    }
    await(started)
    caller.interrupt()
    caller.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds))
    caller.isAlive shouldBe false
    val (ended, running) = result.get
    an[InterruptedException] should be thrownBy ended.get
    workers.assertEnded(running)
  }

  it should "stop a worker between two rows when the caller is interrupted" in {
    val started = CountDownLatch(1)
    val stopping = CountDownLatch(1)
    val rows = AtomicInteger()
    val caller = Thread.ofPlatform().daemon().start { () =>
      try
        textOf(Many).fold(PageTable, 1)(PageTable.id)(0)(
          (_, _) =>
            rows.incrementAndGet()
            started.countDown()
            // The interrupt of a function that keeps it set and goes on.
            try await(stopping)
            catch case _: InterruptedException => Thread.currentThread.interrupt()
            0
          ,
          _ + _
        ): Unit
      catch case _: InterruptedException => ()
    }
    await(started)
    caller.interrupt()
    caller.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds))
    caller.isAlive shouldBe false
    rows.get shouldBe 1
  }

  it should "pass on the failure of a read that an interrupt cut, without waiting" in {
    val failure = IOException("closed")
    val never = CountDownLatch(1)
    val broken = new InputStream:
      override def read(): Int =
        Thread.currentThread.interrupt()
        throw failure
    val space = " " * SqlScanner.BufferSize
    val reader = TableFile { () =>
      SequenceInputStream(input(s"${Header}INSERT INTO `page` VALUES (1,'A');\n$space"), broken)
    }
    try
      val thrown = the[Throwable] thrownBy
        reader.foldBlocks(PageTable, 2, Smallest)(PageTable.id)(0)(
          (_, _) =>
            await(never)
            0
          ,
          _ + _
        )
      thrown should be theSameInstanceAs failure
      Thread.currentThread.isInterrupted shouldBe true
    finally Thread.interrupted(): Unit
  }

  it should "be interrupted before it reads when the caller already is" in {
    Thread.currentThread.interrupt()
    try an[InterruptedException] should be thrownBy folded(textOf(Many), 2, Smallest)
    finally Thread.interrupted(): Unit
  }

  "Blocks" should "be held at most two for each thread" in {
    val threads = 2
    val bound = 2 * threads
    val line = "(1,'A');\n".getBytes(UTF_8)
    val count = 50
    val caller = Thread.currentThread
    val asked = AtomicInteger()
    val done = AtomicInteger()
    val most = AtomicInteger()
    // Every read is one block, as each line is as long as a block.
    val in = new InputStream:
      override def read(): Int = throw UnsupportedOperationException()
      override def read(into: Array[Byte], from: Int, length: Int): Int =
        val now = asked.incrementAndGet()
        most.accumulateAndGet(now - done.get, _.max(_))
        if now > count then -1
        else
          System.arraycopy(line, 0, into, from, line.length)
          line.length
    val deadline = System.nanoTime + TimeUnit.SECONDS.toNanos(TimeoutSeconds)

    /** Until the caller waits for a block with as many read as may be, or has read too many. */
    @tailrec
    def awaitCaller(): Unit =
      val waits = asked.get >= bound && caller.getState == Thread.State.WAITING
      if !waits && asked.get <= bound && done.get == 0 then
        if System.nanoTime > deadline then throw IllegalStateException("too few blocks were read")
        Thread.onSpinWait()
        awaitCaller()

    val sum = Blocks.fold(Blocks(in, line.length, "a text"), threads) { _ =>
      awaitCaller()
      done.incrementAndGet()
      1
    }(_ + _)
    sum shouldBe count + 1 // the last block is the empty rest of the text
    most.get shouldBe bound
  }

  /** The text of each block and whether it starts in rows. */
  private def cut(text: String, size: Int): Vector[(String, Boolean)] =
    val blocks = Blocks(input(text), size, "a text")
    Iterator
      .continually(blocks)
      .takeWhile(_.hasNext)
      .map(_.next())
      .map(block => (String(block.bytes, 0, block.length, UTF_8), block.startsInRows))
      .toVector

  it should "end after whole statements only, and give the rest last" in {
    cut("(1,'A'),\n(2,\n'B');\nSET a;\nUNLOCK", 12) shouldBe Vector(
      ("(1,'A'),\n(2,\n'B');\n", true),
      ("SET a;\n", false),
      ("UNLOCK", false)
    )
  }

  it should "be cut at line ends of two characters too" in {
    cut("(1,'A'),\r\n(2,'B');\r\nSET a;\r\nUNLOCK", 11) shouldBe Vector(
      ("(1,'A'),\r\n(2,'B');\r\n", true),
      ("SET a;\r\n", false),
      ("UNLOCK", false)
    )
    val windows = Many.replace("\n", "\r\n")
    folded(textOf(windows), 2, Smallest) shouldBe oneByOne(textOf(Many))
  }
