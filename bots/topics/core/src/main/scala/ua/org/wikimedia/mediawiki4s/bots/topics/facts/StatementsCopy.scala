package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.io.*
import java.lang.Long as JLong
import java.nio.ByteBuffer
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.{Files, Path}
import java.time.temporal.ChronoField
import java.time.{Instant, LocalDate}
import java.util.zip.{CRC32C, CheckedInputStream, CheckedOutputStream}

import scala.annotation.tailrec
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** A copy of a file of [[Statements]] that is read in a fraction of the time, beside the file. The
  * text stays the source: the copy names the text's size and the time of its last change, and one
  * that is missing, of another text, of another format, cut short or changed by a byte is made
  * again from the text.
  *
  * {{{
  * Int      the length of the header in bytes
  * header   the format; Long the text's size; Long and Int the seconds and nanoseconds of its last
  *          change; the wiki; Long the day, as the days since 1970-01-01; the origin, and Int n and
  *          the n sets, each as the text's first line has it; Int n and the n properties, each with
  *          Int the number of its statements
  * Long     the statements of each property, as [[Statements]] holds them by item
  * Long     the CRC-32C of all the bytes before it
  * Long     the end mark
  * }}}
  */
private[topics] object StatementsCopy:

  /** Raised when the layout changes, or what statements hold. */
  private val Format = "mediawiki4s topics statements copy 3"

  private val Ending = ".mediawiki4s-copy"

  /** The sum and the end mark. */
  private val LongsAtEnd = 2

  /** `mw4sStmt` in ASCII. */
  private val EndMark = 0x6d77347353746d74L

  /** How many numbers are read or written at once. */
  private val Together = 1 << 17

  private final case class Header(
      wiki: String,
      day: LocalDate,
      origin: StatementOrigin,
      sets: Vector[Wanted],
      counts: Vector[(Property, Int)]
  )

  /** The copy of the file `text`. */
  def of(text: Path): Path = text.resolveSibling(s"${text.getFileName.toString}$Ending")

  /** The statements of the file `text`, as [[Statements.read]] gives them, from its copy when that
    * holds them; else the copy is made, and done without when it cannot be written.
    */
  def read(text: Path): Either[ReadError, Statements] =
    // Before the text is read: when that is replaced meanwhile, the copy is of another one.
    val stamp = stamped(text)
    load(of(text), stamp).toRight(()).left.flatMap { _ =>
      val found = Statements.read(text)
      found.foreach(save(_, stamp, of(text)))
      found
    }

  /** Writes `statements` to the file `text`, and their copy beside it. */
  def keep(statements: Statements, text: Path): Unit = keep(statements, text, () => ())

  /** The same, `placed` being run when the text is in its place and its copy is not made yet. */
  def keep(statements: Statements, text: Path, placed: () => Unit): Unit =
    // Another process may put a text of its own there as soon as this one is in its place.
    val stamp = StatementsFile.write(statements, text, stamped)
    placed()
    save(statements, stamp, of(text))

  /** What tells the text from another: the format, its size and the time of its last change. */
  private def stamped(text: Path): Array[Byte] =
    val found = Files.readAttributes(text, classOf[BasicFileAttributes])
    val time: Instant = found.lastModifiedTime.toInstant
    bytes { out =>
      out.writeUTF(Format)
      out.writeLong(found.size)
      out.writeLong(time.getEpochSecond)
      out.writeInt(time.getNano)
    }

  private def bytes(write: DataOutputStream => Unit): Array[Byte] =
    val held = ByteArrayOutputStream()
    val out = DataOutputStream(held)
    write(out)
    out.flush()
    held.toByteArray

  private def save(statements: Statements, stamp: Array[Byte], file: Path): Unit =
    val sorted = statements.sorted
    val header = stamp ++ bytes { out =>
      out.writeUTF(statements.wiki)
      out.writeLong(statements.date.toEpochDay)
      out.writeUTF(StatementsFile.cell(statements.origin))
      out.writeInt(statements.fetched.size)
      statements.fetched.foreach(set => out.writeUTF(StatementsFile.cell(set)))
      out.writeInt(sorted.size)
      sorted.foreach { (property, pairs) =>
        out.writeUTF(property.text)
        out.writeInt(pairs.length)
      }
    }
    try
      Replacement.whole(file) { part =>
        val sum = CRC32C()
        Using.resource(DataOutputStream(CheckedOutputStream(Files.newOutputStream(part), sum))) {
          out =>
            out.writeInt(header.length)
            out.write(header)
            sorted.foreach((_, pairs) => written(pairs, out))
            out.writeLong(sum.getValue)
            out.writeLong(EndMark)
        }
      }
    catch case _: IOException => ()

  private def written(pairs: IArray[Long], out: OutputStream): Unit =
    val buffer = ByteBuffer.allocate(Together * JLong.BYTES)
    pairs.indices.by(Together).foreach { from =>
      val count = math.min(Together, pairs.length - from)
      buffer.asLongBuffer().put(IArray.genericWrapArray(pairs).slice(from, from + count).toArray)
      out.write(buffer.array, 0, count * JLong.BYTES)
    }

  /** The statements of the copy `file`, when it is whole and starts with `stamp`. */
  private def load(file: Path, stamp: Array[Byte]): Option[Statements] =
    try
      val sum = CRC32C()
      Using.resource(DataInputStream(CheckedInputStream(Files.newInputStream(file), sum))) { in =>
        val size = Files.size(file)
        for
          length <- Some(in.readInt()).filter(length => length >= stamp.length && length <= size)
          bytes = in.readNBytes(length)
          if bytes.startsWith(stamp)
          header <- header(DataInputStream(ByteArrayInputStream(bytes.drop(stamp.length))))
          longs = header.counts.map((_, count) => count.toLong).sum + LongsAtEnd
          if size == Integer.BYTES + length + longs * JLong.BYTES
          pairs = header.counts.map((property, count) => property -> read(in, count))
          found = sum.getValue
          if in.readLong() == found && in.readLong() == EndMark
        yield Statements.ofSorted(header.wiki, header.day, header.sets, header.origin, pairs)
      }
    // Missing, cut, or not to be read: the text is there.
    catch case _: IOException => None

  private def header(in: DataInputStream): Option[Header] =
    val wiki = in.readUTF()
    val day = in.readLong()
    val origin = StatementsFile.origin(in.readUTF())
    val sets = Vector.fill(in.readInt())(in.readUTF()).map(StatementsFile.set(wiki, _))
    val counts = Vector.fill(in.readInt())(Property.parse(in.readUTF()) -> in.readInt())
    val isWhole = ChronoField.EPOCH_DAY.range.isValidValue(day) && sets.forall(_.isDefined) &&
      counts.forall((property, count) => property.isDefined && count >= 0)
    origin.filter(_ => isWhole).map { from =>
      val known = counts.collect { case (Some(property), count) => property -> count }
      Header(wiki, LocalDate.ofEpochDay(day), from, sets.flatten, known)
    }

  private def read(in: DataInputStream, count: Int): Array[Long] =
    val pairs = new Array[Long](count)
    val bytes = new Array[Byte](Together * JLong.BYTES)
    @tailrec def from(at: Int): Unit =
      if at < count then
        val part = math.min(Together, count - at)
        in.readFully(bytes, 0, part * JLong.BYTES)
        ByteBuffer.wrap(bytes).asLongBuffer().get(pairs, at, part)
        from(at + part)
    from(0)
    pairs
