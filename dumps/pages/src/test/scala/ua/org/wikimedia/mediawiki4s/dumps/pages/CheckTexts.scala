package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.lang.management.{ManagementFactory, MemoryType}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat

import scala.collection.mutable
import scala.jdk.CollectionConverters.*

import com.sun.management.OperatingSystemMXBean

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.record.Sha1

/** Reads a whole file and compares each text with the SHA-1 and the length that the file gives it:
  * `CheckTexts {file} [{threads}]`, 8 threads unless told. Run by hand over real files; it prints
  * counts, content models and page ids, never a title, an account or a text.
  *
  * A text whose SHA-1 is another is a difference. One with only another length is none: some
  * content models count otherwise, so those are counted by their model.
  */
object CheckTexts:

  private val DefaultThreads = 8
  private val Nanos = 1e9
  private val MiB = 1L << 20

  /** The most ids printed of a kind. */
  private val MostIds = 100

  def main(args: Array[String]): Unit =
    val threads = args.lift(1).fold(DefaultThreads)(_.toInt)
    report(PageFile(Path.of(args(0))), threads).foreach { line =>
      println(line) // scalafix:ok DisableSyntax.println
    }

  /** What was found in the texts of some pages; the main text and the other slots count alike. */
  final class Found:
    // Counters of one part of a file, on one thread at a time.
    // scalafix:off DisableSyntax.var
    var pages = 0L
    var hidden = 0L
    var fitting = 0L

    /** Texts without a SHA-1, which only an empty one should be. */
    var withoutSha1 = 0L
    var emptyWithoutSha1 = 0L

    /** The CPU time in which the pages were read and checked. */
    var nanos = 0L
    private var begun = threadNanos()
    // scalafix:on DisableSyntax.var
    val models = mutable.Map.empty[String, Long].withDefaultValue(0L)
    val namespaces = mutable.Map.empty[Int, Long].withDefaultValue(0L)
    val slots = mutable.Map.empty[String, Long].withDefaultValue(0L)
    val otherLengths = mutable.Map.empty[String, Long].withDefaultValue(0L)
    val otherSha1 = mutable.ArrayBuffer.empty[PageId]
    val missing = mutable.ArrayBuffer.empty[PageId]

    def add(page: PageText): Found =
      pages += 1
      models(page.model) += 1
      namespaces(page.namespace.value) += 1
      text(page.id, page.model, page.text, page.bytes, page.sha1)(
        page.visibility.contentHidden,
        page.textMissing
      )
      page.slots.foreach { slot =>
        slots(slot.role) += 1
        text(page.id, slot.model, slot.text, slot.bytes, slot.sha1)(slot.hidden, slot.textMissing)
      }
      val now = threadNanos()
      nanos += now - begun
      begun = now
      this

    private def text(id: PageId, model: String, text: String, length: Long, sha1: Option[Sha1])(
        isHidden: Boolean,
        isMissing: Boolean
    ): Unit =
      if isHidden then hidden += 1
      else if isMissing then missing += id
      else
        val bytes = text.getBytes(UTF_8)
        if bytes.length != length then otherLengths(model) += 1
        sha1 match
          case None =>
            withoutSha1 += 1
            if bytes.isEmpty then emptyWithoutSha1 += 1
          case Some(told) if told == sha1Of(bytes) => fitting += 1
          case Some(_)                             => otherSha1 += id

    def join(next: Found): Found =
      pages += next.pages
      hidden += next.hidden
      fitting += next.fitting
      withoutSha1 += next.withoutSha1
      emptyWithoutSha1 += next.emptyWithoutSha1
      nanos += next.nanos
      addAll(models, next.models)
      addAll(namespaces, next.namespaces)
      addAll(slots, next.slots)
      addAll(otherLengths, next.otherLengths)
      otherSha1 ++= next.otherSha1
      missing ++= next.missing
      this

  def check(pages: Pages, threads: Int): Found =
    pages.fold(threads)(Found())(_.add(_), _.join(_))

  def report(pages: Pages, threads: Int): Vector[String] =
    val system = ManagementFactory.getPlatformMXBean(classOf[OperatingSystemMXBean])
    val load = system.getSystemLoadAverage
    val start = System.nanoTime
    val cpu = system.getProcessCpuTime
    val caller = threadNanos()
    val found = check(pages, threads)
    val callerNanos = threadNanos() - caller
    val cpuNanos = system.getProcessCpuTime - cpu
    val wall = System.nanoTime - start
    Vector(
      s"pages: ${found.pages}",
      s"by model: ${counts(found.models)}",
      s"by namespace: ${counts(found.namespaces)}",
      s"other slots: ${counts(found.slots)}",
      s"texts whose SHA-1 fits: ${found.fitting}",
      s"texts with another SHA-1: ${ids(found.otherSha1)}",
      s"texts without a SHA-1: ${found.withoutSha1}, of which empty: ${found.emptyWithoutSha1}",
      s"hidden texts: ${found.hidden}",
      s"texts the wiki could not give: ${ids(found.missing)}",
      s"another length, by model: ${counts(found.otherLengths)}",
      f"seconds: ${wall / Nanos}%.1f on $threads threads, load average before: $load%.1f",
      f"CPU seconds: ${cpuNanos / Nanos}%.1f in all; pages read and checked ${found.nanos / Nanos}%.1f; " +
        f"caller's thread ${callerNanos / Nanos}%.1f; the rest (unpacking, garbage collection, " +
        f"compiler) ${(cpuNanos - found.nanos - callerNanos) / Nanos}%.1f",
      s"largest heap, garbage included: ${largestHeap / MiB} MiB"
    )

  private def sha1Of(bytes: Array[Byte]): Sha1 =
    val digest = MessageDigest.getInstance("SHA-1").digest(bytes)
    Sha1.fromHex(HexFormat.of.formatHex(digest)).get

  private def addAll[K](counts: mutable.Map[K, Long], next: mutable.Map[K, Long]): Unit =
    next.foreach((key, count) => counts(key) += count)

  private def counts[K: Ordering](counts: mutable.Map[K, Long]): String =
    if counts.isEmpty then "none"
    else counts.toVector.sortBy(_.head).map((key, count) => s"$key $count").mkString(", ")

  private def ids(pages: mutable.ArrayBuffer[PageId]): String =
    val shown = pages.take(MostIds).map(_.value).mkString(", ")
    val more = if pages.size > MostIds then ", …" else ""
    if pages.isEmpty then "0" else s"${pages.size} (pages $shown$more)"

  private def threadNanos(): Long = ManagementFactory.getThreadMXBean.getCurrentThreadCpuTime

  /** The largest use of each part of the heap, added up. */
  private def largestHeap: Long =
    ManagementFactory.getMemoryPoolMXBeans.asScala
      .filter(_.getType == MemoryType.HEAP)
      .map(_.getPeakUsage.getUsed)
      .sum
