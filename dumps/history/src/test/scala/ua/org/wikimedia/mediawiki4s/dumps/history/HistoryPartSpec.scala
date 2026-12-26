package ua.org.wikimedia.mediawiki4s.dumps.history

import java.io.{ByteArrayInputStream, ByteArrayOutputStream, IOException, InputStream}
import java.nio.file.{Files, Path}
import java.time.format.DateTimeFormatter
import java.time.{Instant, YearMonth, ZoneOffset}
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong}

import scala.util.Random

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.id.RevisionId

class HistoryPartSpec extends AnyFlatSpec with Matchers:

  private val Name =
    PartName(HistoryVersion(YearMonth.of(2026, 11)), Rows.Wiki, PartSpan.OfYear(2025))
  private val Part = HistoryPart(Name, Path.of("history", Name.fileName))

  private val From = Instant.parse("2025-03-01T00:00:00Z")
  private val Until = Instant.parse("2025-04-01T00:00:00Z")

  private val TimeFormat =
    DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.S").withZone(ZoneOffset.UTC)

  /** The line of a revision `id` saved at `at`, but for `changes`. */
  private def edit(id: Long, at: Instant, changes: (String, String)*): Array[Byte] =
    val own = Seq("revision" -> id.toString, "time" -> TimeFormat.format(at))
    Rows.line(own ++ changes*)

  /** An edit in the span, `seconds` after its start. */
  private def inside(id: Long, seconds: Long, changes: (String, String)*): Array[Byte] =
    edit(id, From.plusSeconds(seconds), changes*)

  /** Text that does not pack to almost nothing, the same for the same `seed`. */
  private def noise(seed: Int): String = Random(seed).alphanumeric.take(40).mkString

  private def text(lines: Array[Byte]*): Array[Byte] =
    lines.toArray.flatMap(_ :+ '\n'.toByte)

  /** `bytes` as one bzip2 stream with blocks of 100 kB. */
  private def bzip2(bytes: Array[Byte]): Array[Byte] =
    val packed = ByteArrayOutputStream()
    val out = BZip2CompressorOutputStream(packed, 1)
    out.write(bytes)
    out.close()
    packed.toByteArray

  /** What a read gave: the ids in order, and its counts. */
  private case class Got(ids: Vector[Long], read: HistoryRead)

  private def got(read: (RevisionRow => Unit) => HistoryRead): Got =
    val ids = Vector.newBuilder[Long]
    val counts = read(row => ids += row.revision.value)
    Got(ids.result(), counts)

  private def readPacked(packed: Array[Byte], from: Instant = From, until: Instant = Until): Got =
    got(HistoryPart.read(Part, ByteArrayInputStream(packed), from, until))

  private def readLines(lines: Array[Byte]*): Got = readPacked(bzip2(text(lines*)))

  private def damage(read: => Got): String =
    val message = intercept[DumpError.Damaged](read).getMessage
    message should include(Name.fileName)
    message

  private def withPart(packed: Array[Byte])(test: (Path, HistoryPart) => Unit): Unit =
    temporary { folder =>
      val path = Files.write(folder.resolve(Name.fileName), packed)
      test(path, HistoryPart(Name, path))
    }

  "A part" should "give the revisions from the start, included, to the end, not included" in
    withPart(
      bzip2(
        text(
          edit(1, From.minusSeconds(1)),
          edit(2, From),
          edit(3, Until.minusSeconds(1)),
          edit(4, Until),
          edit(5, Until.plusSeconds(1))
        )
      )
    )((_, part) => got(part.revisions(From, Until)) shouldBe Got(Vector(2, 3), HistoryRead(2, 0)))

  it should "tell that its file is gone" in withPart(bzip2(text(inside(1, 0)))) { (path, part) =>
    Files.delete(path)
    the[DumpError.NoFile] thrownBy part.revisions(From, Until)(_ => ()) shouldBe
      DumpError.NoFile(path.toString)
    the[DumpError.NoFile] thrownBy part.size shouldBe DumpError.NoFile(path.toString)
  }

  it should "name the place of its file when that is damaged" in withPart("no bzip2".getBytes) {
    (path, part) =>
      (the[DumpError.Damaged] thrownBy part.revisions(From, Until)(_ => ())) shouldBe
        DumpError.Damaged(s"$path: cut short or corrupt")
  }

  it should "tell the length of its file as it is now" in withPart("seven b".getBytes) {
    (path, part) =>
      part.size shouldBe 7
      Files.writeString(path, "ten bytes.")
      part.size shouldBe 10
  }

  it should "tell how much of its file is read, the whole of it by the end, and not row by row" in {
    val lines = Vector.tabulate(20000)(n =>
      inside(n + 1, n, "pageDeleted" -> (n % 2 == 0).toString, "summary" -> noise(n))
    )
    withPart(bzip2(text(lines*))) { (_, part) =>
      def told(read: (Long => Unit) => HistoryRead): (Vector[Long], HistoryRead) =
        val heard = Vector.newBuilder[Long]
        val counts = read(bytes => heard += bytes)
        (heard.result(), counts)
      val ways = Vector(
        told(part.revisions(From, Until, _)(_ => ())),
        told(part.edits(From, Until, _)(_ => (), _ => ()))
      )
      for (heard, read) <- ways do
        read shouldBe HistoryRead(10000, 10000)
        heard shouldBe heard.sorted.distinct
        heard.size should (be > 2 and be < 100)
        heard.last shouldBe part.size
    }
  }

  it should "tell no more than was read when the span ends early" in {
    val first = inside(1, 0)
    val rest = Vector.tabulate(20000)(n => edit(n + 2, Until.plusSeconds(n), "summary" -> noise(n)))
    withPart(bzip2(text(first +: rest*))) { (_, part) =>
      val last = AtomicLong()
      part.revisions(From, Until, last.set(_))(_ => ()) shouldBe HistoryRead(1, 0)
      last.get should (be > 0L and be < part.size)
    }
  }

  it should "refuse a span that ends before it starts, without opening the file" in
    withPart(bzip2(text(inside(1, 0)))) { (path, part) =>
      Files.delete(path)
      val error = the[IllegalArgumentException] thrownBy part.revisions(Until, From)(_ => ())
      error.getMessage shouldBe s"a span from $Until to $From ends before it starts"
    }

  it should "count the deleted revisions of the span only, and give none of them" in {
    val deleted = "pageDeleted" -> "true"
    readLines(
      edit(1, From.minusSeconds(1), deleted),
      edit(2, From, deleted),
      inside(3, 1),
      inside(4, 2, "deletedWithPage" -> "true"),
      edit(5, Until, deleted)
    ) shouldBe Got(Vector(3), HistoryRead(1, 2))
  }

  it should "give the deleted ones too when asked, among the others in the order of time" in
    withPart(
      bzip2(
        text(
          edit(1, From.minusSeconds(1), "pageDeleted" -> "true"),
          inside(2, 0),
          inside(3, 1, "pageDeleted" -> "true"),
          inside(4, 2, "deletedWithPage" -> "true"),
          inside(5, 3),
          edit(6, Until, "pageDeleted" -> "true")
        )
      )
    ) { (_, part) =>
      val seen = Vector.newBuilder[(String, Long)]
      part.edits(From, Until)(
        row => seen += "standing" -> row.revision.value,
        row => seen += "deleted" -> row.revision.value
      ) shouldBe HistoryRead(2, 2)
      seen.result() shouldBe
        Vector("standing" -> 2, "deleted" -> 3, "deleted" -> 4, "standing" -> 5)
      an[IllegalArgumentException] should be thrownBy part.edits(Until, From)(_ => (), _ => ())
    }

  it should "read the values of a deleted one only for who asks for it" in
    withPart(bzip2(text(inside(1, 0, "pageDeleted" -> "true", "page" -> "12x34")))) { (_, part) =>
      part.revisions(From, Until)(_ => ()) shouldBe HistoryRead(0, 1)
      damage(Got(Vector.empty, part.edits(From, Until)(_ => (), _ => ()))) should
        include("row 1: column 28 (page_id)")
    }

  it should "pass over the events of pages and users, with a time or without" in {
    readLines(
      inside(1, 0),
      inside(2, 1, "entity" -> "page"),
      Rows.line("entity" -> "user", "time" -> ""),
      inside(3, 1)
    ) shouldBe Got(Vector(1, 3), HistoryRead(2, 0))
  }

  it should "give rows of one time in the file's order" in {
    readLines(inside(9, 5), inside(7, 5), inside(8, 5)).ids shouldBe Vector(9, 7, 8)
  }

  it should "give nothing for a file without rows, and for a span that ends as it starts" in {
    readLines().read shouldBe HistoryRead(0, 0)
    readPacked(bzip2(text(inside(1, 0))), From, From).read shouldBe HistoryRead(0, 0)
  }

  it should "read a last row without its line end" in {
    readPacked(bzip2(text(inside(1, 0)) ++ inside(2, 1))).ids shouldBe Vector(1, 2)
  }

  it should "read all the bzip2 streams of a file, a row across two of them as well" in {
    val whole = text((1L to 3L).map(id => inside(id, id))*)
    val at = whole.length / 2
    readPacked(bzip2(whole.take(at)) ++ bzip2(whole.drop(at))).ids shouldBe Vector(1, 2, 3)
  }

  it should "read rows of many lengths over many blocks" in {
    val random = Random(1)
    val rows = (1L to 3000L).map { id =>
      inside(id, id, "summary" -> random.alphanumeric.take(random.nextInt(500)).mkString)
    }
    readLines(rows*) shouldBe Got((1L to 3000L).toVector, HistoryRead(3000, 0))
  }

  it should "read a row longer than what is unpacked at a time" in {
    val long = "x" * 300000
    val summaries = Vector.newBuilder[Option[String]]
    val packed = bzip2(text(inside(1, 0), inside(2, 1, "summary" -> long), inside(3, 2)))
    HistoryPart.read(Part, ByteArrayInputStream(packed), From, Until)(row =>
      summaries += row.summary
    ) shouldBe HistoryRead(3, 0)
    summaries.result()(1) shouldBe Some(long)
  }

  it should "refuse a row that does not end, not keep it in memory" in {
    damage(readPacked(bzip2(text(inside(1, 0)) ++ Array.fill(20000000)('x'.toByte)))) should
      include("row 2: longer than")
  }

  "A file cut short" should "be damaged wherever it is cut, also without its end only" in {
    val packed = bzip2(text(inside(1, 0), inside(2, 1)))
    for length <- packed.indices do
      withClue(s"$length bytes: ")(damage(readPacked(packed.take(length))))
  }

  it should "be damaged when a later stream is cut" in {
    val first = bzip2(text(inside(1, 0)))
    val packed = first ++ bzip2(text(inside(2, 1)))
    for length <- first.length + 1 until packed.length do
      withClue(s"$length bytes: ")(damage(readPacked(packed.take(length))))
  }

  it should "be read when all of the span was before the cut" in {
    val random = Random(1)
    val after =
      (3L to 2000L).map(id => edit(id, Until, "summary" -> random.alphanumeric.take(200).mkString))
    val packed = bzip2(text(inside(1, 0) +: after*))
    readPacked(packed.take(packed.length - 1)).ids shouldBe Vector(1)
  }

  "A changed byte" should "be damaged, and so should bytes after the last stream" in {
    val packed = bzip2(text(inside(1, 0), inside(2, 1)))
    val middle = packed.length / 2
    damage(readPacked(packed.updated(middle, (packed(middle) ^ 1).toByte)))
    damage(readPacked(packed ++ Array[Byte](0, 0, 0, 0)))
  }

  "A row earlier than the one before it" should "be damaged, naming the row and the column" in {
    val message = damage(readLines(inside(1, 5), inside(2, 4)))
    message should include("row 2: column 4 (event_timestamp)")
    message should not include "2025-03"
  }

  it should "be damaged before the span, after a row without a time and in any entity" in {
    damage(readLines(edit(1, From.minusSeconds(5)), edit(2, From.minusSeconds(6)))) should
      include("row 2:")
    damage(
      readLines(
        inside(1, 5),
        Rows.line("entity" -> "user", "time" -> ""),
        inside(2, 4, "entity" -> "page")
      )
    ) should include("row 3:")
    damage(readLines(inside(1, 5), inside(2, 4, "pageDeleted" -> "true"))) should include("row 2:")
  }

  "A row of another layout" should "stop the read, after the rows before it" in {
    val short = Rows.bytes(Rows.values().init)
    val ids = Vector.newBuilder[Long]
    val packed = bzip2(text(inside(1, 0), inside(2, 1), short, inside(3, 2)))
    val error = intercept[DumpError.Damaged](
      HistoryPart.read(Part, ByteArrayInputStream(packed), From, Until)(row =>
        ids += row.revision.value
      )
    )
    error.getMessage should include("row 3: 77 columns")
    ids.result() shouldBe Vector(1, 2)
    damage(readLines(inside(1, 0), Array.emptyByteArray)) should include("row 2: 1 columns")
  }

  "An unreadable value" should "not stop the read before the span or at its end, only inside" in {
    val bad = "page" -> "12x34"
    readLines(edit(1, From.minusSeconds(1), bad), inside(2, 0), edit(3, Until, bad)).ids shouldBe
      Vector(2)
    damage(readLines(inside(1, 0), inside(2, 1, bad))) should include("row 2: column 28 (page_id)")
  }

  "A row after the end of the span" should "not be looked at" in {
    readLines(inside(1, 0), edit(2, Until), Rows.bytes(Rows.values().init)).ids shouldBe Vector(1)
  }

  /** `packed` as a stream that counts how often it is closed. */
  private final class Closing(packed: Array[Byte]) extends ByteArrayInputStream(packed):
    val closed: AtomicInteger = AtomicInteger(0)
    override def close(): Unit = closed.incrementAndGet(): Unit

  "The file" should "be closed after a read, one that stops early and one that fails" in {
    val whole = Closing(bzip2(text(inside(1, 0))))
    HistoryPart.read(Part, whole, From, Until)(_ => ())
    whole.closed.get should be > 0
    val stopped = Closing(bzip2(text(edit(1, Until), edit(2, Until))))
    HistoryPart.read(Part, stopped, From, Until)(_ => ())
    stopped.closed.get should be > 0
    val damaged = Closing(Array[Byte](1, 2, 3))
    a[DumpError.Damaged] should be thrownBy HistoryPart.read(Part, damaged, From, Until)(_ => ())
    damaged.closed.get should be > 0
  }

  it should "be closed when `use` fails, whose failure reaches the caller as it is" in {
    val file = Closing(bzip2(text(inside(1, 0), inside(2, 1))))
    val failure = IOException("the caller's own")
    val seen = Vector.newBuilder[RevisionId]
    val thrown = intercept[IOException](HistoryPart.read(Part, file, From, Until) { row =>
      seen += row.revision
      throw failure
    })
    thrown should be theSameInstanceAs failure
    seen.result() shouldBe Vector(RevisionId(1))
    file.closed.get should be > 0
  }

  it should "be closed when the thread is interrupted, which ends the read" in {
    val rows = (1L to 3000L).map(id => inside(id, id))
    val file = Closing(bzip2(text(rows*)))
    val seen = AtomicInteger()
    try
      an[InterruptedException] should be thrownBy HistoryPart.read(Part, file, From, Until) { _ =>
        seen.incrementAndGet(): Unit
        Thread.currentThread.interrupt()
      }
      Thread.currentThread.isInterrupted shouldBe false
    finally Thread.interrupted(): Unit
    seen.get should (be > 0 and be < rows.length)
    file.closed.get should be > 0
  }

  it should "fail as it does when it cannot be read, which is not damage" in {
    val failure = IOException("the disk's own")
    val packed = bzip2(text(inside(1, 0)))
    for length <- Seq(0, packed.length / 2) do
      val broken = new InputStream:
        private val start = ByteArrayInputStream(packed, 0, length)
        override def read(): Int =
          val byte = start.read()
          if byte < 0 then throw failure else byte
      intercept[IOException](
        HistoryPart.read(Part, broken, From, Until)(_ => ())
      ) should be theSameInstanceAs failure
  }
