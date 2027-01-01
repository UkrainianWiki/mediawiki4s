package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.RandomAccessFile
import java.lang.Long as JLong
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption.READ
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.time.temporal.ChronoField

import scala.annotation.tailrec
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.*
import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.{NotWhole, require}
import ua.org.wikimedia.mediawiki4s.id.EntityId

/** Which item of Wikidata has which item as the value of which property, which has which date, and
  * which items have a page on which wiki, taken from a dump by [[ItemLinks.make]]. Items are their
  * numbers here: 42 is Q42.
  *
  * Of a value two ranks are told apart. The ''best'' ones are those that Wikidata's query service
  * calls `wdt:`: the preferred ones, or the normal ones where nothing is preferred. The others are
  * the normal ones beside something preferred.
  *
  * Nothing but its table of contents is in memory, and any number of threads may read it. A file
  * that is not as it was written is [[DumpError.Damaged]].
  */
final class ItemLinks private (folder: Path, private val head: LinksHead):

  import ItemLinks.*

  /** What the dump had. */
  def about: About = head.about

  /** The properties of which there is any link, by their numbers. */
  def properties: Vector[EntityId] =
    head.properties.map(one => EntityCode.id(-one.property))

  /** How many links `property` has, the best ones, or with `others` the others. */
  def count(property: EntityId, others: Boolean = false): Long =
    linksOf(property).fold(0L)(one => if others then one.others else one.best)

  /** Gives `use` each link of `property` once, the item and the value, sorted by the item and then
    * by the value: the best ones, or with `others` the others instead. An id that is no property's
    * is an `IllegalArgumentException`.
    */
  def of(property: EntityId, others: Boolean = false)(use: (Int, Int) => Unit): Unit =
    for one <- linksOf(property) do
      val (from, count) = if others then (one.othersFrom, one.others) else (0L, one.best)
      val until = if others then one.part.length else one.othersFrom
      pairs(one.part, from, until, count): pair =>
        use(ItemPairs.item(pair), ItemPairs.value(pair))

  /** The dates that items have, of the same dump. */
  def dates: ItemDates = ItemDates(head.dates, fileOf)

  /** What Wikidata calls the wikis on which an item has a page, sorted. */
  def sites: Vector[String] = head.sites.map(_.name)

  /** The items with a page on the wiki `site` (`ukwiki`), read into memory, a bit for each number;
    * none for a wiki that the dump does not name.
    */
  def itemsOn(site: String): ItemNumbers =
    val numbers = EntityNumbers()
    val found = head.sites.find(_.name == site)
    for one <- found do
      pairs(one.part, 0, one.part.length, one.items): pair =>
        numbers.add(ItemPairs.item(pair)): Unit
    ItemNumbers(numbers, found.fold(0)(_.items))

  /** Reads all files, and fails when a byte of one is another than when it was made. */
  def check(): Unit =
    for part <- head.parts if MappedFile.open(fileOf(part)).checksum() != part.checksum do
      throw LinksHead.damaged(folder.resolve(part.name))

  private def linksOf(property: EntityId): Option[LinksHead.Links] =
    val number = LinksHead.numberOf(property)
    head.properties.find(_.property == number)

  /** Gives `use` the `count` pairs that stand in a file from one place to another. */
  private def pairs(part: IndexHead.Part, from: Long, until: Long, count: Long)(
      use: Long => Unit
  ): Unit =
    val file = fileOf(part)
    // What `use` fails with is no failure of the file
    Using.resource(FolderFiles.naming(file)(RandomAccessFile(file.toFile, "r"))): open =>
      val reader = PairReader(file, open, from, count)

      @tailrec
      def go(): Unit =
        val some = reader.next()
        if some.nonEmpty then
          some.foreach(use)
          go()
      go()
      if reader.end != until then throw LinksHead.damaged(file)

  /** The file `part`, which must be as long as it was. */
  private def fileOf(part: IndexHead.Part): Path =
    val file = folder.resolve(part.name)
    if FolderFiles.sizeOf(file).getOrElse(throw DumpError.NoFile(file.toString)) != part.length then
      throw LinksHead.damaged(file)
    file

object ItemLinks:

  /** What a dump had.
    *
    * @param dump
    *   the day of the dump
    * @param entities
    *   how many different items and properties were in it
    * @param best
    *   how many links of the best rank there are of all properties, and `others` how many others
    * @param leftOut
    *   the statements that are no links
    * @param dates
    *   how many dates there are of all properties and both ranks, and `datesLeftOut` the statements
    *   that are no dates, and what some of the kept ones lack
    * @param isWhole
    *   whether the dump was read to its end
    */
  final case class About(
      dump: LocalDate,
      entities: Long,
      best: Long,
      others: Long,
      leftOut: LeftOut,
      dates: Long,
      datesLeftOut: DateCounts,
      isWhole: Boolean
  )

  /** How many statements for an item as the value are no links, by the reason.
    *
    * @param deprecated
    *   of the deprecated rank, whatever they say
    * @param unknown
    *   "unknown value", and `noValue` "no value"
    * @param otherEntities
    *   values that are properties, lexemes or other entities than items
    */
  final case class LeftOut(
      deprecated: Long = 0,
      unknown: Long = 0,
      noValue: Long = 0,
      otherEntities: Long = 0
  ):
    private[wikidata] def and(more: LeftOut): LeftOut = LeftOut(
      deprecated + more.deprecated,
      unknown + more.unknown,
      noValue + more.noValue,
      otherEntities + more.otherEntities
    )

  /** How many statements whose property is for dates are no dates here, by the reason, and how many
    * dates are kept without a field of theirs.
    *
    * @param deprecated
    *   of the deprecated rank, whatever they say
    * @param unknown
    *   "unknown value", and `noValue` "no value"
    * @param otherCalendar
    *   dates of another calendar than the Gregorian and the Julian
    * @param unreadable
    *   values that are no date as Wikibase writes it
    * @param before
    *   kept dates with a number in their field `before` other than 0, which Wikibase does not use;
    *   so for `after` and `timezone`
    */
  final case class DateCounts(
      deprecated: Long = 0,
      unknown: Long = 0,
      noValue: Long = 0,
      otherCalendar: Long = 0,
      unreadable: Long = 0,
      before: Long = 0,
      after: Long = 0,
      timezone: Long = 0
  ):
    private[wikidata] def and(more: DateCounts): DateCounts = DateCounts(
      deprecated + more.deprecated,
      unknown + more.unknown,
      noValue + more.noValue,
      otherCalendar + more.otherCalendar,
      unreadable + more.unreadable,
      before + more.before,
      after + more.after,
      timezone + more.timezone
    )

  /** How far the links are. */
  enum Progress:

    /** So much of the dump's file, which has `size` bytes, was read, and so many entities, links
      * and dates were in it. It is told now and then, and at the end.
      */
    case Reading(bytes: Long, size: Long, entities: Long, links: Long, dates: Long)

    /** All is read, and the links and dates are being put together by their properties. */
    case Joining

  /** Takes the links and the dates out of `dump`, in one pass over it, into the new folder
    * `folder`; one that is there is a `FileAlreadyExistsException`. When it fails or is
    * interrupted, nothing is left; a process that is killed leaves a folder `.mediawiki4s-*` beside
    * `folder`, which is safe to delete. Until the end all waits on that disk once more.
    *
    * A dump that is cut short gives those of what is there of it, which [[About.isWhole]] tells.
    * Only what items have is taken, not the statements of properties. An item that the dump has
    * twice counts by its first line. A line that is not as Wikidata writes it is
    * [[DumpError.Damaged]], which tells the number of the line.
    *
    * On 3 threads `-Xmx4g` was enough for the links of the whole dump, whose folder has 2.1 GB; the
    * dates, which came later, are not among these figures. The runs, which are beside it until the
    * end, take about twice as much as the folder, by a small part of the dump. So there must be
    * room for some three times the folder.
    *
    * @param threads
    *   how many unpack the dump and read its lines
    * @param told
    *   is given how far it is, on the caller's thread
    */
  def make(dump: ItemDump, folder: Path, threads: Int, told: Progress => Unit): About =
    make(dump, folder, threads, told, UsualRun)

  /** @param together
    *   how many links and dates are sorted in memory at a time
    * @param dateBlock
    *   how many dates a block of the folder has
    */
  private[wikidata] def make(
      dump: ItemDump,
      folder: Path,
      threads: Int,
      told: Progress => Unit,
      together: Int,
      dateBlock: Int = DateBlocks.Together
  ): About =
    dump.requireFile()
    val size = Files.size(dump.file)
    Using.resource(ItemLinksWriter(folder, together, dateBlock)): writer =>
      val progress =
        BytesRead: bytes =>
          told(Progress.Reading(bytes, size, writer.entities, writer.links, writer.dates))
      val read =
        // A part is added when the next one is there, in their order and on this thread
        dump.read(threads, progress.seen(_))(LinksOfPart())(
          _.add(_),
          (before, next) =>
            writer.add(before)
            next
        )
      writer.add(read.value)
      progress.tell()
      told(Progress.Joining)
      writer.finish(dump.date, read.isWhole)

  /** 32 million, for which some 600 MB of memory are taken at most. */
  private val UsualRun = 1 << 25

  /** The links in `folder`, which [[make]] made. Its files are looked at, not read: see
    * [[ItemLinks.check]]. A file that is not there is [[DumpError.NoFile]]; one that is damaged, or
    * a folder of another version of this library that writes it otherwise, [[DumpError.Damaged]].
    */
  def open(folder: Path): ItemLinks =
    val links = ItemLinks(folder, LinksHead.read(folder.resolve(LinksHead.Name)))
    links.head.parts.foreach(links.fileOf(_): Unit)
    links

/** A set of items by their numbers. Any number of threads may ask it. */
final class ItemNumbers private[wikidata] (numbers: EntityNumbers, val size: Int):

  /** Whether Q`item` is one of them. */
  def contains(item: Int): Boolean = item > 0 && numbers.contains(item)

object ItemNumbers:

  /** The set of `items`, in which one may be more than once. A number below 1, which no item has,
    * is an `IllegalArgumentException`.
    */
  def of(items: IterableOnce[Int]): ItemNumbers =
    val numbers = EntityNumbers()
    val size = items.iterator.count: item =>
      if item < 1 then throw IllegalArgumentException(s"$item is no item's number")
      numbers.add(item)
    ItemNumbers(numbers, size)

/** The table of contents of [[ItemLinks]]. */
private[wikidata] final case class LinksHead(
    about: ItemLinks.About,
    properties: Vector[LinksHead.Links],
    dates: Vector[LinksHead.Dates],
    sites: Vector[LinksHead.Site]
):

  def parts: Vector[IndexHead.Part] =
    properties.map(_.part) ++ dates.map(_.part) ++ sites.map(_.part)

  def write(file: Path): Unit = IndexHead.writing(file): out =>
    out.int(LinksHead.Version)
    out.long(about.dump.toEpochDay)
    out.long(about.entities)
    val left = about.leftOut
    for count <- Vector(left.deprecated, left.unknown, left.noValue, left.otherEntities) do
      out.long(count)
    out.int(if about.isWhole then 1 else 0)
    out.int(properties.size + dates.size)
    for one <- properties do
      out.int(one.property)
      out.int(LinksHead.ValuesAreItems)
      out.long(one.best)
      out.long(one.others)
      out.long(one.othersFrom)
      out.long(one.part.length)
      out.long(one.part.checksum)
    for one <- dates do
      out.int(one.property)
      out.int(LinksHead.ValuesAreTimes)
      out.long(one.best)
      out.long(one.others)
      out.long(one.table)
      LinksHead.writeCounts(out, one.leftOut)
      out.long(one.part.length)
      out.long(one.part.checksum)
    out.int(sites.size)
    for one <- sites do
      out.text(one.name)
      out.int(one.items)
      out.long(one.part.length)
      out.long(one.part.checksum)
    out.long(out.checksum())

private[wikidata] object LinksHead:

  /** Where the links of a property are.
    *
    * @param best
    *   how many of them are of the best rank; `others` how many are not, which begin at
    *   `othersFrom`
    */
  final case class Links(
      property: Int,
      best: Long,
      others: Long,
      othersFrom: Long,
      part: IndexHead.Part
  )

  /** Where the dates of a property are, sorted by their years.
    *
    * @param best
    *   how many of them are of the best rank, and `others` how many are not
    * @param table
    *   where the table of the blocks begins, after them
    */
  final case class Dates(
      property: Int,
      best: Long,
      others: Long,
      table: Long,
      leftOut: ItemLinks.DateCounts,
      part: IndexHead.Part
  )

  /** The items with a page on a wiki. */
  final case class Site(name: String, items: Int, part: IndexHead.Part)

  val Name: String = "links.bin"

  def nameOf(property: Int): String = s"P$property.bin"

  def nameOfDates(property: Int): String = s"T$property.bin"

  def nameOf(site: String): String = s"$site.items.bin"

  /** Raised when the layout of the files changes. */
  private val Version = 2

  /** What the values of a property are. Others would get numbers of their own. */
  private val ValuesAreItems = 1
  private val ValuesAreTimes = 2

  /** The number of `property`, which must be one. */
  def numberOf(property: EntityId): Int =
    if !property.isProperty then throw IllegalArgumentException(s"${property.value} is no property")
    -EntityCode.of(property)

  private def writeCounts(out: BulkOutput, counts: ItemLinks.DateCounts): Unit =
    out.long(counts.deprecated)
    out.long(counts.unknown)
    out.long(counts.noValue)
    out.long(counts.otherCalendar)
    out.long(counts.unreadable)
    out.long(counts.before)
    out.long(counts.after)
    out.long(counts.timezone)

  private def readCounts(in: BulkInput): ItemLinks.DateCounts = ItemLinks.DateCounts(
    deprecated = in.long(),
    unknown = in.long(),
    noValue = in.long(),
    otherCalendar = in.long(),
    unreadable = in.long(),
    before = in.long(),
    after = in.long(),
    timezone = in.long()
  )

  def damaged(file: Path): DumpError =
    DumpError.Damaged(s"$file is not as it was written: make the links again")

  def read(file: Path): LinksHead =
    if !FolderFiles.isFile(file) then throw DumpError.NoFile(file.toString)
    try
      Using.resource(FileChannel.open(file, READ)): channel =>
        val in = BulkInput(channel)
        if in.int() != Version then
          throw DumpError.Damaged(s"$file was written by another version: make the links again")
        require(channel.size > JLong.BYTES)
        val sum = ItemIndex.checksum(file, channel.size - JLong.BYTES)
        val head = rest(in)
        require(in.long() == sum && in.atEnd)
        head
    catch case _: NotWhole => throw damaged(file)

  private def rest(in: BulkInput): LinksHead =
    val day = in.long()
    require(ChronoField.EPOCH_DAY.range.isValidValue(day))
    val entities = in.long()
    val leftOut = ItemLinks.LeftOut(in.long(), in.long(), in.long(), in.long())
    val isWhole = in.int() == 1
    val entries = Vector.fill(in.int())(entry(in))
    val properties = entries.collect { case links: Links => links }
    val dates = entries.collect { case dates: Dates => dates }
    val sites = Vector.fill(in.int()):
      val name = in.text()
      Site(name, in.int(), IndexHead.Part(nameOf(name), in.long(), in.long()))
    val about = ItemLinks.About(
      LocalDate.ofEpochDay(day),
      entities,
      properties.map(_.best).sum,
      properties.map(_.others).sum,
      leftOut,
      dates.map(one => one.best + one.others).sum,
      dates.map(_.leftOut).foldLeft(ItemLinks.DateCounts())(_.and(_)),
      isWhole
    )
    LinksHead(about, properties, dates, sites)

  private def entry(in: BulkInput): Links | Dates =
    val property = in.int()
    val kind = in.int()
    require(kind == ValuesAreItems || kind == ValuesAreTimes)
    val (best, others, place) = (in.long(), in.long(), in.long())
    if kind == ValuesAreItems then
      Links(property, best, others, place, IndexHead.Part(nameOf(property), in.long(), in.long()))
    else
      val leftOut = readCounts(in)
      val part = IndexHead.Part(nameOfDates(property), in.long(), in.long())
      Dates(property, best, others, place, leftOut, part)
