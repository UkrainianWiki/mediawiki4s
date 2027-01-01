package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.{FileAlreadyExistsException, Files, Path}
import java.time.LocalDate

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.dumps.Interruptible
import ua.org.wikimedia.mediawiki4s.item.TimeValue

import ItemLinks.{About, DateCounts, LeftOut}

/** The links and the pages of the items in a part of a dump, in the order of its lines. */
private[wikidata] final class LinksOfPart extends LineFound:

  private val codes = mutable.LinkedHashSet.empty[Int]
  private val keys = mutable.ArrayBuilder.ofLong()
  private val pairs = mutable.ArrayBuilder.ofLong()
  private val sites = mutable.LinkedHashMap.empty[String, Int]
  // scalafix:off DisableSyntax.var
  private var left = LeftOut()
  private var item = 0
  // scalafix:on DisableSyntax.var

  /** Adds what `line` has, unless the part has had its entity already. */
  def add(line: ItemLine): LinksOfPart =
    val code = EntityCode.of(line.id)
    if codes.add(code) && !line.id.isProperty then
      item = code
      left = left.and(LineLinks.of(line, this))
      LineLinks.sites(line): site =>
        keys += -1L - sites.getOrElseUpdate(LinksOfPart.named(site), sites.size)
        pairs += ItemPairs.of(code, 0)
    this

  /** Keeps a link of the item whose line is being added, as the two after it keep its dates. */
  def link(property: Int, value: Int, isBest: Boolean): Unit =
    keys += LinksOfPart.keyOf(property, isBest)
    pairs += ItemPairs.of(item, value)

  def date(property: Int, value: TimeValue, isBest: Boolean, isUncertain: Boolean): Unit = ()

  def datesLeftOut(property: Int, counts: DateCounts): Unit = ()

  /** Its different entities. */
  def entities: Iterator[Int] = codes.iterator

  /** The statements that are no links; also those of an entity that an earlier part has. */
  def leftOut: LeftOut = left

  /** What each wiki is called, by the number that [[foreach]] gives it. */
  def siteNames: Vector[String] = sites.keysIterator.toVector

  /** Gives `use` the key and the pair of each link, and of each page: the key of a page is below 0,
    * -1 for the first of [[siteNames]], and its pair has the value 0.
    */
  def foreach(use: (Long, Long) => Unit): Unit =
    val of = keys.result()
    val all = pairs.result()
    of.indices.foreach(at => use(of(at), all(at)))

private[wikidata] object LinksOfPart:

  /** The key of the links of a property, those of the best rank first. */
  def keyOf(property: Int, isBest: Boolean): Long =
    property * KeysOfProperty + (if isBest then 0 else 1)

  /** The property whose links have this key, which is not below 0. */
  def propertyOf(key: Long): Int = (key / KeysOfProperty).toInt

  private val KeysOfProperty = 2L

  val NoWiki: String = "a page on a wiki whose name is none"

  /** `site`, which files are named by. */
  private def named(site: String): String =
    if site.nonEmpty && site.forall(NameLetters.contains(_)) then site
    else throw DamagedLine(NoWiki)

  private val NameLetters = (('a' to 'z') ++ ('0' to '9') ++ "_-").toSet

/** Makes the folder `target` of [[ItemLinks]] from the parts of a dump in their order. All is in a
  * folder of its own until [[finish]]; [[close]] removes what has no place then. One thread uses
  * it.
  *
  * @param together
  *   how many links are sorted in memory at a time
  */
private[wikidata] final class ItemLinksWriter(target: Path, together: Int) extends AutoCloseable:

  import ItemLinksWriter.*

  private val folder = target.toAbsolutePath
  refuseIfThere()

  private val partial = PartialFolder(folder)
  private val made = partial.path.resolve(FolderName)
  private val runs = SortedRuns(partial.path, together)
  private val numbers = EntityNumbers()
  private val sites = mutable.LinkedHashMap.empty[String, Int]

  // scalafix:off DisableSyntax.var
  private var entityCount = 0L
  private var linkCount = 0L
  private var left = LeftOut()
  // scalafix:on DisableSyntax.var

  def entities: Long = entityCount
  def links: Long = linkCount

  def add(part: LinksOfPart): Unit = Interruptible:
    val (added, before) = part.entities.toVector.partition(numbers.add)
    entityCount += added.size
    left = left.and(part.leftOut)
    val passed = before.toSet
    val siteKeys = part.siteNames.map(name => -1L - sites.getOrElseUpdate(name, sites.size))
    part.foreach: (key, pair) =>
      if passed.isEmpty || !passed(ItemPairs.item(pair)) then
        if key < 0 then runs.add(siteKeys((-1 - key).toInt), pair)
        else
          linkCount += 1
          runs.add(key, pair)

  /** Writes the files, and gives the folder its place. */
  def finish(date: LocalDate, isWhole: Boolean): About = Interruptible:
    runs.end()
    Files.createDirectory(made): Unit
    val keys = runs.keys.toSet
    val properties = keys.filter(_ >= 0).map(LinksOfPart.propertyOf).toVector.sorted.map(writeLinks)
    val names = sites.toVector.filter((_, number) => keys(-1L - number)).sorted
    val pages = names.map(writeSite)
    val about = About(
      date,
      entityCount,
      properties.map(_.best).sum,
      properties.map(_.others).sum,
      left,
      isWhole
    )
    LinksHead(about, properties, pages).write(made.resolve(LinksHead.Name))
    refuseIfThere()
    Files.move(made, folder, ATOMIC_MOVE): Unit
    about

  private def writeLinks(property: Int): LinksHead.Links =
    val file = made.resolve(LinksHead.nameOf(property))
    val (best, othersFrom, others, checksum) = IndexHead.writing(file): out =>
      val writer = PairWriter(out, BlockFrame.UsualLevel)
      val best = writeAll(writer, LinksOfPart.keyOf(property, isBest = true))
      val from = writer.length
      val others = writeAll(writer, LinksOfPart.keyOf(property, isBest = false))
      (best, from, others, out.checksum())
    LinksHead.Links(property, best, others, othersFrom, partOf(file, checksum))

  private def writeSite(name: String, number: Int): LinksHead.Site =
    val file = made.resolve(LinksHead.nameOf(name))
    val (items, checksum) = IndexHead.writing(file): out =>
      writeAll(PairWriter(out, BlockFrame.UsualLevel), -1L - number) -> out.checksum()
    LinksHead.Site(name, items.toInt, partOf(file, checksum))

  /** Writes all pairs of `key`, and tells how many they are. */
  private def writeAll(writer: PairWriter, key: Long): Long =
    var count = 0L // scalafix:ok DisableSyntax.var
    runs.merged(key): pair =>
      writer.add(pair)
      count += 1
    writer.end()
    count

  private def partOf(file: Path, checksum: Long): IndexHead.Part =
    IndexHead.Part(file.getFileName.toString, Files.size(file), checksum)

  private def refuseIfThere(): Unit =
    if Files.exists(folder, NOFOLLOW_LINKS) then throw FileAlreadyExistsException(folder.toString)

  def close(): Unit =
    try runs.close()
    finally partial.close()

private object ItemLinksWriter:
  private val FolderName = "links"
