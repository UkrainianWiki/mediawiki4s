package ua.org.wikimedia.mediawiki4s.pageviews

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{Files, Path}
import java.util.Comparator
import java.util.concurrent.atomic.AtomicLong

import scala.util.{Random, Using}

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

  /** What `test` gives in a new folder, removed with all it holds afterwards. */
  def temporary[A](test: Path => A): A =
    val root = Files.createTempDirectory("pageviews-spec")
    try test(root)
    finally
      Using.resource(Files.walk(root)) { paths =>
        paths.sorted(Comparator.reverseOrder[Path]).forEach(Files.delete(_))
      }

  /** Puts `bytes` where the site has the file of `path` under `root`, the root of the dumps. */
  def put(root: Path, path: String, bytes: Array[Byte]): Path =
    val file = root.resolve("other").resolve("pageview_complete").resolve(path)
    Files.createDirectories(file.getParent): Unit
    Files.write(file, bytes)

  /** Puts another file with `bytes` in the place of `file`, with the same time of change. */
  def replace(file: Path, bytes: Array[Byte]): Unit =
    val other = Files.write(file.resolveSibling("other"), bytes)
    Files.setLastModifiedTime(other, Files.getLastModifiedTime(file)): Unit
    Files.move(other, file, ATOMIC_MOVE, REPLACE_EXISTING): Unit

  final class InMemory(bytes: Array[Byte]) extends RangeSource:
    private val asked = AtomicLong(0)
    def path: String = "memory.bz2"
    def version: String = "v1"
    def size: Long = bytes.length
    def read(from: Long, length: Int): Array[Byte] =
      asked.addAndGet(length)
      bytes.slice(from.toInt, from.toInt + length)
    def bytesAsked: Long = asked.get
