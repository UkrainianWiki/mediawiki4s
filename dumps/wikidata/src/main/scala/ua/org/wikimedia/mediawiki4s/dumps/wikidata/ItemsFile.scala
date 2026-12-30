package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.{ByteArrayInputStream, ByteArrayOutputStream, IOException, RandomAccessFile}
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.{CRC32, Deflater, DeflaterOutputStream, Inflater, InflaterInputStream}

import scala.util.{Try, Using}

import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, FolderFiles}
import ua.org.wikimedia.mediawiki4s.item.Summary

/** The file `items.bin` of a store, which many threads may read at once: each reads through a file
  * of its own, so that none waits for another, and an interrupt of one closes no other's.
  */
private[wikidata] final class ItemsFile(file: Path, opened: () => RandomAccessFile)
    extends AutoCloseable:

  import ItemsFile.*

  def this(file: Path) = this(file, () => RandomAccessFile(file.toFile, "r"))

  /** The files that are open and not in use. */
  private val idle = ConcurrentLinkedQueue[RandomAccessFile]()
  private val closed = AtomicBoolean()

  /** What stands apart of the entity `code` at `place`. */
  def summary(place: Long, code: Int): Summary =
    val (record, bytes) = read(place, code, _.summaryLength)
    Try(StoredSummary.read(unpacked(bytes, HeaderLength, record.summaryLength)))
      .getOrElse(throw damaged())

  /** The JSON of the entity `code` at `place`. */
  def json(place: Long, code: Int): Array[Byte] =
    val (record, bytes) =
      read(place, code, header => header.summaryLength.toLong + header.jsonLength)
    unpacked(bytes, HeaderLength + record.summaryLength, record.jsonLength)

  def close(): Unit =
    closed.set(true)
    closeIdle()

  private def closeIdle(): Unit =
    Iterator.continually(Option(idle.poll())).takeWhile(_.isDefined).flatten.foreach(_.close())

  /** The header at `place`, and as much from there on as `length` says is wanted after it. */
  private def read(place: Long, code: Int, length: Header => Long): (Header, Array[Byte]) =
    withFile: open =>
      val size = open.length
      def bytes(from: Long, count: Long): Array[Byte] =
        if count < 0 || from + count > size || count > Int.MaxValue then throw damaged()
        val read = new Array[Byte](count.toInt)
        open.seek(from)
        open.readFully(read)
        read
      val start = bytes(place, (size - place).min(FirstRead))
      if start.length < HeaderLength then throw damaged()
      // Proven before any memory is taken by its lengths
      val header = Header.read(start).filter(_.code == code).getOrElse(throw damaged())
      val wanted = HeaderLength + length(header)
      val rest = bytes(place + start.length, (wanted - start.length).max(0))
      header -> (if rest.isEmpty then start else start ++ rest)

  private def withFile[A](use: RandomAccessFile => A): A =
    if closed.get then throw IllegalStateException(s"the store of $file is closed")
    FolderFiles.naming(file):
      val open = Option(idle.poll()).getOrElse(opened())
      try use(open)
      finally
        idle.add(open): Unit
        // Closed in the meantime, by another thread
        if closed.get then closeIdle()

  private def unpacked(bytes: Array[Byte], from: Int, length: Int): Array[Byte] =
    val inflater = Inflater()
    try
      val packed = ByteArrayInputStream(bytes, from, length)
      // What is packed has a checksum, which is compared
      InflaterInputStream(packed, inflater, length.max(1).min(MostAtOnce)).readAllBytes()
    catch case _: IOException => throw damaged()
    finally inflater.end()

  private def damaged(): DumpError = DumpError.Damaged(s"$file: ${ItemStore.Broken}")

private[wikidata] object ItemsFile:

  /** What is read at first: more than nearly every summary has. */
  private val FirstRead = 4096L

  /** How much is unpacked at once. */
  private val MostAtOnce = 1 << 16

  private val ChecksumAt = 3 * Integer.BYTES
  private val HeaderLength = ChecksumAt + Integer.BYTES

  /** What stands before the summary and the JSON of an entity, both packed, with a checksum of its
    * own.
    */
  private final case class Header(code: Int, summaryLength: Int, jsonLength: Int)

  private object Header:
    /** `None` when it is damaged. */
    def read(bytes: Array[Byte]): Option[Header] =
      val buffer = ByteBuffer.wrap(bytes)
      val header = Header(buffer.getInt, buffer.getInt, buffer.getInt)
      Option.when(buffer.getInt == checksum(bytes))(header)

    def checksum(bytes: Array[Byte]): Int =
      val sum = CRC32()
      sum.update(bytes, 0, ChecksumAt)
      sum.getValue.toInt

  /** An entity as it stands in the file. */
  def record(code: Int, summary: Summary, json: Array[Byte]): Array[Byte] =
    val names = packed(StoredSummary.written(summary))
    val whole = packed(json)
    val record = ByteBuffer
      .allocate(HeaderLength + names.length + whole.length)
      .putInt(code)
      .putInt(names.length)
      .putInt(whole.length)
    record.putInt(Header.checksum(record.array)).put(names).put(whole).array

  private def packed(bytes: Array[Byte]): Array[Byte] =
    val deflater = Deflater()
    try
      val out = ByteArrayOutputStream()
      Using.resource(DeflaterOutputStream(out, deflater))(_.write(bytes))
      out.toByteArray
    finally deflater.end()

/** The summary of an entity in JSON. */
private object StoredSummary:

  private val Labels = "labels"
  private val Descriptions = "descriptions"
  private val Pages = "pages"

  def written(summary: Summary): Array[Byte] =
    def texts(all: Map[String, String]) =
      ujson.Obj.from(all.view.mapValues(ujson.Str(_)))
    ujson
      .write(
        ujson.Obj(
          Labels -> texts(summary.labels),
          Descriptions -> texts(summary.descriptions),
          Pages -> texts(summary.pages)
        ),
        // Half of a character that takes two, as somebody's label may have, has no UTF-8
        escapeUnicode = true
      )
      .getBytes(UTF_8)

  def read(json: Array[Byte]): Summary =
    // As a text: see EntityNames
    val all = ujson.read(String(json, UTF_8))
    def texts(name: String): Map[String, String] = all(name).obj.view.mapValues(_.str).toMap
    Summary(texts(Labels), texts(Descriptions), texts(Pages), None, isThere = true)
