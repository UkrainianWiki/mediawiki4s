package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.{IOException, OutputStream}
import java.nio.channels.FileChannel
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.{CREATE_NEW, WRITE}
import java.nio.file.{FileAlreadyExistsException, Files, Path}
import java.time.LocalDate

import scala.util.Using
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.dumps.*

/** Makes the index of a packed dump of what is found in its blocks, in the folder `partial`, from
  * which it gets its place when all is written. [[close]] removes the folder. One thread uses it.
  *
  * @param packed
  *   the dump's file, whose blocks `out` is given
  * @param place
  *   puts the finished index, the folder that it is given, where it belongs
  */
private[wikidata] final class IndexedDumpWriter private (
    partial: PartialFolder,
    packed: Path,
    out: OutputStream,
    place: Path => Unit
) extends AutoCloseable:

  import DumpIndex.*
  import IndexedDumpWriter.*

  private val index = Files.createDirectory(partial.path.resolve(IndexFolder))
  private val blocks = BlockWriter(out)
  private val titles = TitlesOfWikis(partial.path.resolve(RawTitles))
  private val labels = FoundNames()

  /** `None` once it is written: the titles, which are sorted next, need the memory. */
  private var places = Option(BlockNumbers()) // scalafix:ok DisableSyntax.var

  /** Every entity that was added. */
  val numbers: EntityNumbers = EntityNumbers()
  private var count = 0L // scalafix:ok DisableSyntax.var

  /** How many different entities were added. */
  def entities: Long = count

  /** How many bytes the blocks have that were added. */
  def length: Long = blocks.length

  /** Adds the next block. An entity that an earlier one has is passed over. */
  def add(found: BlockEntities): Unit = Interruptible:
    val block = FolderFiles.naming(packed)(blocks.add(found.frame))
    val (added, before) = found.codes.partition(numbers.add)
    for
      noted <- places
      code <- added
    do noted.add(code, block)
    count += added.length
    val passed = before.toSet
    for (site, names) <- found.titles do titles.add(site, names.without(passed))
    labels.addAll(found.labels.without(passed))

  /** Writes the index, and gives all its place. */
  def finish(told: Told): IndexedDump.About = Interruptible:
    FolderFiles.naming(packed)(out.close())
    val starts = part(StartsName)(_.longs(blocks.bounds))
    val entities = part(EntitiesName)(out => places.foreach(_.write(out)))
    places = None
    val pages = part(TitlesName)(titles.write)
    titles.close()
    val called = part(LabelsName)(writeNames(labels.sorted))
    val merged = part(MergedName)(writeNames(byCode(told.merged)))
    val sites = pages.written.map(IndexHead.Site(_, _))
    val about = IndexedDump.About(
      told.date,
      told.blockSize,
      blocks.count,
      sites.map(_.name),
      count,
      told.unsettled.length,
      told.isWhole,
      told.knowsMerged
    )
    IndexHead(
      about,
      blocks.length,
      endOf(packed),
      told.last,
      told.unsettled,
      sites,
      called.written,
      merged.written,
      Vector(starts, entities, pages, called, merged).map(_.part)
    ).write(index.resolve(HeadName))
    place(index)
    about

  /** Makes the file `name` of the index of what `write` writes. */
  private def part[A](name: String)(write: BulkOutput => A): Written[A] =
    val file = index.resolve(name)
    val (written, checksum) = IndexHead.writing(file)(out => write(out) -> out.checksum())
    Written(written, IndexHead.Part(name, Files.size(file), checksum))

  private def writeNames(names: KeyedCodes)(out: BulkOutput): Int =
    names.writeValues(out)
    names.size

  private def byCode(pairs: EntityPairs): KeyedCodes =
    val found = FoundNames()
    pairs.foreach((from, to) => found.add(from.toLong, to))
    found.sorted

  /** Removes what was written and has no place yet. */
  def close(): Unit =
    try
      try out.close()
      finally titles.close()
    finally partial.close()

private[wikidata] object IndexedDumpWriter:
  private val DumpName = "dump"
  private val IndexFolder = "index"
  private val OldIndex = "old"
  private val RawTitles = "titles.raw"

  /** Makes the packed dump `file` too, of the blocks as they are added. Neither it nor its index
    * may be there yet, also at the end. The dump gets its place first: without an index it is read
    * once more for one, while an index without its dump is good for nothing.
    *
    * @param guarded
    *   what is written to the dump's file goes through
    */
  def ofNew(file: Path, guarded: OutputStream => OutputStream): IndexedDumpWriter =
    val target = file.toAbsolutePath
    val targetIndex = DumpIndex.folderOf(target)
    def refuseIfThere(): Unit =
      for path <- Vector(target, targetIndex) if Files.exists(path, NOFOLLOW_LINKS) do
        throw FileAlreadyExistsException(path.toString)
    refuseIfThere()
    inPartial(target): partial =>
      val packed = partial.path.resolve(DumpName)
      def place(index: Path): Unit =
        // On the disk before it gets its name, as the index is
        FolderFiles.naming(packed)(Using.resource(FileChannel.open(packed, WRITE))(_.force(true)))
        refuseIfThere()
        // Two that are made at once: the first name that is given stays, and a folder never takes
        // the place of one that has files
        PartialFolder.place(packed, target)
        try Files.move(index, targetIndex, ATOMIC_MOVE): Unit
        catch
          case failure: IOException =>
            Files.delete(target)
            throw failure
      val opened = Files.newOutputStream(packed, WRITE, CREATE_NEW)
      try IndexedDumpWriter(partial, packed, guarded(opened), place)
      catch case NonFatal(e) => throw closing(opened, e)

  /** Makes the index alone of the packed dump `file`, whose blocks are added as they are read. One
    * that is there is replaced when the new one is whole. What is no index is not touched: it is a
    * `FileAlreadyExistsException`.
    */
  def ofOld(file: Path): IndexedDumpWriter =
    val target = file.toAbsolutePath
    val targetIndex = DumpIndex.folderOf(target)
    def isThere: Boolean = Files.exists(targetIndex, NOFOLLOW_LINKS)
    def refuseOther(): Unit =
      if isThere && !DumpIndex.isOne(targetIndex) then
        throw FileAlreadyExistsException(
          targetIndex.toString,
          Option.empty[String].orNull,
          "it is no index that this library made"
        )
    refuseOther()
    inPartial(target): partial =>
      def place(index: Path): Unit =
        val old = partial.path.resolve(OldIndex)
        refuseOther()
        if isThere then
          Files.move(targetIndex, old, ATOMIC_MOVE): Unit
          try Files.move(index, targetIndex, ATOMIC_MOVE): Unit
          catch
            case failure: IOException =>
              try Files.move(old, targetIndex, ATOMIC_MOVE): Unit
              catch case e: IOException => failure.addSuppressed(e)
              throw failure
        else Files.move(index, targetIndex, ATOMIC_MOVE): Unit
      IndexedDumpWriter(partial, target, OutputStream.nullOutputStream, place)

  private def inPartial(target: Path)(
      open: PartialFolder => IndexedDumpWriter
  ): IndexedDumpWriter =
    val partial = PartialFolder(target)
    try open(partial)
    catch case NonFatal(e) => throw closing(partial, e)

  /** `failure`, after which `open` is closed. */
  private def closing(open: AutoCloseable, failure: Throwable): Throwable =
    try open.close()
    catch case NonFatal(e) => failure.addSuppressed(e)
    failure

  /** What the dump and the tables told, known only at the end; see `ItemStoreWriter.Told`. */
  final case class Told(
      date: LocalDate,
      blockSize: Int,
      isWhole: Boolean,
      knowsMerged: Boolean,
      merged: EntityPairs,
      last: LastNumbers,
      unsettled: Array[Int]
  )

  /** What the writing of a part of the index gave. */
  private final case class Written[A](written: A, part: IndexHead.Part)
