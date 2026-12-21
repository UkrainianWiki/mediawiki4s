package ua.org.wikimedia.mediawiki4s.pageviews

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.atomic.AtomicLong

import scala.util.Random

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream

/** Dump files made in memory. */
object DumpBytes:

  /** `lines` as one bzip2 stream with blocks of 100 kB, so that a small file has many. */
  def bzip2(lines: Seq[String]): Array[Byte] =
    val bytes = ByteArrayOutputStream()
    val out = BZip2CompressorOutputStream(bytes, 1)
    out.write(lines.mkString("", "\n", "\n").getBytes(UTF_8))
    out.close()
    bytes.toByteArray

  /** Rows that compress badly, as many as asked. */
  def rows(wiki: String, count: Int): Vector[String] =
    val random = Random(wiki.hashCode)
    Vector.tabulate(count)(i =>
      s"$wiki Приклад_${random.alphanumeric.take(20).mkString} ${i + 1} desktop ${i + 1} A1"
    )

  final class InMemory(bytes: Array[Byte]) extends RangeSource:
    private val asked = AtomicLong(0)
    def path: String = "memory.bz2"
    def version: String = "v1"
    def size: Long = bytes.length
    def read(from: Long, length: Int): Array[Byte] =
      asked.addAndGet(length)
      bytes.slice(from.toInt, from.toInt + length)
    def bytesAsked: Long = asked.get
