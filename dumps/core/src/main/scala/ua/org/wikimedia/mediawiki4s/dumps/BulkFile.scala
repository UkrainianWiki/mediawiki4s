package ua.org.wikimedia.mediawiki4s.dumps

import java.lang.Long as JLong
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets.UTF_8
import java.util.zip.CRC32

import scala.annotation.tailrec
import scala.util.control.NoStackTrace

private val BufferSize = 1 << 20

/** Writes to `channel` through a buffer, which [[flush]] empties at the end, every number
  * big-endian, whole arrays at once.
  */
private[dumps] final class BulkOutput(channel: FileChannel):
  private val buffer = ByteBuffer.allocateDirect(BufferSize)
  private val sum = CRC32()

  def int(value: Int): Unit =
    space(Integer.BYTES)
    buffer.putInt(value): Unit

  def long(value: Long): Unit =
    space(JLong.BYTES)
    buffer.putLong(value): Unit

  def ints(values: Array[Int]): Unit =
    inParts(values.length, Integer.BYTES) { (from, count) =>
      buffer.asIntBuffer().put(values, from, count): Unit
    }

  def longs(values: Array[Long]): Unit =
    inParts(values.length, JLong.BYTES) { (from, count) =>
      buffer.asLongBuffer().put(values, from, count): Unit
    }

  def bytes(values: Array[Byte]): Unit =
    inParts(values.length, 1) { (from, count) =>
      buffer.duplicate().put(values, from, count): Unit
    }

  /** The length of `value` in UTF-8, as an `Int`, and its bytes. */
  def text(value: String): Unit =
    val encoded = value.getBytes(UTF_8)
    int(encoded.length)
    bytes(encoded)

  /** The CRC-32 of all that was written so far. */
  def checksum(): Long =
    flush()
    sum.getValue

  def flush(): Unit =
    buffer.flip()
    sum.update(buffer.duplicate())
    while buffer.hasRemaining do channel.write(buffer): Unit
    buffer.clear(): Unit

  private def space(width: Int): Unit = if buffer.remaining < width then flush()

  /** Gives `put` the parts of an array of `length` values of `width` bytes that fit the buffer, to
    * write at the buffer's position, which is then moved past them.
    */
  private def inParts(length: Int, width: Int)(put: (Int, Int) => Unit): Unit =
    @tailrec
    def from(at: Int): Unit =
      if at < length then
        space(width)
        val count = math.min(buffer.remaining / width, length - at)
        put(at, count)
        buffer.position(buffer.position + count * width): Unit
        from(at + count)
    from(0)

/** Reads through a buffer what a [[BulkOutput]] wrote. Nothing the file says is trusted: a length
  * is checked against what is left of the file before anything is made for it, and what would go
  * past its end is [[BulkInput.NotWhole]].
  */
private[dumps] final class BulkInput(channel: FileChannel):
  import BulkInput.require

  private val buffer = ByteBuffer.allocateDirect(BufferSize).limit(0)

  // The bytes of the file not yet taken.
  private var left = channel.size() // scalafix:ok DisableSyntax.var

  def atEnd: Boolean = left == 0

  def int(): Int =
    fill(Integer.BYTES)
    left -= Integer.BYTES
    buffer.getInt()

  def long(): Long =
    fill(JLong.BYTES)
    left -= JLong.BYTES
    buffer.getLong()

  def ints(length: Long): Array[Int] =
    val values = new Array[Int](fitting(length, Integer.BYTES))
    inParts(values.length, Integer.BYTES) { (from, count) =>
      buffer.asIntBuffer().get(values, from, count): Unit
    }
    values

  def longs(length: Long): Array[Long] =
    val values = new Array[Long](fitting(length, JLong.BYTES))
    inParts(values.length, JLong.BYTES) { (from, count) =>
      buffer.asLongBuffer().get(values, from, count): Unit
    }
    values

  def bytes(length: Long): Array[Byte] =
    val values = new Array[Byte](fitting(length, 1))
    inParts(values.length, 1) { (from, count) =>
      buffer.duplicate().get(values, from, count): Unit
    }
    values

  /** What [[BulkOutput.text]] wrote. */
  def text(): String = String(bytes(int()), UTF_8)

  /** `length`, when the file has that many values of `width` bytes left. */
  private def fitting(length: Long, width: Int): Int =
    require(length >= 0 && length <= left / width && length <= Int.MaxValue)
    length.toInt

  /** Has at least `width` bytes in the buffer. */
  private def fill(width: Int): Unit =
    require(width <= left)
    if buffer.remaining < width then
      buffer.compact()
      while buffer.position < width do require(channel.read(buffer) >= 0)
      buffer.flip(): Unit

  private def inParts(length: Int, width: Int)(take: (Int, Int) => Unit): Unit =
    @tailrec
    def from(at: Int): Unit =
      if at < length then
        fill(width)
        val count = math.min(buffer.remaining / width, length - at)
        take(at, count)
        buffer.position(buffer.position + count * width)
        left -= count.toLong * width
        from(at + count)
    from(0)

private[dumps] object BulkInput:

  /** The file does not hold what it should. */
  final class NotWhole extends RuntimeException with NoStackTrace

  def require(holds: Boolean): Unit = if !holds then throw NotWhole()
