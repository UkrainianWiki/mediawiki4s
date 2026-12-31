package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.{IOException, OutputStream}
import java.nio.channels.FileChannel
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.{CREATE_NEW, WRITE}
import java.nio.file.{FileAlreadyExistsException, Files, Path}
import java.time.LocalDate
import java.util.UUID

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.*

/** Makes the packed dump `file` and its index, neither of which may be there yet: beside them, in a
  * folder `.mediawiki4s-*`, from which they get their places when all is written, the dump last.
  * The folder is removed when it is done or has failed. One thread uses it.
  *
  * @param guarded
  *   what is written to the dump's file goes through
  */
private[wikidata] final class IndexedDumpWriter(
    file: Path,
    date: LocalDate,
    blockSize: Int,
    guarded: OutputStream => OutputStream
) extends AutoCloseable:

  import DumpIndex.*
  import IndexedDumpWriter.*

  private val target = file.toAbsolutePath
  private val targetIndex = DumpIndex.folderOf(target)
  refuseIfThere()

  private val partial =
    Files.createDirectories(target.getParent)
    // With the rights of any new folder: that of createTempDirectory is its owner's alone
    Files.createDirectory(target.resolveSibling(s"$PartialPrefix${UUID.randomUUID}"))
  private val packed = partial.resolve(DumpName)
  private val index = Files.createDirectory(partial.resolve(IndexFolder))

  private val out = guarded(Files.newOutputStream(packed, WRITE, CREATE_NEW))
  private val blocks = BlockWriter(out)
  private val titles = TitlesOfWikis(partial.resolve(RawTitles))
  private val labels = FoundNames()
  private val places = BlockNumbers()

  /** Every entity that was added. */
  val numbers: EntityNumbers = EntityNumbers()
  private var count = 0L // scalafix:ok DisableSyntax.var

  /** How many different entities were added. */
  def entities: Long = count

  /** How many bytes of the packed dump are written. */
  def length: Long = blocks.length

  /** Adds the next block. An entity that an earlier one has is passed over. */
  def add(found: BlockEntities): Unit =
    val block = FolderFiles.naming(packed)(blocks.add(found.frame))
    val (added, before) = found.codes.distinct.partition(numbers.add)
    added.foreach(places.add(_, block))
    count += added.length
    val passed = before.toSet
    for (site, names) <- found.titles do titles.add(site, names.without(passed))
    labels.addAll(found.labels.without(passed))

  /** Ends the dump, which is then at its place with its index. */
  def finish(told: Told): IndexedDump.About = Interruptible:
    FolderFiles.naming(packed):
      out.flush()
      out.close()
      // On the disk before it gets its name, as the index is
      Using.resource(FileChannel.open(packed, WRITE))(_.force(true))
    val starts = part(StartsName)(_.longs(blocks.bounds))
    val entities = part(EntitiesName)(places.write)
    val pages = part(TitlesName)(titles.write)
    val called = part(LabelsName)(writeNames(labels.sorted))
    val merged = part(MergedName)(writeNames(byCode(told.merged)))
    val sites = pages.written.map(IndexHead.Site(_, _))
    val about = IndexedDump.About(
      date,
      blockSize,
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
    place()
    about

  /** The index first: where a dump is, its index is too. */
  private def place(): Unit =
    refuseIfThere()
    Files.move(index, targetIndex, ATOMIC_MOVE): Unit
    try Files.move(packed, target, ATOMIC_MOVE): Unit
    catch
      case failure: IOException =>
        Files.move(targetIndex, index, ATOMIC_MOVE): Unit
        throw failure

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

  /** Removes what was written, unless the dump is finished. */
  def close(): Unit =
    try
      try out.close()
      finally titles.close()
    finally
      if Files.exists(index) then
        FolderFiles.entries(Files.list(index)).foreach(Files.delete(_))
        Files.delete(index)
      FolderFiles.entries(Files.list(partial)).foreach(Files.delete(_))
      Files.delete(partial)

  private def refuseIfThere(): Unit =
    for path <- Vector(target, targetIndex) if Files.exists(path) do
      throw FileAlreadyExistsException(path.toString)

private[wikidata] object IndexedDumpWriter:
  private val PartialPrefix = ".mediawiki4s-"
  private val DumpName = "dump"
  private val IndexFolder = "index"
  private val RawTitles = "titles.raw"

  /** What the dump and the tables told, known only at the end; see `ItemStoreWriter.Told`. */
  final case class Told(
      isWhole: Boolean,
      knowsMerged: Boolean,
      merged: EntityPairs,
      last: LastNumbers,
      unsettled: Array[Int]
  )

  /** What the writing of a part of the index gave. */
  private final case class Written[A](written: A, part: IndexHead.Part)
