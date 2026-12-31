package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.{OutputStream, RandomAccessFile}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean

import scala.annotation.tailrec
import scala.collection.immutable.SortedMap
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.*
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, EntitySource, Summary}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The whole of Wikidata's dump on this computer, packed by [[IndexedDump.make]] so that any item,
  * property or page of any wiki is found in it. [[of]] gives them to the pages of one wiki. Any
  * number of threads may ask it at once.
  *
  * The index stays on the disk and is read through the system's cache of files. Entities that were
  * read stay in memory, up to the bounds of [[IndexedDump.Settings]].
  *
  * What does not unpack, or is not where the index says, is [[DumpError.Damaged]]. After [[close]]
  * every question is an `IllegalStateException`.
  */
final class IndexedDump private (
    index: DumpIndex,
    blocks: DumpBlocks,
    settings: IndexedDump.Settings,
    hash: String => Long
) extends AutoCloseable:

  import IndexedDump.*

  private val closed = AtomicBoolean()
  private val items = KeptItems(settings.namesKept, settings.itemsKept, read)

  /** What the dump has. */
  def about: About = index.about

  /** The entities for the pages of the wiki that Wikidata calls `site` (`ukwiki`); one on which no
    * item of the dump has a page is an `IllegalArgumentException`.
    *
    * An entity that Wikidata does not have is `Missing`; one of which that cannot be known is left
    * out of every answer: see [[About]], and one with a number above all that Wikidata's tables
    * had, which may be newer. Names are answered in every language.
    */
  def of(site: String): EntitySource =
    if index.titlesOf(site).isEmpty then
      throw IllegalArgumentException(s"no item of the dump has a page on $site")
    OfWiki(site)

  /** Reads what pages will ask for before they do, so that each block of the dump is unpacked once
    * for all of them: the names of `ids`, and whole ones while there is room for them. What is more
    * than the memory may hold is read again when it is asked for. Ids that the dump lacks are
    * passed over.
    *
    * What a merged entity leads to is read for it.
    *
    * @param languages
    *   those in which the pages want names, and `wikis` those whose pages: with these alone far
    *   more names have room. When none is named, all of that kind are kept.
    */
  def warm(
      ids: Iterable[EntityId],
      languages: Vector[String] = Vector.empty,
      wikis: Vector[String] = Vector.empty
  ): Unit =
    val wanted = Wanted(
      Option.when(languages.nonEmpty)(languages.toSet),
      Option.when(wikis.nonEmpty)(wikis.toSet)
    )
    val codes = ids.iterator.map(EntityCode.of).toVector
    // Properties first: pages read them whole
    val (properties, others) =
      index.reading(codes ++ codes.flatMap(index.absent.mergedInto)).distinct.partition(_ < 0)
    for codes <- Vector(properties, others) do together(codes)(items.warm(_, wanted))

  /** The items with a page on the wiki `site`, in no order that means something; none for a wiki
    * that the dump does not name. A damaged index may be told at any step.
    */
  def itemsOn(site: String): Iterator[EntityId] =
    requireOpen()
    index.itemsOn(site).map(EntityCode.id(_))

  /** Reads the whole index, and fails when a byte of it is another than when it was made. A block
    * of the dump has a checksum of its own, which is compared whenever it is read.
    */
  def check(): Unit =
    requireOpen()
    index.check()

  def close(): Unit =
    closed.set(true)
    blocks.close()

  private def requireOpen(): Unit =
    if closed.get then throw IllegalStateException("the dump is closed")

  /** Gives `use` those of `codes` that the dump has, in the order of the file and some blocks at a
    * time, so that whoever waits for one of them does not wait for all.
    */
  private def together(codes: Vector[Int])(use: Vector[Int] => Unit): Unit =
    requireOpen()
    val byBlock = SortedMap.from(codes.groupBy(index.blockOf))
    val there = byBlock.iterator.collect { case (Some(_), inOne) => inOne }
    there.grouped(BlocksTogether).foreach(all => use(all.toVector.flatten))

  /** Reads entities that the dump has: each block once, the blocks in the order of the file, beside
    * one another on threads of their own when they are more than one.
    */
  private def read(codes: Vector[Int], use: (Int, ReadEntity) => Unit): Unit =
    val byBlock = SortedMap.from(codes.groupBy(index.blockOf(_).getOrElse(throw notThere())))
    def give(found: Vector[ItemLine]): Unit =
      found.foreach(line => use(EntityCode.of(line.id), ReadEntity(line)))
    if byBlock.size <= 1 || settings.threads == 1 then
      for (block, wanted) <- byBlock do give(entitiesOf(block, wanted.toSet))
    else
      Using.resource(ReadThreads(settings.threads.min(byBlock.size), ThreadName)): threads =>
        val work = byBlock.iterator.map((block, wanted) => () => entitiesOf(block, wanted.toSet))
        val found = WorkInOrder(work, threads, HeldPerThread * threads.count)
        Iterator.continually(found.next()).takeWhile(_.isDefined).flatten.foreach(give)

  /** The entities `wanted` of a block, which must all be there. */
  private def entitiesOf(block: Int, wanted: Set[Int]): Vector[ItemLine] =
    // Reading a file does not notice it
    if Thread.interrupted() then throw InterruptedException()
    val text = blocks.read(block)

    @tailrec
    def go(from: Int, left: Set[Int], found: Vector[ItemLine]): Vector[ItemLine] =
      if left.isEmpty then found
      else if from >= text.length then throw notThere()
      else
        val end = Lines.endOf(text, from, text.length)
        ItemLine.of(text, from, end).filter(line => left(EntityCode.of(line.id))) match
          case Some(line) => go(end + 1, left - EntityCode.of(line.id), found :+ line.alone)
          case None       => go(end + 1, left, found)
    go(0, wanted, Vector.empty)

  private def notThere(): DumpError =
    DumpError.Damaged(
      "an entity is not in the block that the index of the dump names: make the index again"
    )

  /** Those of `codes` that the dump has. */
  private def there(codes: Vector[Int]): Vector[Int] =
    requireOpen()
    codes.filter(index.blockOf(_).isDefined)

  /** The first of the entities with the hash of each name that has the name itself, as `named`
    * tells by its summary; `None` for a name that none has, which says something only of a whole
    * dump.
    */
  private def withName(asked: Vector[String], found: String => Vector[Int], wanted: Wanted)(
      named: (Summary, String) => Boolean
  ): Map[String, Option[EntityId]] =
    val candidates = asked.distinct.map(name => name -> index.reading(found(name))).toMap
    // A page asks for its own item whole next
    val names =
      items.summaries(there(candidates.values.flatten.toVector), wanted, keepsWhole = true)
    AbsentEntities.told(asked): name =>
      val one = candidates(name).find(names.get(_).exists(named(_, name))).map(EntityCode.id)
      Option.when(one.isDefined || about.isWhole)(one)

  private final class OfWiki(own: String) extends EntitySource:

    def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] =
      val found = itemsWith(own, titles.map(_.value))
      AbsentEntities.told(titles)(title => found.get(title.value))

    def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
      val found = items.whole(there(ids.map(EntityCode.of)))
      AbsentEntities.told(ids): id =>
        val code = EntityCode.of(id)
        index.absent.answer(code, found.get(code).map(line => String(line.json, UTF_8)))

    override def summaries(
        ids: Vector[EntityId],
        languages: Vector[String],
        sites: Vector[String]
    ): Map[EntityId, Summary] =
      val codes = ids.map(EntityCode.of)
      val wanted = Wanted.of(languages.toSet, sites.toSet)
      val all = there(codes ++ codes.flatMap(index.absent.mergedInto))
      val found = items.summaries(all, wanted, keepsWhole = false)
      AbsentEntities.told(ids)(id => index.absent.summary(EntityCode.of(id), found.get))

    override def itemsWith(site: String, titles: Vector[String]): Map[String, Option[EntityId]] =
      requireOpen()
      index
        .titlesOf(site)
        .fold(Map.empty): hashed =>
          val wanted = Wanted.of(Set.empty, Set(site))
          withName(titles, title => hashed.get(hash(title)).toVector, wanted)(
            _.pages.get(site).contains(_)
          )

    override def properties(
        labels: Vector[String],
        language: String
    ): Map[String, Option[EntityId]] =
      requireOpen()
      def named(label: String) = index.labels.get(hash(NameHash.labelled(language, label))).toVector
      withName(labels, named, Wanted.of(Set(language), Set.empty))(
        _.labels.get(language).contains(_)
      )

object IndexedDump:

  /** What a packed dump is.
    *
    * @param dump
    *   the day of the dump
    * @param blockSize
    *   how many bytes of text its blocks have, about, and `blocks` how many they are
    * @param wikis
    *   on which its items have a page, by what Wikidata calls them, sorted
    * @param entities
    *   how many different items and properties it has
    * @param unsettled
    *   how many numbers it lacks though the table of merged entities, which is older, has them as
    *   entities of their own: they were merged or deleted in between, and are left out
    * @param isWhole
    *   whether the dump was read to its end. If not, no entity, page or property is known to be
    *   missing.
    * @param knowsMerged
    *   whether it was told which entities were merged. If not, one that the dump lacks may be
    *   merged or missing, and is left out.
    */
  final case class About(
      dump: LocalDate,
      blockSize: Int,
      blocks: Int,
      wikis: Vector[String],
      entities: Long,
      unsettled: Int,
      isWhole: Boolean,
      knowsMerged: Boolean
  )

  /** How a dump is read.
    *
    * @param namesKept
    *   how many bytes the names that stay in memory may take, about, and `itemsKept` the whole
    *   entities; 0 for none
    * @param threads
    *   how many unpack the blocks of one question, or of [[IndexedDump.warm]]
    */
  final case class Settings(
      namesKept: Long = UsualRoom,
      itemsKept: Long = UsualRoom,
      threads: Int = UsualThreads
  )

  private val UsualRoom = 64L << 20
  private val UsualThreads = 4

  /** The size of a block when nothing is said, 1 MiB. */
  val UsualBlock: Int = 1 << 20

  /** The least and the most bytes of text that a block may be asked to have. */
  val SmallestBlock: Int = 1 << 16
  val LargestBlock: Int = 1 << 28

  /** How far a dump is packed. */
  enum Progress:

    /** Wikidata's tables have so many merged entities. */
    case Merged(entities: Int)

    /** So much of the dump's file, which has `size` bytes, was read, so many entities were in it,
      * and so many bytes were written. It is told now and then, and at the end.
      */
    case Packing(bytes: Long, size: Long, entities: Long, written: Long)

    /** So much of the packed file, which has `size` bytes, was read by [[IndexedDump.index]], and
      * so many entities were in it. It is told as [[Packing]] is.
      */
    case Reading(bytes: Long, size: Long, entities: Long)

    /** All is packed, or read, and the index is being sorted and written. */
    case Indexing

  /** Packs the dump `from` anew as the file `to` and makes its index, the folder `to` with `.index`
    * after its name. Neither may be there yet. The packed file has the text of the dump to the
    * byte, and every program for zstd unpacks it.
    *
    * When it fails or is interrupted, nothing is left; a process that is killed leaves a folder
    * `.mediawiki4s-*` beside `to`, which is safe to delete. The dump gets its place just before its
    * index: one without an index was packed to its end, and [[index]] makes that.
    *
    * A dump that is cut short gives one of what is there of it, which says so.
    *
    * It takes 4 bytes of memory for each number up to the highest of an item, for the whole dump
    * some 600 MB, and besides some blocks for each thread, which with large ones are more than all
    * else. By a part of the dump, 2 GB (`-Xmx2g`) should do for 3 threads and blocks of 1 MiB. With
    * `merged` the numbers are known before the dump is read, and memory that is too small for them
    * is an `IllegalStateException` then; without, it fails when it runs out. Beside `to` there must
    * be room for the packed dump, its index, and the titles once more, some 1.6 GB, until they are
    * sorted.
    *
    * @param from
    *   the dump as it is published, packed with bzip2 or zstd or not at all, with its day in the
    *   name; a name without one is an `IllegalArgumentException`
    * @param merged
    *   Wikidata's own tables `page` and `redirect`, as for [[ItemExtract]]
    * @param threads
    *   how many unpack and pack
    * @param told
    *   is given how far it is, on the caller's thread
    * @param blockSize
    *   how many bytes of text are packed together, from [[SmallestBlock]] to [[LargestBlock]], else
    *   it is an `IllegalArgumentException`. To read one entity a whole block is unpacked, so small
    *   ones are faster to read from, and large ones take less room.
    */
  def make(
      from: Path,
      to: Path,
      merged: Option[TableReader],
      threads: Int,
      told: Progress => Unit,
      blockSize: Int = UsualBlock
  ): About = make(from, to, merged, threads, told, blockSize, NameHash.of, identity, heap)

  private[wikidata] def make(
      from: Path,
      to: Path,
      merged: Option[TableReader],
      threads: Int,
      told: Progress => Unit,
      blockSize: Int,
      hash: String => Long,
      guarded: OutputStream => OutputStream,
      heap: Long
  ): About =
    if blockSize < SmallestBlock || blockSize > LargestBlock then
      throw IllegalArgumentException(
        s"blocks of $blockSize bytes: they may have from $SmallestBlock to $LargestBlock"
      )
    merged.foreach(ItemExtract.requireWikidata)
    val dump = ItemDump(from)
    dump.requireFile()
    val size = Files.size(from)
    Using.resource(IndexedDumpWriter.ofNew(to, guarded)): writer =>
      written(writer, dump.date, merged, threads, told, heap): () =>
        val isWhole = dump.pack(threads, blockSize, hash)(
          writer.add,
          read => told(Progress.Packing(read, size, writer.entities, writer.length))
        )
        isWhole -> blockSize

  /** Makes the index of `file` again, a dump that [[make]] has packed, by one pass over it: when
    * the index is damaged, lost, of an older version of this library, or made without the tables of
    * the merged entities. The dump's file is only read.
    *
    * An index that is there is replaced when the new one is whole, and stays when it fails. Whoever
    * has it open goes on with the old one. What else has its name is not touched: it is a
    * `FileAlreadyExistsException`. A process that is killed leaves a folder `.mediawiki4s-*` beside
    * `file`, which is safe to delete, and at worst no index.
    *
    * A file that is packed otherwise, such as the published one or one that `zstd` packed, or that
    * is cut in a block, is [[DumpError.Damaged]]; one whose name has no day, an
    * `IllegalArgumentException`. One that ends after a block, before the end of the dump, gives an
    * index that says so ([[About.isWhole]]).
    *
    * It takes the memory that [[make]] does, and beside the file room for a new index and the
    * titles once more.
    *
    * [[About.blockSize]] is found by the lengths of the blocks: the power of two that fits them, or
    * when none does, some bytes more than it was.
    *
    * @param merged
    *   as for [[make]], and so are `threads` and `told`
    */
  def index(
      file: Path,
      merged: Option[TableReader],
      threads: Int,
      told: Progress => Unit
  ): About = index(file, merged, threads, told, NameHash.of, heap)

  private[wikidata] def index(
      file: Path,
      merged: Option[TableReader],
      threads: Int,
      told: Progress => Unit,
      hash: String => Long,
      heap: Long
  ): About =
    merged.foreach(ItemExtract.requireWikidata)
    val dump = ItemDump(file)
    dump.requireFile()
    val size = Files.size(file)
    Using.resource(IndexedDumpWriter.ofOld(file)): writer =>
      written(writer, dump.date, merged, threads, told, heap): () =>
        val blockSize = BlockSize()
        val isWhole = dump.blocks(threads, hash)(
          block =>
            writer.add(block)
            blockSize.add(block.length, block.lastLine)
          ,
          read => told(Progress.Reading(read, size, writer.entities))
        )
        isWhole -> blockSize.found

  /** The most memory that this program may take. */
  private def heap: Long = Runtime.getRuntime.maxMemory

  /** Gives `writer` what the tables tell, after `read` has given it the blocks, and tells whether
    * the dump is whole and the size of its blocks.
    */
  private def written(
      writer: IndexedDumpWriter,
      date: LocalDate,
      merged: Option[TableReader],
      threads: Int,
      told: Progress => Unit,
      heap: Long
  )(read: () => (Boolean, Int)): About =
    val tables = merged.map(MergedEntities.ofWikidata(_, threads))
    tables.foreach: found =>
      told(Progress.Merged(found.pairs.size))
      val least = BlockNumbers.leastHeap(found.others)
      if heap < least then
        throw IllegalStateException(
          s"${heap >> MebiBits} MiB of memory are too few for the numbers of Wikidata's entities: " +
            s"give at least ${(least >> MebiBits) + 1} (-Xmx)"
        )
    val (isWhole, blockSize) = read()
    told(Progress.Indexing)
    writer.finish(
      IndexedDumpWriter.Told(
        date,
        blockSize,
        isWhole,
        merged.isDefined,
        tables.fold(EntityPairs.Empty)(_.pairs),
        tables.fold(LastNumbers.None)(_.last),
        // Of a part nothing that it lacks says anything
        if isWhole then tables.fold(Array.empty[Int])(_.others.without(writer.numbers))
        else Array.empty[Int]
      )
    )

  /** The dump `file` that [[make]] packed, with its index beside it. A file of either that is not
    * there is [[DumpError.NoFile]]; an index that is damaged, of another file or of another version
    * of this library that writes it otherwise, [[DumpError.Damaged]]. [[index]] makes a new one.
    */
  def open(file: Path, settings: Settings = Settings()): IndexedDump =
    open(file, settings, NameHash.of)

  private[wikidata] def open(
      file: Path,
      settings: Settings,
      hash: String => Long
  ): IndexedDump =
    open(file, settings, hash, () => RandomAccessFile(file.toFile, "r"))

  private[wikidata] def open(
      file: Path,
      settings: Settings,
      hash: String => Long,
      opened: () => RandomAccessFile
  ): IndexedDump =
    if settings.threads < 1 then
      throw IllegalArgumentException(s"${settings.threads} threads: at least one has to unpack")
    val index = DumpIndex.open(file)
    IndexedDump(index, DumpBlocks(file, index.startOf, opened), settings, hash)

  private val ThreadName = "dump-blocks-"

  private val MebiBits = 20

  /** How many unpacked blocks wait for each thread. */
  private val HeldPerThread = 2L

  /** How many blocks are read before what was in them is given to others that wait for it. */
  private val BlocksTogether = 64
