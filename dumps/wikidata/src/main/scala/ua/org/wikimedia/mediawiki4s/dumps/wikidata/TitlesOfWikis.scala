package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.lang.Long as JLong
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption.{CREATE_NEW, READ, WRITE}
import java.nio.file.{Files, Path}

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.require
import ua.org.wikimedia.mediawiki4s.dumps.{BulkOutput, FolderFiles}

/** The pages of the items on every wiki, as they are found in a dump: the hash of each title and
  * its item. They wait in the file `raw`, so that only those of one wiki are in memory when they
  * are sorted. One thread uses it.
  */
private[wikidata] final class TitlesOfWikis(raw: Path) extends AutoCloseable:

  import TitlesOfWikis.*

  private val file = FileChannel.open(raw, CREATE_NEW, READ, WRITE)
  private val wikis = mutable.Map.empty[String, Waiting]

  /** Adds pages of the wiki `site`. */
  def add(site: String, titles: FoundNames): Unit =
    val waiting = wikis.getOrElseUpdate(site, Waiting())
    titles.foreach(waiting.add)

  /** Writes the titles of each wiki, sorted, as [[HashedCodes]] reads them, and gives how many each
    * has, in the order in which they are written, that of the wikis' names.
    */
  def write(out: BulkOutput): Vector[(String, Int)] =
    for site <- wikis.keys.toVector.sorted yield
      if Thread.interrupted() then throw InterruptedException()
      val sorted = wikis(site).sorted()
      sorted.writeValues(out)
      site -> sorted.size

  /** Lets go of the file `raw`, which is as large as the titles that [[write]] writes. */
  def close(): Unit =
    file.close()
    Files.deleteIfExists(raw): Unit

  /** The pages of one wiki. */
  private final class Waiting:
    private val buffer = ByteBuffer.allocate(Together * RecordLength)
    private val places = mutable.ArrayBuffer.empty[Long]

    def add(hash: Long, code: Int): Unit =
      if !buffer.hasRemaining then
        places += FolderFiles.naming(raw):
          val place = file.size
          buffer.flip()
          while buffer.hasRemaining do file.write(buffer, place + buffer.position): Unit
          buffer.clear()
          place
      buffer.putLong(hash).putInt(code): Unit

    def sorted(): KeyedCodes =
      val inBuffer = buffer.position / RecordLength
      val hashes = new Array[Long](places.size * Together + inBuffer)
      val codes = new Array[Int](hashes.length)
      def take(from: Int, count: Int, records: ByteBuffer): Unit =
        for at <- from until from + count do
          hashes(at) = records.getLong
          codes(at) = records.getInt
      take(places.size * Together, inBuffer, buffer.duplicate().flip())
      val read = ByteBuffer.allocate(buffer.capacity)
      for (place, number) <- places.zipWithIndex do
        FolderFiles.naming(raw):
          read.clear()
          while read.hasRemaining do require(file.read(read, place + read.position) > 0)
        take(number * Together, Together, read.flip())
      KeyedCodes.of(hashes, codes)

private object TitlesOfWikis:

  /** How many titles of a wiki wait in memory: with a thousand wikis some 50 MB. */
  private val Together = 4096
  private val RecordLength = JLong.BYTES + Integer.BYTES

/** The hashes of names, and the entities that have them. */
private[wikidata] final class FoundNames:
  private val hashes = mutable.ArrayBuilder.ofLong()
  private val codes = mutable.ArrayBuilder.ofInt()

  def add(hash: Long, code: Int): Unit =
    hashes += hash
    codes += code

  def addAll(more: FoundNames): Unit = more.foreach(add)

  def size: Int = codes.length

  def foreach(use: (Long, Int) => Unit): Unit =
    val all = codes.result()
    val keys = hashes.result()
    keys.indices.foreach(at => use(keys(at), all(at)))

  /** Those of all other entities than `passed`. */
  def without(passed: Set[Int]): FoundNames =
    if passed.isEmpty then this
    else
      val left = FoundNames()
      foreach((hash, code) => if !passed(code) then left.add(hash, code))
      left

  def sorted: KeyedCodes = KeyedCodes.of(hashes.result(), codes.result())
