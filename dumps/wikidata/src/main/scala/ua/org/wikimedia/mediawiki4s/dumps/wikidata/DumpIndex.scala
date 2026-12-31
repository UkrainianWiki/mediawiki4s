package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.RandomAccessFile
import java.lang.Long as JLong
import java.nio.channels.FileChannel
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.{CREATE_NEW, READ, WRITE}
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.time.temporal.ChronoField
import java.util.Arrays

import scala.annotation.tailrec
import scala.util.{Try, Using}

import ua.org.wikimedia.mediawiki4s.dumps.*
import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.{NotWhole, require}

/** Which block of a packed dump has which entity, page and label, and what is known of the entities
  * that the dump lacks. All but its head stays on the disk and is read as it is needed.
  *
  * A place in it that cannot be is [[DumpError.Damaged]], and so is an entity that is then not in
  * the block that it names; any other change of a byte in the parts on the disk is found by
  * [[check]] alone.
  */
private[wikidata] final class DumpIndex private (folder: Path, head: IndexHead):

  import DumpIndex.*

  private val parts = head.parts.map(part => part.name -> opened(part)).toMap
  private val starts = parts(StartsName)
  private val entities = parts(EntitiesName)
  private val merged = parts(MergedName)
  private val titles = parts(TitlesName)

  /** What is known of the entities that the dump lacks. */
  val absent: AbsentEntities = AbsentEntities(
    blockOf(_).isDefined,
    targetOf,
    head.last,
    head.unsettled,
    head.about.isWhole && head.about.knowsMerged
  )

  def about: IndexedDump.About = head.about

  /** What Wikidata calls the wikis on which the dump's items have a page, sorted. */
  def sites: Vector[String] = head.sites.map(_.name)

  /** The block that has the entity `code`, `None` when the dump lacks it. */
  def blockOf(code: Int): Option[Int] = reading:
    val block = BlockNumbers.find(entities, code)
    require(block.forall(_ < head.about.blocks))
    block

  /** Where a block begins in the dump's file; that after the last one is where the file ends. */
  def startOf(block: Int): Long = reading(starts.long(block.toLong * JLong.BYTES))

  /** The items by the hashes of their titles on the wiki `site`, `None` when the dump has none. */
  def titlesOf(site: String): Option[HashedCodes] =
    placesOfTitles.get(site).map((from, size) => HashedCodes(titles, from, size))

  /** The items with a page on the wiki `site`, each step of which reads the disk. */
  def itemsOn(site: String): Iterator[Int] =
    titlesOf(site).fold(Iterator.empty[Int]): titles =>
      Iterator.range(0, titles.size).map(at => reading(titles.code(at)))

  private val placesOfTitles: Map[String, (Long, Int)] =
    val from = head.sites.scanLeft(0L)((before, site) => before + site.titles * NameLength)
    head.sites.zip(from).map((site, from) => site.name -> (from, site.titles)).toMap

  /** The properties by the hashes of their labels, as [[NameHash.labelled]]. */
  val labels: HashedCodes = HashedCodes(parts(LabelsName), 0, head.labels)

  private def targetOf(code: Int): Option[Int] = reading:
    val pairs = HashedCodes(merged, 0, head.merged)
    pairs.get(code.toLong).nextOption()

  /** What `read` gives of the parts on the disk. */
  def reading[A](read: => A): A =
    try read
    catch case _: NotWhole => throw damaged(folder)

  /** Reads all of it, and fails when a byte of it has changed since it was made. */
  def check(): Unit =
    for part <- head.parts if parts(part.name).checksum() != part.checksum do
      throw damaged(folder.resolve(part.name))

  private def opened(part: IndexHead.Part): MappedFile =
    val file = folder.resolve(part.name)
    if FolderFiles.sizeOf(file).getOrElse(throw DumpError.NoFile(file.toString)) != part.length then
      throw damaged(file)
    MappedFile.open(file)

private[wikidata] object DumpIndex:

  val HeadName: String = "head.bin"
  val StartsName: String = "blocks.bin"
  val EntitiesName: String = "entities.bin"
  val TitlesName: String = "titles.bin"
  val LabelsName: String = "labels.bin"
  val MergedName: String = "merged.bin"

  /** What a title takes: its hash and its item. */
  private val NameLength = (JLong.BYTES + Integer.BYTES).toLong

  private val Names =
    Set(HeadName, StartsName, EntitiesName, TitlesName, LabelsName, MergedName)

  /** Whether `path` is an index, whole or damaged: a folder with nothing else in it. Links are
    * none, also to an index or a file of one, and folders are no files of one.
    */
  def isOne(path: Path): Boolean =
    Files.isDirectory(path, NOFOLLOW_LINKS) && FolderFiles
      .listed(path)
      .exists(_.forall: file =>
        Names(file.getFileName.toString) && Files.isRegularFile(file, NOFOLLOW_LINKS))

  /** Where the index of the packed dump `file` is. */
  def folderOf(file: Path): Path = file.resolveSibling(s"${file.getFileName}.index")

  /** The index of `file`, refused when it is of another one: that it is of this is known by the
    * length and the last bytes, among which the last block has its checksum. When another index
    * takes its place meanwhile, that one is opened: never the head of one with the parts of the
    * other.
    *
    * @param between
    *   is called when the head is read and the parts are not, so that a spec can change them then
    */
  @tailrec
  def open(file: Path, between: () => Unit = () => ()): DumpIndex =
    val folder = folderOf(file)
    val headFile = folder.resolve(HeadName)
    val (head, checksum) = IndexHead.withChecksum(headFile)
    val size = FolderFiles.sizeOf(file).getOrElse(throw DumpError.NoFile(file.toString))
    if size != head.length || !Arrays.equals(endOf(file), head.end) then
      throw DumpError.Damaged(
        s"$folder is not the index of $file as it is now: make the index again"
      )
    between()
    val opened = Try(DumpIndex(folder, head))
    if IndexHead.checksumOf(headFile).contains(checksum) then opened.get else open(file, between)

  private def damaged(file: Path): DumpError =
    DumpError.Damaged(s"$file: the index is damaged: make it again")

  /** How many of the last bytes of a dump are compared. */
  private val EndLength = 64

  /** The last bytes of `file`. */
  def endOf(file: Path): Array[Byte] = FolderFiles.naming(file):
    Using.resource(RandomAccessFile(file.toFile, "r")): open =>
      val end = new Array[Byte](open.length.min(EndLength).toInt)
      open.seek(open.length - end.length)
      open.readFully(end)
      end

/** What of an index is in memory.
  *
  * @param length
  *   that of the dump's file, and `end` its last bytes
  * @param labels
  *   how many labels the properties have, `merged` how many entities are merged
  */
private[wikidata] final case class IndexHead(
    about: IndexedDump.About,
    length: Long,
    end: Array[Byte],
    last: LastNumbers,
    unsettled: Array[Int],
    sites: Vector[IndexHead.Site],
    labels: Int,
    merged: Int,
    parts: Vector[IndexHead.Part]
):

  def write(file: Path): Unit = IndexHead.writing(file): out =>
    out.int(IndexHead.Version)
    out.long(about.dump.toEpochDay)
    out.int(about.blockSize)
    out.int(about.blocks)
    out.long(about.entities)
    for holds <- Vector(about.isWhole, about.knowsMerged) do out.int(if holds then 1 else 0)
    out.long(length)
    out.int(end.length)
    out.bytes(end)
    out.int(last.item)
    out.int(last.property)
    out.int(unsettled.length)
    out.ints(unsettled)
    out.int(sites.size)
    for site <- sites do
      out.text(site.name)
      out.int(site.titles)
    out.int(labels)
    out.int(merged)
    out.int(parts.size)
    for part <- parts do
      out.text(part.name)
      out.long(part.length)
      out.long(part.checksum)
    out.long(out.checksum())

private[wikidata] object IndexHead:

  /** A wiki, and how many items have a page there. */
  final case class Site(name: String, titles: Int)

  /** A file of the index. */
  final case class Part(name: String, length: Long, checksum: Long)

  /** Raised when the layout of the index changes, or how a name is hashed. */
  private val Version = 1

  /** Makes `file` of what `write` writes, on the disk before it is given back. */
  def writing[A](file: Path)(write: BulkOutput => A): A = FolderFiles.naming(file):
    Using.resource(FileChannel.open(file, WRITE, CREATE_NEW)): channel =>
      val out = BulkOutput(channel)
      val written = write(out)
      out.flush()
      channel.force(true)
      written

  /** The checksum of the head `file` as it is now, `None` when there is none. */
  def checksumOf(file: Path): Option[Long] =
    for length <- FolderFiles.sizeOf(file) if length > JLong.BYTES
    yield ItemIndex.checksum(file, length - JLong.BYTES)

  /** The head `file` with its checksum. */
  def withChecksum(file: Path): (IndexHead, Long) =
    if !FolderFiles.isFile(file) then throw DumpError.NoFile(file.toString)
    try
      Using.resource(FileChannel.open(file, READ)): channel =>
        val in = BulkInput(channel)
        if in.int() != Version then
          throw DumpError.Damaged(
            s"$file was written by another version: make the index again"
          )
        require(channel.size > JLong.BYTES)
        val sum = ItemIndex.checksum(file, channel.size - JLong.BYTES)
        val head = rest(in)
        require(in.long() == sum && in.atEnd)
        head -> sum
    catch case _: NotWhole => throw DumpError.Damaged(s"$file: the index is damaged: make it again")

  private def rest(in: BulkInput): IndexHead =
    val day = in.long()
    require(ChronoField.EPOCH_DAY.range.isValidValue(day))
    val blockSize = in.int()
    val blocks = in.int()
    val entities = in.long()
    val isWhole = in.int() == 1
    val knowsMerged = in.int() == 1
    val length = in.long()
    val end = in.bytes(in.int())
    val last = LastNumbers(in.int(), in.int())
    val unsettled = SortedLists.ascending(in.ints(in.int()))
    val sites = Vector.fill(in.int())(Site(in.text(), in.int()))
    val labels = in.int()
    val merged = in.int()
    val parts = Vector.fill(in.int())(Part(in.text(), in.long(), in.long()))
    IndexHead(
      IndexedDump.About(
        LocalDate.ofEpochDay(day),
        blockSize,
        blocks,
        sites.map(_.name),
        entities,
        unsettled.length,
        isWhole,
        knowsMerged
      ),
      length,
      end,
      last,
      unsettled,
      sites,
      labels,
      merged,
      parts
    )
