package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.{CREATE_NEW, WRITE}
import java.nio.file.{FileAlreadyExistsException, Files, Path}
import java.time.LocalDate
import java.util.UUID

import scala.collection.mutable.ArrayBuilder
import scala.util.{Try, Using}

import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, FolderFiles}
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.Summary

/** Makes the store `folder`, which must not be there yet: beside it, in a folder
  * `.mediawiki4s-*.part`, which gets its name when all is written and is removed when it is not.
  * Many threads may [[add]] at once; each packs what it adds itself.
  *
  * @param wikis
  *   those whose pages are found, as Wikidata calls them, `ukwiki`
  * @param languages
  *   those whose names stand apart
  * @param hash
  *   by which names are looked up
  * @param guarded
  *   what is written to the file of the entities goes through
  */
private[wikidata] final class ItemStoreWriter(
    folder: Path,
    dump: LocalDate,
    wikis: Vector[String],
    languages: Vector[String],
    hash: String => Long,
    guarded: OutputStream => OutputStream
) extends AutoCloseable:

  import ItemStoreWriter.*

  def this(
      folder: Path,
      dump: LocalDate,
      wikis: Vector[String],
      languages: Vector[String],
      hash: String => Long
  ) = this(folder, dump, wikis, languages, hash, identity)

  def this(folder: Path, dump: LocalDate, wikis: Vector[String], languages: Vector[String]) =
    this(folder, dump, wikis, languages, NameHash.of)

  private val target = folder.toAbsolutePath
  refuseIfThere()

  private val partial =
    Files.createDirectories(target.getParent)
    // With the rights of any new folder: that of createTempDirectory is its owner's alone
    Files.createDirectory(target.resolveSibling(s"$PartialPrefix${UUID.randomUUID}"))

  private val file = partial.resolve(ItemStore.ItemsName)
  private val out = guarded(Files.newOutputStream(file, WRITE, CREATE_NEW))

  private val taken = EntityNumbers()

  // What the records that are written tell, all under the lock of this writer.
  private val codes = ArrayBuilder.ofInt()
  private val places = ArrayBuilder.ofLong()
  private val titles = wikis.map(_ => FoundNames())
  private val labels = FoundNames()
  private var end = 0L // scalafix:ok DisableSyntax.var

  /** How many entities are written. */
  def count: Int = synchronized(codes.length)

  /** Adds the entity `id`, whose JSON is `json`; the second one of an id is passed over. */
  def add(id: EntityId, json: Array[Byte]): Unit =
    val code = EntityCode.of(id)
    if taken.add(code) then
      val names = Try(EntityNames.read(json))
        .getOrElse(throw DumpError.Damaged(s"${id.value} is no entity in JSON"))
      val summary = Summary(
        names.labels.filter((language, _) => languages.contains(language)),
        names.descriptions.filter((language, _) => languages.contains(language)),
        names.pages.filter((site, _) => wikis.contains(site)),
        None,
        isThere = true
      )
      val record = ItemsFile.record(code, summary, json)
      val pages = wikis.map(site => summary.pages.get(site).map(hash))
      val called =
        if id.isProperty then
          names.labels.toVector.map((language, label) => hash(NameHash.labelled(language, label)))
        else Vector.empty
      synchronized:
        FolderFiles.naming(file)(out.write(record))
        codes += code
        places += end
        end += record.length
        for case (all, Some(title)) <- titles.zip(pages) do all.add(title, code)
        called.foreach(labels.add(_, code))

  /** How many entities with a page on each of the wikis are written, in their order. */
  def linked: Vector[Int] = synchronized(titles.map(_.size))

  /** Ends the store, which is then at its place. */
  def finish(told: Told): ItemStore.About = synchronized:
    FolderFiles.naming(file):
      out.flush()
      out.close()
      // On the disk before the folder gets its name, as the index is
      Using.resource(FileChannel.open(file, WRITE))(_.force(true))
    val all = codes.result()
    val about = ItemStore.About(
      dump,
      wikis,
      languages,
      told.entities,
      all.length,
      told.unsettled.length,
      told.isWhole,
      told.knowsMerged
    )
    val index = ItemIndex(
      about,
      end,
      EntityPlaces.of(all, places.result()),
      told.numbers,
      told.merged,
      told.last,
      told.unsettled,
      titles.map(_.sorted),
      labels.sorted
    )
    val indexFile = partial.resolve(ItemStore.IndexName)
    FolderFiles.naming(indexFile)(index.write(indexFile))
    refuseIfThere()
    Files.move(partial, target, ATOMIC_MOVE): Unit
    about

  /** Removes what was written, unless the store is finished. */
  def close(): Unit =
    try out.close()
    finally
      for name <- Vector(ItemStore.ItemsName, ItemStore.IndexName) do
        Files.deleteIfExists(partial.resolve(name)): Unit
      Files.deleteIfExists(partial): Unit

  private def refuseIfThere(): Unit =
    if Files.exists(target) then throw FileAlreadyExistsException(target.toString)

private[wikidata] object ItemStoreWriter:

  private val PartialPrefix = ".mediawiki4s-"

  /** What the dump and the tables told, known only at the end.
    *
    * @param entities
    *   how many the dump has
    * @param numbers
    *   which
    * @param last
    *   the highest numbers in Wikidata's tables
    * @param unsettled
    *   the codes, sorted, of those that the dump lacks though an older table has them as entities
    *   of their own
    */
  final case class Told(
      entities: Long,
      isWhole: Boolean,
      knowsMerged: Boolean,
      numbers: EntityNumbers,
      merged: EntityPairs,
      last: LastNumbers,
      unsettled: Array[Int]
  )

/** The names of an entity in every language and its pages, as its JSON has them. */
private[wikidata] final case class EntityNames(
    labels: Map[String, String],
    descriptions: Map[String, String],
    pages: Map[String, String]
)

private[wikidata] object EntityNames:

  /** Fails when `json` is no object. */
  def read(json: Array[Byte]): EntityNames =
    // Of bytes ujson would refuse, or drop, half of a character that takes two
    of(ujson.read(String(json, UTF_8)).obj.get)

  private val Labels = "labels"
  private val Descriptions = "descriptions"
  val Pages: String = "sitelinks"

  /** Those of the entity whose JSON has `field` for each name of a field. */
  def of(field: String => Option[ujson.Value]): EntityNames =
    EntityNames(
      texts(field(Labels), "value"),
      texts(field(Descriptions), "value"),
      pages(field(Pages))
    )

  /** The titles by their wikis that the field [[Pages]] has. */
  def pages(field: Option[ujson.Value]): Map[String, String] = texts(field, "title")

  /** What `name` is in each part of a field. An empty object may be written as a list. */
  private def texts(field: Option[ujson.Value], name: String): Map[String, String] =
    (for
      all <- field.flatMap(_.objOpt).toVector
      (key, value) <- all
      text <- value.objOpt.flatMap(_.get(name)).flatMap(_.strOpt)
    yield key -> text).toMap
