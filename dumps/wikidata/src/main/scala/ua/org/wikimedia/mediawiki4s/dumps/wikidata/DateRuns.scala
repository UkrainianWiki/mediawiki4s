package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.RandomAccessFile
import java.nio.file.{Files, Path}
import java.util.Arrays

import scala.annotation.tailrec
import scala.collection.mutable

/** Sorts more dates than the memory holds, those of each property by themselves, as [[SortedRuns]]
  * does with pairs: what waits is written to a run in `folder` at each [[end]], and in the end the
  * runs are read beside one another. A date is a year and a [[DateRecord]], and no property may be
  * given one twice. One thread uses it.
  */
private[wikidata] final class DateRuns(folder: Path) extends AutoCloseable:

  import DateRuns.*

  /** By property and by year, so that the year of a date that waits takes no memory. */
  private val waiting = mutable.LongMap.empty[mutable.LongMap[mutable.ArrayBuilder.ofLong]]
  private var count = 0 // scalafix:ok DisableSyntax.var
  private val runs = mutable.ArrayBuffer.empty[Run]

  def add(property: Int, year: Long, rest: Long): Unit =
    waiting
      .getOrElseUpdate(property, mutable.LongMap.empty)
      .getOrElseUpdate(year, mutable.ArrayBuilder.ofLong()) += rest
    count += 1

  /** How many wait. */
  def held: Int = count

  /** Writes what waits, after which all can be [[merged]]. */
  def end(): Unit =
    if count > 0 then
      val file = folder.resolve(s"dates-${runs.size}")
      val places = SortedRuns.writing(file): out =>
        val writer = DateWriter(out, SortedRuns.FastLevel)
        val written =
          for property <- waiting.keys.toVector.sorted yield
            val from = writer.length
            writeYears(writer, waiting(property))
            writer.end()
            property.toInt -> Place(from, writer.length)
        written.toMap
      waiting.clear()
      count = 0
      runs += Run(file, RandomAccessFile(file.toFile, "r"), places)

  /** Writes the dates by their years, and lets go of those that are written. */
  private def writeYears(
      writer: DateWriter,
      byYear: mutable.LongMap[mutable.ArrayBuilder.ofLong]
  ): Unit =
    for year <- byYear.keys.toVector.sorted do
      if Thread.interrupted() then throw InterruptedException()
      val rests = byYear(year).result()
      byYear -= year
      Arrays.sort(rests)
      rests.foreach(writer.add(year, _))

  /** The properties that were given, sorted. */
  def properties: Vector[Int] = runs.iterator.flatMap(_.places.keysIterator).toSet.toVector.sorted

  /** Gives `use` the dates of `property`, sorted by the year and then by the rest. */
  def merged(property: Int)(use: (Long, Long) => Unit): Unit =
    val parts =
      for
        run <- runs
        place <- run.places.get(property)
      yield Part(DateReader(run.file, run.open, place.from, place.until))
    val waiting = mutable.PriorityQueue.from(parts)(using LeastFirst)

    /** Gives those of `part` that come before the first of all others. */
    @tailrec
    def giveFrom(part: Part): Unit =
      use(part.year, part.rest)
      if part.advance() then
        if waiting.isEmpty || LeastFirst.gt(part, waiting.head) then giveFrom(part)
        else waiting.enqueue(part)
    while waiting.nonEmpty do giveFrom(waiting.dequeue())

  def close(): Unit =
    for run <- runs do
      run.open.close()
      Files.deleteIfExists(run.file): Unit
    runs.clear()

private object DateRuns:

  /** Where the dates of a property are in a run. */
  private final case class Place(from: Long, until: Long)

  private final case class Run(file: Path, open: RandomAccessFile, places: Map[Int, Place])

  /** What is left of the dates of a property in one run, at least one. */
  private final class Part(reader: DateReader):
    // scalafix:off DisableSyntax.var
    private var dates = reader.next()
    private var at = 0
    // scalafix:on DisableSyntax.var

    def year: Long = dates.years(at)
    def rest: Long = dates.rests(at)

    /** Goes to the next one, and tells whether there is any. */
    def advance(): Boolean =
      at += 1
      if at == dates.years.length then
        dates = reader.next()
        at = 0
      dates.years.nonEmpty

  /** The one that comes first is the greatest, as a `PriorityQueue` gives that. */
  private object LeastFirst extends Ordering[Part]:
    def compare(one: Part, other: Part): Int =
      val byYear = other.year.compare(one.year)
      if byYear != 0 then byYear else other.rest.compare(one.rest)
