package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.InputStream
import java.lang.Long as JLong
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption.{CREATE_NEW, READ, WRITE}
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.time.temporal.ChronoField
import java.util.Arrays
import java.util.zip.CRC32

import scala.annotation.tailrec
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.{NotWhole, require}
import ua.org.wikimedia.mediawiki4s.dumps.{BulkInput, BulkOutput, DumpError, FolderFiles}

/** What a store has in memory: which entities are where in its file, and what is known of all the
  * others.
  *
  * @param itemsLength
  *   the length of the file of the entities
  * @param numbers
  *   every entity of the dump
  * @param last
  *   how far Wikidata's tables, which tell the merged entities, know of any
  * @param unsettled
  *   the codes, sorted, of entities that the dump lacks and of which nothing tells why
  * @param titles
  *   the pages of the items on each of the store's wikis, in their order
  * @param labels
  *   the labels of the properties in every language, as [[NameHash.labelled]]
  */
private[wikidata] final class ItemIndex(
    val about: ItemStore.About,
    val itemsLength: Long,
    places: EntityPlaces,
    numbers: EntityNumbers,
    merged: EntityPairs,
    last: LastNumbers,
    unsettled: Array[Int],
    titles: Vector[KeyedCodes],
    val labels: KeyedCodes
):

  /** Where the entity `code` stands in the file, `None` when the store has it not. */
  def place(code: Int): Option[Long] = places.get(code)

  /** What it was merged into. What the dump has as an entity of its own is none that was merged,
    * whatever the tables said, which are of another day.
    */
  def mergedInto(code: Int): Option[Int] = merged.get(code).filterNot(_ => numbers.contains(code))

  /** Whether Wikidata has no such entity, as far as the store can know: of a dump that is not
    * whole, or without the merged entities, that is of none. One with a number above all in
    * Wikidata's tables may have been made, and merged, since.
    */
  def isMissing(code: Int): Boolean =
    about.isWhole && about.knowsMerged && last.reach(code) && !numbers
      .contains(code) && merged.get(code).isEmpty &&
      Arrays.binarySearch(unsettled, code) < 0

  /** The titles of the wiki `site`, `None` when the store is not for it. */
  def titlesOf(site: String): Option[KeyedCodes] =
    Option(about.wikis.indexOf(site)).filter(_ >= 0).map(titles(_))

  def write(file: Path): Unit =
    Using.resource(FileChannel.open(file, WRITE, CREATE_NEW)): channel =>
      val out = BulkOutput(channel)
      out.int(ItemIndex.Version)
      out.long(about.dump.toEpochDay)
      for names <- Vector(about.wikis, about.languages) do
        out.int(names.size)
        names.foreach(out.text)
      out.long(about.entities)
      for holds <- Vector(about.isWhole, about.knowsMerged) do out.int(if holds then 1 else 0)
      out.long(itemsLength)
      places.write(out)
      numbers.write(out)
      merged.write(out)
      out.int(last.item)
      out.int(last.property)
      out.int(unsettled.length)
      out.ints(unsettled)
      titles.foreach(_.write(out))
      labels.write(out)
      out.long(out.checksum())
      out.flush()
      channel.force(true)

/** The file `index.bin` of a store, as [[BulkOutput]] writes numbers and arrays:
  *
  * {{{
  * Int      the format's version
  * Long     the dump's day, as the days since 1970-01-01
  * texts    the wikis: Int n and each; the languages, the same
  * Long     how many entities the dump has
  * Int, Int 1 when the dump was whole; 1 when the merged entities are known
  * Long     the length of items.bin
  * places   Int n; Int codes[n], ascending; Long places[n]
  * numbers  of the dump's items: Int n, n times Int page and its Long words[1024];
  *          of its properties, the same
  * merged   Int n; Int from[n], ascending; Int to[n]
  * Int, Int the highest number of an item and of a property in Wikidata's tables, 0 for none
  * Int n    the unsettled; Int codes[n], ascending
  * names    for each wiki, its titles: Int n; Long hashes[n], sorted; Int codes[n]
  * names    the labels of properties, the same
  * Long     the CRC-32 of all before
  * }}}
  */
private[wikidata] object ItemIndex:

  /** Raised when the layout changes, that of `items.bin` too, or how a name is hashed. */
  private val Version = 2

  private val SumLength = JLong.BYTES

  /** The index in `file`, which is damaged when it does not read. */
  def read(file: Path): ItemIndex =
    if !FolderFiles.isFile(file) then throw DumpError.NoFile(file.toString)
    try
      Using.resource(FileChannel.open(file, READ)): channel =>
        val in = BulkInput(channel)
        if in.int() != Version then
          throw DumpError.Damaged(s"$file is of a store of another version: make the store again")
        require(channel.size > SumLength)
        val sum = checksum(file, channel.size - SumLength)
        val index = rest(in)
        require(in.long() == sum && in.atEnd)
        index
    catch case _: NotWhole => throw DumpError.Damaged(s"$file: ${ItemStore.Broken}")

  private def rest(in: BulkInput): ItemIndex =
    val day = in.long()
    require(ChronoField.EPOCH_DAY.range.isValidValue(day))
    val wikis = texts(in)
    val languages = texts(in)
    val entities = in.long()
    val isWhole = in.int() == 1
    val knowsMerged = in.int() == 1
    val itemsLength = in.long()
    val places = EntityPlaces.read(in, itemsLength)
    val numbers = EntityNumbers.read(in)
    val merged = EntityPairs.read(in)
    val last = LastNumbers(in.int(), in.int())
    val unsettled = SortedLists.ascending(in.ints(in.int()))
    ItemIndex(
      ItemStore.About(
        LocalDate.ofEpochDay(day),
        wikis,
        languages,
        entities,
        places.size,
        unsettled.length,
        isWhole,
        knowsMerged
      ),
      itemsLength,
      places,
      numbers,
      merged,
      last,
      unsettled,
      wikis.map(_ => KeyedCodes.read(in)),
      KeyedCodes.read(in)
    )

  private def texts(in: BulkInput): Vector[String] = Vector.fill(in.int())(in.text())

  /** The CRC-32 of the first `length` bytes of `file`. */
  private def checksum(file: Path, length: Long): Long =
    val sum = CRC32()
    val buffer = new Array[Byte](ChunkSize)
    Using.resource(Files.newInputStream(file))(add(_, length, buffer, sum))
    sum.getValue

  private val ChunkSize = 1 << 16

  @tailrec
  private def add(in: InputStream, left: Long, buffer: Array[Byte], sum: CRC32): Unit =
    val count = in.read(buffer, 0, left.min(buffer.length.toLong).toInt)
    if count > 0 then
      sum.update(buffer, 0, count)
      add(in, left - count, buffer, sum)
