package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.RandomAccessFile
import java.lang.{Byte as JByte, Long as JLong}
import java.nio.ByteBuffer
import java.nio.file.Path
import java.util.zip.CRC32

import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.{NotWhole, require}
import ua.org.wikimedia.mediawiki4s.dumps.{BulkOutput, DumpError, FolderFiles}
import ua.org.wikimedia.mediawiki4s.item.{Calendar, TimePrecision, TimeValue}

/** All of an item's date but its year, as one number that is not below 0: the item, the month, the
  * day, and a byte of flags. So those of a year are sorted by the item and then by the day.
  */
private[wikidata] object DateRecord:

  def rest(item: Int, value: TimeValue, isBest: Boolean, isUncertain: Boolean): Long =
    val flags = value.precision |
      (if value.calendar == Calendar.Julian then Julian else 0) |
      (if isBest then Best else 0) |
      (if isUncertain then Uncertain else 0)
    of(item, value.month, value.day, flags)

  def of(item: Int, month: Int, day: Int, flags: Int): Long =
    item.toLong << ItemAt | month.toLong << MonthAt | day.toLong << DayAt | flags

  def item(rest: Long): Int = (rest >>> ItemAt).toInt
  def month(rest: Long): Int = (rest >>> MonthAt).toInt & LowByte
  def day(rest: Long): Int = (rest >>> DayAt).toInt & LowByte
  def flags(rest: Long): Int = rest.toInt & LowByte

  def value(year: Long, rest: Long): TimeValue = TimeValue(
    year,
    month(rest),
    day(rest),
    precision(rest),
    if (rest & Julian) != 0 then Calendar.Julian else Calendar.Gregorian
  )

  def isBest(rest: Long): Boolean = (rest & Best) != 0
  def isUncertain(rest: Long): Boolean = (rest & Uncertain) != 0

  /** Whether it is the date of an item, and nothing stands where nothing is written. */
  def isValid(rest: Long): Boolean =
    item(rest) > 0 && (rest & Unused) == 0 && month(rest) <= Months && day(rest) <= Days &&
      precision(rest) <= TimePrecision.Day

  private def precision(rest: Long): Int = rest.toInt & Precision

  private val ItemAt = 32
  private val MonthAt = 16
  private val DayAt = 8
  private val LowByte = 0xff
  private val Precision = 0xf
  private val Julian = 1 << 4
  private val Best = 1 << 5
  private val Uncertain = 1 << 6

  /** The bits above the month, and the highest of the flags. */
  private val Unused = 0xff000080L
  private val Months = 12
  private val Days = 31

/** Writes dates, each year and [[DateRecord]] more than the one before, in blocks ([[SizedFrames]])
  * of `together`. In a block stand in columns: the first year, how much more each following one is,
  * how much more each item is than the one before in the same year, the months, the days and the
  * flags. One thread uses it.
  */
private[wikidata] final class DateWriter(
    out: BulkOutput,
    level: Int,
    together: Int = DateBlocks.Together
):

  import DateBlocks.*

  private val years = new Array[Long](together)
  private val rests = new Array[Long](together)
  private val begun = Vector.newBuilder[Start]

  // scalafix:off DisableSyntax.var
  private var held = 0
  private var written = 0L
  // scalafix:on DisableSyntax.var

  /** How many bytes are written; those that wait are not among them. */
  def length: Long = written

  /** Where each block that is written begins. */
  def starts: Vector[Start] = begun.result()

  def add(year: Long, rest: Long): Unit =
    years(held) = year
    rests(held) = rest
    held += 1
    if held == together then end()

  /** Writes what waits. */
  def end(): Unit =
    if held > 0 then
      val text = ByteBuffer.allocate(held * LongestDate)
      SevenBits.put(text, zigzag(years(0)))
      for at <- 1 until held do SevenBits.put(text, years(at) - years(at - 1))
      for at <- 0 until held do
        val item = DateRecord.item(rests(at))
        val isFirst = at == 0 || years(at) != years(at - 1)
        SevenBits.put(text, if isFirst then item else item - DateRecord.item(rests(at - 1)))
      for at <- 0 until held do text.put(DateRecord.month(rests(at)).toByte)
      for at <- 0 until held do text.put(DateRecord.day(rests(at)).toByte)
      for at <- 0 until held do text.put(DateRecord.flags(rests(at)).toByte)
      begun += Start(written, years(0))
      written += SizedFrames.write(out, text, held, level)
      held = 0

/** Reads the blocks that a [[DateWriter]] wrote from the place `from` of `file` to `until`. A block
  * that is not as it was written is [[DumpError.Damaged]]. One thread uses it.
  */
private[wikidata] final class DateReader(
    file: Path,
    open: RandomAccessFile,
    from: Long,
    until: Long
):

  import DateBlocks.*

  private val frames = SizedFrames(file, open, from, Together, LongestDate)

  // scalafix:off DisableSyntax.var
  private var lastYear = Long.MinValue
  private var lastRest = 0L
  // scalafix:on DisableSyntax.var

  /** The place after the last block that was read. */
  def end: Long = frames.end

  /** The next dates, none at the end. An interrupt ends it. */
  def next(): Block =
    if frames.end == until then NoDates
    else if frames.end > until then throw frames.damaged()
    else frames.next(blockIn)

  private def blockIn(text: ByteBuffer, size: Int): Block =
    val years = new Array[Long](size)
    val rests = new Array[Long](size)
    years(0) = unzigzag(SevenBits.get(text))
    for at <- 1 until size do years(at) = years(at - 1) + SevenBits.get(text)
    val items = new Array[Int](size)
    for at <- 0 until size do
      val isFirst = at == 0 || years(at) != years(at - 1)
      val item = SevenBits.get(text) + (if isFirst then 0 else items(at - 1))
      require(item > 0 && item <= Int.MaxValue)
      items(at) = item.toInt
    val columns = text.position
    require(text.remaining == size * ByteColumns)
    for at <- 0 until size do
      def byte(column: Int): Int = JByte.toUnsignedInt(text.get(columns + column * size + at))
      val (month, day, flags) = (byte(MonthColumn), byte(DayColumn), byte(FlagsColumn))
      rests(at) = DateRecord.of(items(at), month, day, flags)
      require(DateRecord.isValid(rests(at)) && isYear(years(at)))
      require(years(at) > lastYear || (years(at) == lastYear && rests(at) > lastRest))
      lastYear = years(at)
      lastRest = rests(at)
    text.position(text.limit): Unit
    Block(years, rests)

private[wikidata] object DateBlocks:

  /** How many dates a block has, but for the last one. */
  val Together: Int = 1 << 16

  /** Where a block begins, and the year of its first date. */
  final case class Start(place: Long, year: Long)

  /** Dates, each a year and a [[DateRecord]]. */
  final case class Block(years: Array[Long], rests: Array[Long])

  /** Writes where the blocks before it begin: each place and year, how many they are, and a
    * checksum of its own. Without that a changed year would make a reader pass over a block
    * unnoticed.
    */
  def writeTable(out: BulkOutput, starts: Vector[Start]): Unit =
    val text = ByteBuffer.allocate(starts.size * StartLength + Integer.BYTES)
    for start <- starts do text.putLong(start.place).putLong(start.year)
    text.putInt(starts.size): Unit
    out.bytes(text.array)
    out.long(checksum(text.array))

  /** The table that stands from the place `from` of `file`, where the blocks end, to `until`. */
  def readTable(file: Path, open: RandomAccessFile, from: Long, until: Long): Vector[Start] =
    try FolderFiles.naming(file)(tableIn(open, from, until))
    catch
      case _: NotWhole =>
        throw DumpError.Damaged(
          s"$file: the table at the byte $from is not as it was written: make it again"
        )

  private def tableIn(open: RandomAccessFile, from: Long, until: Long): Vector[Start] =
    val length = until - from - JLong.BYTES
    require(from >= 0 && until <= open.length && length >= Integer.BYTES && length <= Int.MaxValue)
    val bytes = new Array[Byte](length.toInt)
    open.seek(from)
    open.readFully(bytes)
    require(open.readLong() == checksum(bytes))
    val text = ByteBuffer.wrap(bytes)
    val count = (bytes.length - Integer.BYTES) / StartLength
    require(text.getInt(bytes.length - Integer.BYTES) == count)
    val starts = Vector.fill(count)(Start(text.getLong(), text.getLong()))
    require(starts.headOption.fold(from)(_.place) == 0 && starts.forall(_.place < from))
    for (one, next) <- starts.zip(starts.drop(1)) do
      require(one.place < next.place && one.year <= next.year)
    starts

  private def checksum(bytes: Array[Byte]): Long =
    val sum = CRC32()
    sum.update(bytes)
    sum.getValue

  private[wikidata] def isYear(year: Long): Boolean =
    year >= -TimeValue.LongestYear && year <= TimeValue.LongestYear

  /** A number of any sign as one that is small when it is near 0. */
  private[wikidata] def zigzag(number: Long): Long = number << 1 ^ number >> JLong.SIZE - 1
  private[wikidata] def unzigzag(number: Long): Long = number >>> 1 ^ -(number & 1)

  private[wikidata] val NoDates = Block(Array.emptyLongArray, Array.emptyLongArray)

  /** The columns that have a byte for each date, in their order. */
  private[wikidata] val MonthColumn = 0
  private[wikidata] val DayColumn = 1
  private[wikidata] val FlagsColumn = 2
  private[wikidata] val ByteColumns = 3

  /** The most bytes of a date. */
  private[wikidata] val LongestDate = 2 * SevenBits.Longest + ByteColumns

  private val StartLength = 2 * JLong.BYTES
