package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.RandomAccessFile
import java.nio.file.Path

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.FolderFiles
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.TimeValue

import ItemLinks.DateCounts

/** A date that an item has as a value.
  *
  * @param item
  *   the number of the item
  * @param isBest
  *   whether it is one of those that Wikidata's query service calls `wdt:`, as with [[ItemLinks]]
  * @param isUncertain
  *   whether a statement of it tells its circumstances (P1480): "circa", "disputed" and the like
  */
final case class ItemDate(item: Int, value: TimeValue, isBest: Boolean, isUncertain: Boolean)

/** Which item has which date as the value of which property: [[ItemLinks.dates]]. Every property
  * whose values are dates is here.
  *
  * A year is the written one, in the date's own calendar: see [[TimeValue]] for where Wikidata's
  * query service says another. An item that is not among the answers has no date that could be kept
  * in the dump; [[leftOut]] tells how many statements could not.
  *
  * Any number of threads may read it. An id that is no property's is an `IllegalArgumentException`,
  * and a file that is not as it was written [[ua.org.wikimedia.mediawiki4s.dumps.DumpError]].
  */
final class ItemDates private[wikidata] (
    all: Vector[LinksHead.Dates],
    fileOf: IndexHead.Part => Path
):

  /** The properties of which there is any date, by their numbers. */
  def properties: Vector[EntityId] =
    all.filter(one => one.best + one.others > 0).map(one => EntityCode.id(-one.property))

  /** How many dates `property` has, the best ones, or with `others` the others. */
  def count(property: EntityId, others: Boolean = false): Long =
    datesOf(property).fold(0L)(one => if others then one.others else one.best)

  /** What of the statements of `property` is no date here, and what the kept ones lack. */
  def leftOut(property: EntityId): DateCounts = datesOf(property).fold(DateCounts())(_.leftOut)

  /** Gives `use` the dates of `property` whose year is from `from` to `to`, both among them, sorted
    * by the year and then by the item, the best ones and the others. Those whose precision is
    * coarser than a year are [[vague]] and not among them. Of the file only the blocks with these
    * years are read.
    */
  def in(property: EntityId, from: Long, to: Long)(use: ItemDate => Unit): Unit =
    read(property, from, to): date =>
      if date.value.yearKnown && date.value.year >= from && date.value.year <= to then use(date)

  /** Gives `use` the dates of `property` that are coarser than a year, of all years, in the order
    * of [[in]]. Their year is the written one, which for a century is its last one or any in it.
    */
  def vague(property: EntityId)(use: ItemDate => Unit): Unit =
    readAll(property)(date => if !date.value.yearKnown then use(date))

  /** Gives `use` the dates of `property` that `items` have, of any precision, in the order of
    * [[in]]. All dates of the property are read for it.
    */
  def of(property: EntityId, items: ItemNumbers)(use: ItemDate => Unit): Unit =
    readAll(property)(date => if items.contains(date.item) then use(date))

  private def datesOf(property: EntityId): Option[LinksHead.Dates] =
    val number = LinksHead.numberOf(property)
    all.find(_.property == number)

  private def readAll(property: EntityId)(use: ItemDate => Unit): Unit =
    read(property, Long.MinValue, Long.MaxValue)(use)

  /** Gives `use` all dates of the blocks in which a year from `from` to `to` can be. */
  private def read(property: EntityId, from: Long, to: Long)(use: ItemDate => Unit): Unit =
    for one <- datesOf(property) do
      val file = fileOf(one.part)
      // What `use` fails with is no failure of the file
      Using.resource(FolderFiles.naming(file)(RandomAccessFile(file.toFile, "r"))): open =>
        val starts = DateBlocks.readTable(file, open, one.table, one.part.length)
        // A year may begin several blocks, and the end of the one before them
        val first = math.max(0, starts.lastIndexWhere(_.year < from))
        val some = starts.drop(first).takeWhile(_.year <= to)
        for start <- some.headOption do
          val reader = DateReader(file, open, start.place, one.table)
          for start <- some do
            val isInPlace = reader.end == start.place
            val block = reader.next()
            if !isInPlace || !block.years.headOption.contains(start.year) then
              throw LinksHead.damaged(file)
            giveAll(block, use)
          // The last block of all ends where the table begins
          if some.size + first == starts.size && reader.end != one.table then
            throw LinksHead.damaged(file)

  private def giveAll(block: DateBlocks.Block, use: ItemDate => Unit): Unit =
    for at <- block.years.indices do
      val rest = block.rests(at)
      use(
        ItemDate(
          DateRecord.item(rest),
          DateRecord.value(block.years(at), rest),
          DateRecord.isBest(rest),
          DateRecord.isUncertain(rest)
        )
      )
