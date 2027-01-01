package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.RandomAccessFile
import java.lang.Long as JLong
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption.{CREATE_NEW, WRITE}
import java.nio.file.{Files, Path}
import java.util.Arrays

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.{BulkOutput, FolderFiles}

/** Sorts more pairs ([[ItemPairs]]) than the memory holds, those of each key by themselves: as soon
  * as `most` wait, they are sorted and written to a file of their own in `folder`, a run, and in
  * the end the runs are read beside one another. No key may be given a pair twice. One thread uses
  * it.
  */
private[wikidata] final class SortedRuns(folder: Path, most: Int) extends AutoCloseable:

  import SortedRuns.*

  private val waiting = mutable.LongMap.empty[mutable.ArrayBuilder.ofLong]
  private var count = 0 // scalafix:ok DisableSyntax.var
  private val runs = mutable.ArrayBuffer.empty[Run]

  def add(key: Long, pair: Long): Unit =
    waiting.getOrElseUpdate(key, mutable.ArrayBuilder.ofLong()) += pair
    count += 1
    if count == most then end()

  /** How many wait. */
  def held: Int = count

  /** Writes what waits, after which all can be [[merged]]. */
  def end(): Unit =
    if count > 0 then
      val file = folder.resolve(s"run-${runs.size}")
      val places = writing(file): out =>
        val writer = PairWriter(out, FastLevel)
        val written =
          for key <- waiting.keys.toVector.sorted yield
            if Thread.interrupted() then throw InterruptedException()
            val pairs = waiting(key).result()
            waiting(key) = NoPairs
            Arrays.sort(pairs)
            val from = writer.length
            pairs.foreach(writer.add)
            writer.end()
            key -> Place(from, pairs.length)
        written.toMap
      waiting.clear()
      count = 0
      runs += Run(file, RandomAccessFile(file.toFile, "r"), places)

  /** The keys that were given, sorted. */
  def keys: Vector[Long] = runs.iterator.flatMap(_.places.keysIterator).toSet.toVector.sorted

  /** Gives `use` the pairs of `key`, sorted. */
  def merged(key: Long)(use: Long => Unit): Unit =
    val parts =
      for
        run <- runs
        place <- run.places.get(key)
      yield Part(PairReader(run.file, run.open, place.from, place.count))
    val waiting = mutable.PriorityQueue.from(parts)(using LeastFirst)

    /** Gives those of `part` that come before the first of all others. */
    @tailrec
    def giveFrom(part: Part): Unit =
      use(part.first)
      if part.advance() then
        if waiting.isEmpty || part.first < waiting.head.first then giveFrom(part)
        else waiting.enqueue(part)
    while waiting.nonEmpty do giveFrom(waiting.dequeue())

  def close(): Unit =
    for run <- runs do
      run.open.close()
      Files.deleteIfExists(run.file): Unit
    runs.clear()

private[wikidata] object SortedRuns:

  /** Runs are read once, so they are packed only to spare the disk. */
  val FastLevel: Int = 1

  /** Gives `write` the new `file`; a run is gone when the program ends, so it is not forced to the
    * disk.
    */
  def writing[A](file: Path)(write: BulkOutput => A): A = FolderFiles.naming(file):
    Using.resource(FileChannel.open(file, WRITE, CREATE_NEW)): channel =>
      val out = BulkOutput(channel)
      val written = write(out)
      out.flush()
      written

  private val NoPairs = mutable.ArrayBuilder.ofLong()

  /** Where the `count` pairs of a key begin in a run. */
  private final case class Place(from: Long, count: Long)

  private final case class Run(file: Path, open: RandomAccessFile, places: Map[Long, Place])

  /** What is left of the pairs of a key in one run, at least one. */
  private final class Part(reader: PairReader):
    // scalafix:off DisableSyntax.var
    private var pairs = reader.next()
    private var at = 0
    // scalafix:on DisableSyntax.var

    def first: Long = pairs(at)

    /** Goes to the next one, and tells whether there is any. */
    def advance(): Boolean =
      at += 1
      if at == pairs.length then
        pairs = reader.next()
        at = 0
      pairs.nonEmpty

  private object LeastFirst extends Ordering[Part]:
    def compare(one: Part, other: Part): Int = JLong.compare(other.first, one.first)
