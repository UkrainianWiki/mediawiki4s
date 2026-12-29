package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.file.{Files, Path}

import scala.collection.mutable.ArrayBuilder
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.tables.{PageTable, RedirectTable, WbcEntityUsageTable}
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpError, DumpRun, TableReader}
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, TitleText}

/** Takes from Wikidata's dump, in one pass, what some wikis use: the entities that their tables
  * `wbc_entity_usage` name, and what those that were merged lead to; the items with a page there;
  * and every property. Each is kept whole.
  *
  * @param wikis
  *   the tables of each wiki
  * @param names
  *   what Wikidata calls each of them, `ukwiki`, in the same order. At least one, no two the same
  *   and as many as `wikis`, else it is an `IllegalArgumentException`, as it is when a [[DumpRun]]
  *   among `wikis` is of a wiki with another name. Other tables do not tell whose they are.
  * @param merged
  *   Wikidata's own tables `page` and `redirect`, which tell what the dump leaves out: the merged
  *   entities. They may be older than the dump, whose word then goes before theirs. Without them
  *   the store cannot tell an entity that was merged from one that is not there, and leaves out
  *   both. A [[DumpRun]] of another wiki is an `IllegalArgumentException`.
  */
final class ItemExtract(
    dump: ItemDump,
    wikis: Vector[TableReader],
    names: Vector[String],
    merged: Option[TableReader]
):

  import ItemExtract.*

  if names.isEmpty || names.distinct.size != wikis.size || names.size != wikis.size then
    throw IllegalArgumentException(
      s"${wikis.size} wikis with the names ${names.mkString(", ")}: each needs one of its own"
    )
  for (wiki, name) <- wikis.zip(names) ++ merged.map(_ -> Wikidata) do requireOf(wiki, name)

  /** Makes the store `folder`, which must not be there yet, and gives what [[ItemStore.about]] of
    * it is. When it fails or is interrupted, nothing is left of it; a process that is killed leaves
    * a folder `.mediawiki4s-*` beside it, which is safe to delete.
    *
    * The dump's file is looked for before anything is read. Tables in `merged` that have no item
    * and no property are not Wikidata's: an `IllegalArgumentException`, before the dump is read.
    *
    * All that is told in [[ItemStore]] to be in memory is there while the store is made, and more:
    * for the usage of Ukrainian Wikipedia, Wikidata's 5 million merged entities and seven threads
    * `-Xmx4g` was enough.
    *
    * A dump that is cut short, such as one that is still being downloaded, gives a store of what is
    * whole of it, which says so.
    *
    * @param languages
    *   those whose names stand apart, so that a page that asks for the name of an item need not
    *   read all of it: the wiki's own and those that it falls back to
    * @param threads
    *   how many unpack, choose and pack
    * @param told
    *   is given how far it is, on the caller's thread
    */
  def write(
      folder: Path,
      languages: Vector[String],
      threads: Int,
      told: Progress => Unit
  ): ItemStore.About =
    dump.requireFile()
    Using.resource(ItemStoreWriter(folder, dump.date, names, languages)): writer =>
      val used = EntityNumbers()
      for (wiki, name) <- wikis.zip(names) do
        told(Progress.Used(name, readUsed(wiki, threads, used)))
      val tables = merged.map(MergedEntities.read(_, threads))
      if tables.exists(_.last.isNone) then
        throw IllegalArgumentException("the tables of the merged entities have no entity at all")
      tables.foreach(found => told(Progress.Merged(found.pairs.size)))
      val wanted = withTargets(used, tables.fold(EntityPairs.Empty)(_.pairs))

      val numbers = EntityNumbers()
      val progress = Reading(writer, told)
      val read = dump.read(threads, progress.seen(_))(0L)(
        (count, line) =>
          val code = EntityCode.of(line.id)
          if line.id.isProperty || wanted.contains(code) || names.exists(line.hasPageOn) then
            add(writer, line)
          if numbers.add(code) then count + 1 else count
        ,
        _ + _
      )
      progress.tell()
      val linked = writer.linked
      val about = writer.finish(
        ItemStoreWriter.Told(
          read.value,
          read.isWhole,
          merged.isDefined,
          numbers,
          tables.fold(EntityPairs.Empty)(_.pairs),
          tables.fold(LastNumbers.None)(_.last),
          // Of a part nothing that it lacks says anything
          if read.isWhole then tables.fold(Array.empty[Int])(_.others.without(numbers))
          else Array.empty[Int]
        )
      )
      for (name, items) <- names.zip(linked) do told(Progress.Linked(name, items))
      told(lacking(used, numbers, tables))
      about

  /** Adds `line` to the store; what is no JSON is told with the name of the dump. */
  private def add(writer: ItemStoreWriter, line: ItemLine): Unit =
    try writer.add(line.id, line.json)
    catch case DumpError.Damaged(what) => throw dump.damaged(what)

  /** Adds what `wiki` uses to `used`, and gives how many different ones that is. */
  private def readUsed(wiki: TableReader, threads: Int, used: EntityNumbers): Int =
    val own = EntityNumbers()
    wiki.fold(WbcEntityUsageTable, threads)(WbcEntityUsageTable.entityId)(0)(
      (count, row) =>
        // One of a lexeme is none
        val code = EntityId.parse(row.entityId).map(EntityCode.of)
        code.foreach(used.add(_): Unit)
        if code.exists(own.add) then count + 1 else count
      ,
      _ + _
    )

  /** `used` and what the merged ones among them lead to. */
  private def withTargets(used: EntityNumbers, merged: EntityPairs): EntityNumbers =
    val all = EntityNumbers()
    used.without(all).foreach(all.add(_): Unit)
    merged.foreach((from, to) => if used.contains(from) then all.add(to): Unit)
    all

  /** Which of `used` neither the dump has nor the tables as merged. */
  private def lacking(
      used: EntityNumbers,
      numbers: EntityNumbers,
      tables: Option[MergedEntities]
  ): Progress.Lacking =
    val codes = used.without(numbers).filter(code => tables.flatMap(_.pairs.get(code)).isEmpty)
    Progress.Lacking(codes.length, codes.count(code => tables.exists(!_.last.reach(code))))

  /** Tells how far the reading of the dump is, now and then. The caller's thread alone uses it. */
  private final class Reading(writer: ItemStoreWriter, told: Progress => Unit):
    private val size = Files.size(dump.file)
    // scalafix:off DisableSyntax.var
    private var bytes = 0L
    private var next = Step
    // scalafix:on DisableSyntax.var

    def seen(more: Int): Unit =
      bytes += more
      if bytes >= next then
        next = bytes + Step
        tell()

    def tell(): Unit = told(Progress.Reading(bytes, size, writer.count))

object ItemExtract:

  /** How far a store is. */
  enum Progress:

    /** The wiki `name` uses so many items and properties. */
    case Used(name: String, entities: Int)

    /** Wikidata's tables have so many merged entities. */
    case Merged(entities: Int)

    /** So much of the dump's file, which has `size` bytes, was read, and so many entities taken. It
      * is told now and then, and at the end.
      */
    case Reading(bytes: Long, size: Long, kept: Int)

    /** The store is there, and has so many items with a page on the wiki `name`. None of a whole
      * dump is a sign that Wikidata calls the wiki otherwise.
      */
    case Linked(name: String, items: Int)

    /** The wikis use so many entities that neither the dump has nor Wikidata's tables as merged; of
      * a part of a dump these are also those in the rest of it. `newer` of them have a number above
      * all in the tables, so that they were made later.
      */
    case Lacking(entities: Int, newer: Int)

  /** How many bytes of the dump are read before it is told again. */
  private val Step = 1L << 28

  private val Wikidata = "wikidatawiki"

  /** Fails when `tables` say that they are of another wiki than the one with this name. */
  private def requireOf(tables: TableReader, name: String): Unit = tables match
    case run: DumpRun if DatabaseDumps.database(run.wiki) != name =>
      throw IllegalArgumentException(s"the tables of ${run.wiki} are not those of $name")
    case _ => ()

/** What Wikidata's own tables tell of its entities.
  *
  * @param pairs
  *   the merged ones, and into what
  * @param others
  *   all the others, also those that redirect without a row that tells where
  */
private[wikidata] final case class MergedEntities(pairs: EntityPairs, others: EntityNumbers):

  /** The highest numbers of all of them. */
  val last: LastNumbers = others.last.max(pairs.last)

private[wikidata] object MergedEntities:

  /** The namespace of the properties on Wikidata; the items are in the main one. */
  private val Property = Namespace(120)

  def read(tables: TableReader, threads: Int): MergedEntities =
    val targets = readTargets(tables)
    val others = EntityNumbers()
    val pages =
      PageTable.id ++ PageTable.namespace ++ PageTable.title ++ PageTable.isRedirect
    val pairs = tables.fold(PageTable, threads)(pages)(Vector.empty[Long])(
      (found, page) =>
        codeOf(page.namespace, page.title).fold(found): code =>
          val to = if page.isRedirect then targets.get(page.id.value).headOption else None
          if to.isEmpty then others.add(code): Unit
          found ++ to.map(EntityPairs.packed(code, _))
      ,
      _ ++ _
    )
    MergedEntities(EntityPairs.ofPacked(pairs.toArray), others)

  /** The entity that each page redirects to, by the page's id. */
  private def readTargets(tables: TableReader): KeyedCodes =
    val pages = ArrayBuilder.ofLong()
    val codes = ArrayBuilder.ofInt()
    val fields = RedirectTable.from ++ RedirectTable.namespace ++ RedirectTable.title
    val _ = tables.foreach(RedirectTable)(fields): row =>
      codeOf(row.namespace, row.title).foreach: code =>
        pages += row.from.value
        codes += code
    KeyedCodes.of(pages.result(), codes.result())

  /** The entity whose page has this title. */
  private def codeOf(namespace: Namespace, title: TitleText): Option[Int] =
    if namespace != Namespace.Main && namespace != Property then None
    else
      EntityId
        .parse(title.value)
        .filter(_.isProperty == (namespace == Property))
        .map(EntityCode.of)
