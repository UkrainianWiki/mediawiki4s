package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.lang.Long as JLong
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileChannel.MapMode
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.util.zip.CRC32

import scala.annotation.tailrec
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.require

/** A file of numbers as `BulkOutput` writes them, read where they stand through the system's cache
  * of files, by any number of threads. The process holds none of it, and lets go of it when nobody
  * has this any more: Java has no other way.
  *
  * A place outside the file is `BulkInput.NotWhole`.
  */
private[wikidata] final class MappedFile private (parts: Array[MappedByteBuffer], val size: Long):

  import MappedFile.*

  def int(at: Long): Int =
    require(at >= 0 && at + Integer.BYTES <= size)
    parts((at >>> PartBits).toInt).getInt((at & (PartSize - 1)).toInt)

  def long(at: Long): Long =
    require(at >= 0 && at + JLong.BYTES <= size)
    parts((at >>> PartBits).toInt).getLong((at & (PartSize - 1)).toInt)

  /** The CRC-32 of the whole file, which reads all of it. */
  def checksum(): Long =
    val sum = CRC32()
    for (part, number) <- parts.zipWithIndex do
      val length = (size - (number.toLong << PartBits)).min(PartSize).toInt

      @tailrec
      def add(from: Int): Unit =
        if from < length then
          if Thread.interrupted() then throw InterruptedException()
          val count = (length - from).min(Step)
          sum.update(part.slice(from, count))
          add(from + count)
      add(0)
    sum.getValue

private[wikidata] object MappedFile:

  /** Java maps less than 2 GiB at once. */
  private val PartBits = 30
  private val PartSize = 1L << PartBits

  /** How much is summed up before it is looked for an interrupt. */
  private val Step = 1 << 24

  def open(file: Path): MappedFile =
    Using.resource(FileChannel.open(file, READ)): channel =>
      val size = channel.size
      val parts = Iterator
        .iterate(0L)(_ + PartSize)
        .takeWhile(_ < size)
        // Each goes some bytes into the next, for a number that stands across the two
        .map(at => channel.map(MapMode.READ_ONLY, at, (PartSize + JLong.BYTES).min(size - at)))
        .toArray
      MappedFile(parts, size)
