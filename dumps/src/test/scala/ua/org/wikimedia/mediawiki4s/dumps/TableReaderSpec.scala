package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{
  ByteArrayInputStream,
  ByteArrayOutputStream,
  EOFException,
  FilterInputStream,
  IOException,
  InputStream
}
import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.nio.file.{Files, NoSuchFileException, Path}
import java.security.MessageDigest
import java.time.LocalDate
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong}
import java.util.zip.{GZIPInputStream, GZIPOutputStream}
import java.util.{Comparator, HexFormat}

import scala.collection.mutable.ArrayBuffer
import scala.compiletime.testing.typeCheckErrors
import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{BackendStub, ResponseStub, StubBody}
import sttp.model.StatusCode
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.dumps.tables.{PageTable, RedirectTable}
import ua.org.wikimedia.mediawiki4s.id.PageId

class TableReaderSpec extends AnyFlatSpec with Matchers:

  private val Name = "xxwiki-20261201-page.sql.gz"
  private val Address = uri"https://dumps.wikimedia.org/xxwiki/20261201/xxwiki-20261201-page.sql.gz"

  private val Create =
    """-- MySQL dump
      |CREATE TABLE `page` (
      |  `page_id` int(8) unsigned NOT NULL AUTO_INCREMENT,
      |  `page_title` varbinary(255) NOT NULL DEFAULT '',
      |  `page_lang` varbinary(35) DEFAULT NULL,
      |  PRIMARY KEY (`page_id`)
      |) ENGINE=InnoDB;
      |""".stripMargin

  private val Small = (Create +
    """INSERT INTO `page` VALUES (101,'Example_page',NULL),(102,'It\'s','uk');
      |INSERT INTO `page` VALUES (103,'','de');
      |""".stripMargin).getBytes(UTF_8)

  private val SmallRows = Vector(
    (Some("101"), Some("Example_page"), None),
    (Some("102"), Some("It's"), Some("uk")),
    (Some("103"), Some(""), Some("de"))
  )

  private val LargeCount = 20000

  /** Several hundred KiB when packed, so that a cut falls well after the first rows. */
  private val Large: Array[Byte] =
    val random = Random(1)
    val rows = (1 to LargeCount).map(id => s"($id,'${random.alphanumeric.take(40).mkString}',NULL)")
    (Create + rows.mkString("INSERT INTO `page` VALUES ", ",", ";\n")).getBytes(UTF_8)

  private def gzip(bytes: Array[Byte]): Array[Byte] =
    val packed = ByteArrayOutputStream()
    Using.resource(GZIPOutputStream(packed))(_.write(bytes))
    packed.toByteArray

  private def firstHalf(bytes: Array[Byte]): Array[Byte] = bytes.take(bytes.length / 2)

  private def temporary(test: Path => Unit): Unit =
    val root = Files.createTempDirectory("table-reader-spec")
    try test(root)
    finally
      Using.resource(Files.walk(root)) { paths =>
        paths.sorted(Comparator.reverseOrder[Path]).forEach(Files.delete(_))
      }

  /** A site that answers every request with `answer`, and the run it has. */
  private final class Site(answer: () => Response[StubBody]):
    val sent = ConcurrentLinkedQueue[String]()
    private val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
      .thenRespondF { (request: GenericRequest[?, ?]) =>
        sent.add(request.uri.toString)
        answer()
      }
    val http = Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ())
    def requests: Vector[String] = sent.asScala.toVector

    def run(file: Array[Byte], store: Option[DumpStore]): DumpRun =
      val sha1 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(file))
      val dump = TableDump("page", Address, file.length.toLong, sha1)
      DumpRun("xx.wikipedia", LocalDate.of(2026, 12, 1), http, store, Map("page" -> dump))

    def run: DumpRun = run(Array.emptyByteArray, None)

  private def serving(body: => InputStream): Site = Site(() => ResponseStub.adjust(body))

  private def serving(body: Array[Byte]): Site = serving(ByteArrayInputStream(body))

  private type Values = (Option[String], Option[String], Option[String])

  private def read(reader: TableReader): (Long, Vector[Values]) =
    val rows = ArrayBuffer.empty[Values]
    val count = reader.raw("page") { row =>
      rows += ((row.text("page_id"), row.text("page_title"), row.text("page_lang")))
    }
    (count, rows.toVector)

  private val SmallRead = (3L, SmallRows)

  /** What `reader` fails with, and how many rows it gave before. */
  private def damage(reader: TableReader): (String, Int) =
    val rows = AtomicInteger()
    val error = the[DumpError.Damaged] thrownBy
      reader.raw("page")(_ => rows.incrementAndGet(): Unit)
    (error.getMessage, rows.get)

  "TableFile" should "read a gzip file, a plain file and a stream alike" in temporary { folder =>
    // The names do not tell which is which.
    val packed = Files.write(folder.resolve("page.sql"), gzip(Small))
    val plain = Files.write(folder.resolve("page.sql.gz"), Small)
    read(TableFile(packed)) shouldBe SmallRead
    read(TableFile(plain)) shouldBe SmallRead
    read(TableFile(() => ByteArrayInputStream(Small))) shouldBe SmallRead
  }

  it should "read a file of several gzip members whole" in temporary { folder =>
    val (start, end) = Small.splitAt(Small.length / 2)
    val file = Files.write(folder.resolve("page.sql.gz"), gzip(start) ++ gzip(end))
    read(TableFile(file)) shouldBe SmallRead
  }

  /** `Small` as three gzip members, each of whole statements, so that the SQL does not tell when
    * one is lost.
    */
  private val Members: Vector[Array[Byte]] =
    String(Small, UTF_8).split("(?=INSERT)").toVector.map(part => gzip(part.getBytes(UTF_8)))

  private val GzipHeader = 10

  it should "tell a cut anywhere in a later gzip member as damaged" in temporary { folder =>
    Members should have size 3
    val first = Members.head
    val second = Members(1)
    (1 until second.length).foreach { kept =>
      withClue(s"$kept bytes of the second member: ") {
        val file = Files.write(folder.resolve("page.sql.gz"), first ++ second.take(kept))
        val (message, _) = damage(TableFile(file))
        message should include("page.sql.gz: page table")
      }
    }
  }

  it should "tell a corrupt header of a later gzip member as damaged" in temporary { folder =>
    val second = Members(1)
    // The mark and the method: Java checks no other byte of a header.
    Vector(0, 1, 2).foreach { place =>
      withClue(s"byte $place: ") {
        val corrupt = second.updated(place, (second(place) ^ 0xe0).toByte)
        val file =
          Files.write(folder.resolve("page.sql.gz"), Members.head ++ corrupt ++ Members.last)
        val (_, rows) = damage(TableFile(file))
        rows shouldBe 0
      }
    }
  }

  it should "tell bytes after the last gzip member as damaged" in temporary { folder =>
    Vector(1, GzipHeader, 512).foreach { padding =>
      val bytes = gzip(Small) ++ new Array[Byte](padding)
      damage(TableFile(Files.write(folder.resolve("page.sql.gz"), bytes)))
    }
  }

  "TableReader.unpacked" should "pass on a failure of its source between gzip members" in {
    val first = Members.head
    val whole = first ++ Members(1)
    (0 until GzipHeader).foreach { more =>
      withClue(s"$more bytes of the second member: ") {
        val failure = IOException("no such device")
        val end = first.length + more
        val in = new ByteArrayInputStream(whole):
          override def read(): Int = if pos >= end then throw failure else super.read()
          override def read(into: Array[Byte], from: Int, length: Int): Int =
            if pos >= end then throw failure
            else super.read(into, from, length.min(end - pos))
        val thrown = the[IOException] thrownBy
          TableReader.unpacked(in, "page table")(_.readAllBytes())
        thrown should be theSameInstanceAs failure
      }
    }
  }

  it should "read several gzip members however few bytes arrive at a time" in {
    (1 to 99).foreach { chunk =>
      withClue(s"$chunk bytes at a time: ") {
        val in = new ByteArrayInputStream(Members.reduce(_ ++ _)):
          override def available(): Int = 0
          override def read(into: Array[Byte], from: Int, length: Int): Int =
            super.read(into, from, length.min(chunk))
        TableReader.unpacked(in, "page table")(_.readAllBytes()) shouldBe Small
      }
    }
  }

  "TableReader.GzipSource" should "have bytes available until its end, whatever its source says" in {
    val source = TableReader.GzipSource(new ByteArrayInputStream(Array[Byte](1, 2)):
      override def available(): Int = 0)
    source.available() should be > 0
    source.read() shouldBe 1
    source.available() should be > 0
    source.passed shouldBe 1L
    source.read() shouldBe 2
    source.available() shouldBe 0
    source.passed shouldBe 2L
  }

  "TableFile of a stream" should "open it anew for every read, and close it" in {
    val opened = AtomicInteger()
    val closed = AtomicInteger()
    val reader = TableFile { () =>
      opened.incrementAndGet()
      new ByteArrayInputStream(Small):
        override def close(): Unit = closed.incrementAndGet(): Unit
    }
    read(reader) shouldBe SmallRead
    an[IllegalStateException] should be thrownBy
      reader.raw("page")(_ => throw IllegalStateException("mine"))
    opened.get shouldBe 2
    closed.get shouldBe 2
  }

  it should "tell a gzip file cut in half as damaged, after the rows before the cut" in
    temporary { folder =>
      val file = Files.write(folder.resolve("page.sql.gz"), firstHalf(gzip(Large)))
      val (message, rows) = damage(TableFile(file))
      message should include("page.sql.gz: page table")
      message should not include folder.toString
      rows should (be > 0 and be < LargeCount)
    }

  it should "tell damage wherever it is in a file" in temporary { folder =>
    val packed = gzip(Small)
    val checksum = packed.length - 8
    val files = Map(
      "an empty file" -> Array.emptyByteArray,
      "one byte" -> packed.take(1),
      "a cut header" -> packed.take(5),
      "a wrong checksum" -> packed.updated(checksum, (packed(checksum) ^ 1).toByte),
      "a cut plain file" -> firstHalf(Small)
    )
    files.foreach { case (what, bytes) =>
      withClue(what) {
        val file = Files.write(folder.resolve("page.sql.gz"), bytes)
        val (message, _) = damage(TableFile(file))
        message should include("page.sql.gz: page table")
      }
    }
  }

  it should "leave a file that cannot be opened as the failure it is" in temporary { folder =>
    a[NoSuchFileException] should be thrownBy
      TableFile(folder.resolve("page.sql.gz")).raw("page")(_ => ())
  }

  it should "name only the table for a damaged stream, and leave its other failures" in {
    val cut = TableFile(() => GZIPInputStream(ByteArrayInputStream(firstHalf(gzip(Large)))))
    val (message, rows) = damage(cut)
    message should startWith("damaged dump: page table")
    rows should be > 0
    val failure = IOException("no such device")
    val failing = TableFile { () =>
      new InputStream:
        override def read(): Int = throw failure
    }
    (the[IOException] thrownBy failing.raw("page")(_ => ())) should be theSameInstanceAs failure
  }

  it should "not tell an end of the stream that an interrupt caused as damage" in {
    val failure = EOFException("interrupted")
    val interrupted = TableFile { () =>
      new InputStream:
        override def read(): Int =
          Thread.currentThread.interrupt()
          throw failure
    }
    try
      (the[IOException] thrownBy interrupted.raw("page")(_ =>
        ()
      )) should be theSameInstanceAs failure
    finally Thread.interrupted(): Unit
  }

  "RawRow" should "give its values by the names of the columns" in {
    val sql = Create.getBytes(UTF_8) ++
      "INSERT INTO `page` VALUES (101,'a\\0\\n\u00ff',NULL);\n".getBytes(ISO_8859_1)
    val seen = ArrayBuffer.empty[Array[Byte]]
    TableFile(() => ByteArrayInputStream(sql)).raw("page") { row =>
      row.columns shouldBe Vector("page_id", "page_title", "page_lang")
      row.text("page_id") shouldBe Some("101")
      row.text("page_title") shouldBe Some("a\u0000\n\ufffd")
      row.text("page_lang") shouldBe None
      row.bytes("page_lang") shouldBe None
      seen ++= row.bytes("page_title")
    } shouldBe 1L
    seen.map(_.toVector).toVector shouldBe Vector(Vector[Byte]('a', 0, '\n', -1))
  }

  it should "refuse a column the table does not have" in {
    val reader = TableFile(() => ByteArrayInputStream(Small))
    val expected = DumpError.NoColumn("page", "page_nothing")
    (the[DumpError.NoColumn] thrownBy
      reader.raw("page")(_.text("page_nothing"): Unit)) shouldBe expected
    (the[DumpError.NoColumn] thrownBy
      reader.raw("page")(_.bytes("page_nothing"): Unit)) shouldBe expected
  }

  private val Sized =
    """CREATE TABLE `page` (
      |  `page_id` int(8) unsigned NOT NULL AUTO_INCREMENT,
      |  `page_title` varbinary(255) NOT NULL DEFAULT '',
      |  `page_new` int(8) DEFAULT NULL,
      |  `page_len` int(8) unsigned NOT NULL DEFAULT 0,
      |  PRIMARY KEY (`page_id`)
      |) ENGINE=InnoDB;
      |INSERT INTO `page` VALUES (103,'Example_page',NULL,2048),(101,'It\'s',1,0);
      |INSERT INTO `page` VALUES (102,'',NULL,7);
      |""".stripMargin

  private val SizedFields = PageTable.id ++ PageTable.title ++ PageTable.length

  private def textOf(sql: String): TableReader =
    TableFile(() => ByteArrayInputStream(sql.getBytes(UTF_8)))

  "foreach" should "give the selected columns of every row in the dump's order, and their count" in {
    val rows = ArrayBuffer.empty[(PageId, String, Long)]
    val count = textOf(Sized).foreach(PageTable)(SizedFields) { page =>
      rows += ((page.id, page.title, page.length))
    }
    count shouldBe 3L
    rows.toVector shouldBe Vector(
      (PageId(103), "Example_page", 2048L),
      (PageId(101), "It's", 0L),
      (PageId(102), "", 7L)
    )
  }

  it should "give rows that stay as they are when the next one is read" in {
    val kept = ArrayBuffer.empty[SizedFields.Row]
    textOf(Sized).foreach(PageTable)(SizedFields)(kept += _)
    kept.map(_.title).toVector shouldBe Vector("Example_page", "It's", "")
    kept.map(_.length).toVector shouldBe Vector(2048L, 0L, 7L)
  }

  it should "count no rows in a table without any, and still refuse a column it lacks" in {
    val calls = AtomicInteger()
    val empty = textOf(Create)
    empty.foreach(PageTable)(PageTable.id)(_ => calls.incrementAndGet(): Unit) shouldBe 0L
    (the[DumpError.NoColumn] thrownBy
      empty.foreach(PageTable)(PageTable.length)(_ => calls.incrementAndGet(): Unit)) shouldBe
      DumpError.NoColumn("page", "page_len")
    calls.get shouldBe 0
  }

  it should "refuse a column the table lacks before the first row" in {
    val calls = AtomicInteger()
    (the[DumpError.NoColumn] thrownBy
      TableFile(() => ByteArrayInputStream(Small))
        .foreach(PageTable)(SizedFields)(_ => calls.incrementAndGet(): Unit)) shouldBe
      DumpError.NoColumn("page", "page_len")
    calls.get shouldBe 0
  }

  it should "name the file and the column of a value that does not read, not the value" in
    temporary { folder =>
      val sql = Sized.replace("(102,'',NULL,7)", "(102,'',NULL,'secret')")
      val file = Files.write(folder.resolve("page.sql.gz"), gzip(sql.getBytes(UTF_8)))
      val calls = AtomicInteger()
      (the[DumpError.Damaged] thrownBy
        TableFile(file)
          .foreach(PageTable)(SizedFields)(_ => calls.incrementAndGet(): Unit)) shouldBe
        DumpError.Damaged("page.sql.gz: page table: a value of the column page_len does not read")
      calls.get shouldBe 2
    }

  it should "tell a cut file as damaged, after the rows before the cut" in temporary { folder =>
    val file = Files.write(folder.resolve("page.sql.gz"), firstHalf(gzip(Large)))
    val calls = AtomicInteger()
    val error = the[DumpError.Damaged] thrownBy
      TableFile(file).foreach(PageTable)(PageTable.id)(_ => calls.incrementAndGet(): Unit)
    error.getMessage should include("page.sql.gz: page table")
    calls.get should (be > 0 and be < LargeCount)
  }

  it should "pass on what the caller throws as it is, once" in {
    val failures = Vector[Throwable](
      IllegalStateException("mine"),
      IOException("mine"),
      NumberFormatException("mine"),
      DumpError.Damaged("mine")
    )
    failures.foreach { failure =>
      withClue(s"$failure: ") {
        val calls = AtomicInteger()
        val thrown = the[Throwable] thrownBy
          textOf(Sized).foreach(PageTable)(SizedFields) { _ =>
            calls.incrementAndGet()
            throw failure
          }
        thrown should be theSameInstanceAs failure
        calls.get shouldBe 1
      }
    }
  }

  it should "refuse a run without the table before any request" in {
    val site = serving(gzip(Small))
    val run = DumpRun("xx.wikipedia", LocalDate.of(2026, 12, 1), site.http, None, Map.empty)
    a[DumpError.NoTable] should be thrownBy run.foreach(PageTable)(PageTable.id)(_ => ())
    site.requests shouldBe empty
  }

  it should "not compile for the columns of another table or one not selected" in {
    typeCheckErrors("textOf(Sized).foreach(PageTable)(PageTable.id)(p => p.id: Unit)") shouldBe
      empty
    typeCheckErrors(
      "textOf(Sized).foreach(PageTable)(PageTable.id)(p => p.title: Unit)"
    ) should not be empty
    typeCheckErrors(
      "textOf(Sized).foreach(PageTable)(RedirectTable.from)(_ => ())"
    ) should not be empty
  }

  /** What a fold of `reader` fails with. */
  private def foldDamage(reader: TableReader): String =
    (the[DumpError.Damaged] thrownBy
      reader.fold(PageTable)(PageTable.id)(0)((rows, _) => rows + 1, _ + _)).getMessage

  "fold" should "tell a cut file as damaged, naming it" in temporary { folder =>
    Vector(gzip(Small), gzip(Large)).foreach { packed =>
      val file = Files.write(folder.resolve("page.sql.gz"), firstHalf(packed))
      foldDamage(TableFile(file)) should include("page.sql.gz: page table")
    }
  }

  it should "tell a run's body that breaks off as damaged, naming its address" in {
    val site = serving(firstHalf(gzip(Large)))
    foldDamage(site.run) should include(s"$Address: page table")
    site.requests should have size 1
  }

  "DumpRun" should "give a table's rows as they stream" in {
    val site = serving(gzip(Small))
    read(site.run) shouldBe SmallRead
    site.requests shouldBe Vector(Address.toString)
  }

  it should "download a table once with a store" in temporary { folder =>
    val file = gzip(Small)
    val site = serving(file)
    val run = site.run(file, Some(DumpStore(folder)))
    read(run) shouldBe SmallRead
    read(run) shouldBe SmallRead
    site.requests shouldBe Vector(Address.toString)
    val sha1 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(file))
    Files.readAllBytes(folder.resolve(Name.replace(".sql.gz", s".$sha1.sql.gz"))) shouldBe file
  }

  it should "refuse a table it does not have before any request" in {
    val site = serving(gzip(Small))
    (the[DumpError.NoTable] thrownBy site.run.raw("redirect")(_ => ())) shouldBe
      DumpError.NoTable("redirect", "xxwiki 20261201")
    site.requests shouldBe empty
  }

  it should "tell a missing file and a refusal as such" in {
    def answering(code: StatusCode) =
      Site(() => ResponseStub.adjust(Array.emptyByteArray, code)).run
    (the[DumpError.NoFile] thrownBy answering(StatusCode.NotFound).raw("page")(_ => ())) shouldBe
      DumpError.NoFile(Address.toString)
    (the[DumpError.Http] thrownBy answering(StatusCode.Forbidden).raw("page")(_ => ())) shouldBe
      DumpError.Http(403, Address.toString)
  }

  it should "ask again while the server is busy, before a row is given" in {
    val answers = Iterator[() => Response[StubBody]](
      () => ResponseStub.adjust(Array.emptyByteArray, StatusCode.ServiceUnavailable),
      () => ResponseStub.adjust(Array.emptyByteArray, StatusCode.TooManyRequests),
      () => ResponseStub.adjust(ByteArrayInputStream(gzip(Small)))
    )
    val site = Site(() => answers.next()())
    read(site.run) shouldBe SmallRead
    site.requests shouldBe Vector.fill(3)(Address.toString)
  }

  it should "leave a connection that never opens as sttp's failure, after its attempts" in {
    val site = Site { () =>
      throw SttpClientException.ConnectException(basicRequest.get(Address), IOException("refused"))
    }
    a[SttpClientException] should be thrownBy site.run.raw("page")(_ => ())
    site.requests should have size 6
  }

  it should "read several gzip members whole when the next has not arrived yet" in {
    val (start, end) = Small.splitAt(Small.length / 2)
    val first = gzip(start)
    val body = new ByteArrayInputStream(first ++ gzip(end)):
      override def available(): Int = 0
      override def read(into: Array[Byte], from: Int, length: Int): Int =
        val here = if pos < first.length then first.length - pos else length
        super.read(into, from, length.min(here))
    read(serving(body).run) shouldBe SmallRead
  }

  private def failingHalfWay(fail: () => Nothing): InputStream =
    val packed = gzip(Large)
    val half = packed.length / 2
    new ByteArrayInputStream(packed):
      override def read(into: Array[Byte], from: Int, length: Int): Int =
        if pos >= half then fail()
        else super.read(into, from, length.min(half - pos))

  it should "tell a body that breaks off as damaged, naming its address, and not ask again" in {
    val bodies = Vector[() => InputStream](
      () => failingHalfWay(() => throw IOException("connection reset")),
      () => ByteArrayInputStream(firstHalf(gzip(Large)))
    )
    bodies.foreach { body =>
      val site = serving(body())
      val (message, rows) = damage(site.run)
      message should include(s"$Address: page table")
      rows should (be > 0 and be < LargeCount)
      site.requests should have size 1
    }
  }

  it should "name the address of a damaged file in its store" in temporary { folder =>
    val file = firstHalf(gzip(Large))
    val (message, rows) = damage(serving(file).run(file, Some(DumpStore(folder))))
    message should include(s"$Address: page table")
    rows should be > 0
  }

  it should "not tell an interrupt as damage" in {
    val failure = IOException("interrupted")
    val site = serving(failingHalfWay { () =>
      Thread.currentThread.interrupt()
      throw failure
    })
    try
      (the[IOException] thrownBy site.run.raw("page")(_ => ())) should be theSameInstanceAs failure
    finally Thread.interrupted(): Unit
    site.requests should have size 1
  }

  it should "stop the download and close it when the caller fails" in {
    val packed = gzip(Large)
    val taken = AtomicLong()
    val closed = AtomicInteger()
    val site = serving(new FilterInputStream(ByteArrayInputStream(packed)):
      override def read(into: Array[Byte], from: Int, length: Int): Int =
        val count = super.read(into, from, length)
        taken.addAndGet(count.toLong)
        count
      override def close(): Unit = closed.incrementAndGet(): Unit)
    an[IllegalStateException] should be thrownBy
      site.run.raw("page")(_ => throw IllegalStateException("mine"))
    taken.get should be < packed.length.toLong
    closed.get should be > 0
  }

  "Every reader" should "pass on what the caller throws as it is, once" in temporary { folder =>
    val packed = gzip(Small)
    val file = Files.write(folder.resolve("page.sql.gz"), packed)
    val streamed = serving(packed)
    val kept = serving(packed)
    val readers = Map(
      "a file" -> TableFile(file),
      "a stream" -> TableFile(() => ByteArrayInputStream(Small)),
      "a run" -> streamed.run,
      "a run with a store" -> kept.run(packed, Some(DumpStore(folder.resolve("store"))))
    )
    val failures = Vector[Throwable](
      IllegalStateException("mine"),
      IOException("mine"),
      EOFException("mine"),
      SttpClientException.ReadException(basicRequest.get(Address), IOException("mine")),
      SttpClientException.ConnectException(basicRequest.get(Address), IOException("mine")),
      DumpError.Damaged("mine"),
      InterruptedException("mine"),
      AssertionError("mine")
    )
    val reads = Map[String, (TableReader, () => Nothing) => Any](
      "raw" -> ((reader, fail) => reader.raw("page")(_ => fail())),
      "foreach" -> ((reader, fail) => reader.foreach(PageTable)(PageTable.id)(_ => fail())),
      "fold" -> ((reader, fail) => reader.fold(PageTable)(PageTable.id)(0)((_, _) => fail(), _ + _))
    )
    for
      (what, reader) <- readers
      (how, read) <- reads
      failure <- failures
    do
      withClue(s"$how of $what, $failure: ") {
        val rows = AtomicInteger()
        val thrown = the[Throwable] thrownBy read(
          reader,
          () =>
            rows.incrementAndGet()
            throw failure
        )
        thrown should be theSameInstanceAs failure
        rows.get shouldBe 1
      }
    streamed.requests should have size (failures.size * reads.size).toLong
    kept.requests should have size 1
  }
