package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.RandomAccessFile
import java.nio.file.{Files, Path}

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.item.{Calendar, TimePrecision, TimeValue}

class DateBlocksSpec extends AnyFlatSpec with Matchers:

  private def rest(item: Int, month: Int = 0, day: Int = 0): Long =
    DateRecord.rest(
      item,
      TimeValue(1, month, day, TimePrecision.Day, Calendar.Gregorian),
      isBest = true,
      isUncertain = false
    )

  /** Several dates of an item in a year, and a year over the border of blocks of 3. */
  private val dates: Vector[(Long, Long)] = Vector(
    -TimeValue.LongestYear -> rest(8),
    -13798000000L -> rest(Int.MaxValue),
    -1L -> rest(5),
    0L -> rest(1),
    1L -> rest(7, 1, 1),
    1956L -> rest(3),
    1956L -> rest(3, 1, 2),
    1956L -> rest(3, 1, 3),
    1956L -> rest(3, 2, 1),
    1956L -> rest(900, 11, 25),
    TimeValue.LongestYear -> rest(2, 12, 31)
  )

  /** Writes `all` in blocks of 3 and their table, and gives where the table is. */
  private def write(file: Path, all: Vector[(Long, Long)]): (Long, Vector[DateBlocks.Start]) =
    SortedRuns.writing(file): out =>
      val writer = DateWriter(out, 1, 3)
      for (year, rest) <- all do writer.add(year, rest)
      writer.end()
      DateBlocks.writeTable(out, writer.starts)
      (writer.length, writer.starts)

  private def read(file: Path, table: Long): (Vector[(Long, Long)], Vector[DateBlocks.Start]) =
    Using.resource(RandomAccessFile(file.toFile, "r")): open =>
      val starts = DateBlocks.readTable(file, open, table, Files.size(file))
      val reader = DateReader(file, open, 0, table)
      val blocks = Iterator.continually(reader.next()).takeWhile(_.years.nonEmpty).toVector
      reader.end shouldBe table
      (blocks.flatMap(block => block.years.zip(block.rests)), starts)

  "A block of dates" should "give back what was written, also over many blocks" in {
    temporary: root =>
      for count <- 1 to dates.size do
        val file = root.resolve(s"dates-$count")
        val (table, _) = write(file, dates.take(count))
        read(file, table)(0) shouldBe dates.take(count)
  }

  "The table" should "find the blocks of each year" in {
    temporary: root =>
      val file = root.resolve("dates")
      val (table, starts) = write(file, dates)
      starts.map(_.year) shouldBe Vector(0, 3, 6, 9).map(dates(_)(0))
      starts.head.place shouldBe 0
      read(file, table)(1) shouldBe starts
      Using.resource(RandomAccessFile(file.toFile, "r")): open =>
        for (start, at) <- starts.zipWithIndex do
          val block = DateReader(file, open, start.place, table).next()
          block.years.zip(block.rests).toVector shouldBe dates.slice(at * 3, at * 3 + 3)
  }

  "A changed byte" should "be Damaged, in a block or in the table" in {
    temporary: root =>
      val file = root.resolve("dates")
      val (table, _) = write(file, dates)
      val bytes = Files.readAllBytes(file)
      for at <- bytes.indices do
        Files.write(file, bytes.updated(at, (bytes(at) ^ 4).toByte)): Unit
        withClue(s"at $at of ${bytes.length}, the table at $table: "):
          the[DumpError.Damaged].thrownBy(read(file, table)).what should include(file.toString)
      for cut <- 1 to 20 do
        Files.write(file, bytes.dropRight(cut)): Unit
        a[DumpError.Damaged] should be thrownBy read(file, table)
  }

  "Dates out of their order" should "be Damaged" in {
    temporary: root =>
      val wrong = Vector(
        "years" -> Vector(5L -> rest(1), 4L -> rest(1)),
        "items" -> Vector(5L -> rest(2), 5L -> rest(1)),
        "twice" -> Vector(5L -> rest(2), 5L -> rest(2)),
        "blocks" -> (Vector.tabulate(3)(at => 5L -> rest(at + 1)) :+ (4L -> rest(9))),
        "no item" -> Vector(5L -> rest(0)),
        "no precision" -> Vector(5L -> (rest(1) | 0xf)),
        "a year too long" -> Vector((TimeValue.LongestYear + 1) -> rest(1))
      )
      for (name, all) <- wrong do
        val file = root.resolve(name)
        val (table, _) = write(file, all)
        withClue(s"$name: ")(a[DumpError.Damaged] should be thrownBy read(file, table))
  }

  "DateRecord" should "keep every field" in {
    for
      precision <- TimePrecision.BillionYears to TimePrecision.Day
      calendar <- Calendar.values
      isBest <- Vector(true, false)
      isUncertain <- Vector(true, false)
      (item, month, day) <- Vector((Int.MaxValue, 12, 31), (1, 0, 0), (42, 7, 0))
    do
      val value = TimeValue(-44, month, day, precision, calendar)
      val rest = DateRecord.rest(item, value, isBest, isUncertain)
      DateRecord.item(rest) shouldBe item
      DateRecord.value(-44, rest) shouldBe value
      DateRecord.isBest(rest) shouldBe isBest
      DateRecord.isUncertain(rest) shouldBe isUncertain
      DateRecord.isValid(rest) shouldBe true
  }

  it should "sort by the item, and say what is no date" in {
    Vector(rest(2), rest(1, 12, 31), rest(1, 2, 1), rest(1, 1, 31)).sorted shouldBe
      Vector(rest(1, 1, 31), rest(1, 2, 1), rest(1, 12, 31), rest(2))
    for wrong <- Vector(rest(0), rest(1, 13), rest(1, 1, 32), rest(1) | 0x80, rest(1) | 0xf) do
      DateRecord.isValid(wrong) shouldBe false
  }
