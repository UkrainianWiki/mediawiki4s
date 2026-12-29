package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, FolderFiles}
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, EntitySource, Summary}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Items and properties of Wikidata kept on this computer, which [[ItemExtract]] took from a dump
  * for some wikis. [[of]] gives them to the pages of one. Any number of threads may ask it at once;
  * what is asked is read from the disk each time, while the list of what is where stays in memory.
  *
  * A read of a file that was damaged is [[DumpError.Damaged]] and names it. After [[close]] a read
  * is an `IllegalStateException`.
  */
final class ItemStore private (index: ItemIndex, items: ItemsFile, hash: String => Long)
    extends AutoCloseable:

  import ItemStore.About

  /** What the store was made of. */
  def about: About = index.about

  /** The entities for the pages of the wiki that Wikidata calls `site` (`ukwiki`); one that the
    * store was not made for is an `IllegalArgumentException`.
    *
    * An entity that Wikidata does not have is `Missing`; one that it has and the store has not is
    * left out of every answer, and so is one of which the store cannot know which of the two it is:
    * see [[About]], and one with a number above all that Wikidata's tables had, which may be newer.
    */
  def of(site: String): EntitySource =
    if !about.wikis.contains(site) then
      throw IllegalArgumentException(
        s"the store is not for $site, but for ${about.wikis.mkString(", ")}"
      )
    OfWiki(site)

  def close(): Unit = items.close()

  /** What `use` makes of the JSON of `id`, `None` when the store has it not. */
  private[wikidata] def reading[A](id: EntityId)(use: Array[Byte] => A): Option[A] =
    val code = EntityCode.of(id)
    index.place(code).map(place => use(items.json(place, code)))

  private def answer(id: EntityId): Option[EntityAnswer] =
    val code = EntityCode.of(id)
    reading(id)(json => EntityAnswer.Found(String(json, UTF_8)))
      .orElse(index.mergedInto(code).map(to => EntityAnswer.Redirect(EntityCode.id(to))))
      .orElse(Option.when(index.isMissing(code))(EntityAnswer.Missing))

  private def summary(id: EntityId): Option[Summary] =
    val code = EntityCode.of(id)
    itsOwn(code).orElse:
      for
        to <- index.mergedInto(code)
        // One that was merged itself does not count as there
        summary <- itsOwn(to).orElse(index.mergedInto(to).map(_ => Summary.Missing))
      yield summary.copy(mergedInto = Some(EntityCode.id(to)))

  /** The summary of `code`, when it is not merged. */
  private def itsOwn(code: Int): Option[Summary] =
    index
      .place(code)
      .map(items.summary(_, code))
      .orElse(Option.when(index.isMissing(code))(Summary.Missing))

  /** The item whose page on `site` is `title`; the inner `None` when no item has it, the outer when
    * the store cannot tell.
    */
  private def itemWith(site: String, title: String): Option[Option[EntityId]] =
    known:
      for
        titles <- index.titlesOf(site)
        code <- titles
          .get(hash(title))
          .find(code => itsOwn(code).flatMap(_.pages.get(site)).contains(title))
      yield EntityCode.id(code)

  private def property(label: String, language: String): Option[Option[EntityId]] =
    known:
      index.labels
        .get(hash(NameHash.labelled(language, label)))
        .map(EntityCode.id)
        .find(reading(_)(EntityNames.read).flatMap(_.labels.get(language)).contains(label))

  /** That nothing was `found` says something only when the whole dump was read. */
  private def known(found: Option[EntityId]): Option[Option[EntityId]] =
    Option.when(found.isDefined || about.isWhole)(found)

  private final class OfWiki(own: String) extends EntitySource:

    def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] =
      told(titles)(title => itemWith(own, title.value))

    def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] = told(ids)(answer)

    override def summaries(
        ids: Vector[EntityId],
        languages: Vector[String],
        sites: Vector[String]
    ): Map[EntityId, Summary] =
      val areApart =
        languages.forall(about.languages.contains) && sites.forall(about.wikis.contains)
      if areApart then told(ids)(summary) else Map.empty

    override def itemsWith(site: String, titles: Vector[String]): Map[String, Option[EntityId]] =
      if about.wikis.contains(site) then told(titles)(itemWith(site, _)) else Map.empty

    override def properties(
        labels: Vector[String],
        language: String
    ): Map[String, Option[EntityId]] = told(labels)(property(_, language))

    private def told[A, B](asked: Vector[A])(answer: A => Option[B]): Map[A, B] =
      asked.distinct.flatMap(one => answer(one).map(one -> _)).toMap

object ItemStore:

  /** What a store was made of.
    *
    * @param dump
    *   the day of the dump
    * @param wikis
    *   whose items it has, `ukwiki`
    * @param languages
    *   in which names are read without the whole entity
    * @param entities
    *   how many different items and properties the dump has
    * @param kept
    *   how many of them the store has
    * @param unsettled
    *   how many numbers the dump lacks though the table of merged entities, which is older, has
    *   them as entities of their own: they were merged or deleted in between, and the store leaves
    *   them out
    * @param isWhole
    *   whether the dump was read to its end. If not, the store knows of no entity, page or property
    *   that it is missing.
    * @param knowsMerged
    *   whether it was told which entities were merged. If not, one that the dump lacks may be
    *   merged or missing, and is left out.
    */
  final case class About(
      dump: LocalDate,
      wikis: Vector[String],
      languages: Vector[String],
      entities: Long,
      kept: Int,
      unsettled: Int,
      isWhole: Boolean,
      knowsMerged: Boolean
  )

  private[wikidata] val ItemsName = "items.bin"
  private[wikidata] val IndexName = "index.bin"

  private[wikidata] val Broken = "the store is damaged: make it again"

  /** The store in `folder`. A file that is not there is [[DumpError.NoFile]]; one that is damaged,
    * or of another version of this library that keeps them otherwise, [[DumpError.Damaged]].
    */
  def open(folder: Path): ItemStore = open(folder, NameHash.of)

  private[wikidata] def open(folder: Path, hash: String => Long): ItemStore =
    val index = ItemIndex.read(folder.resolve(IndexName))
    val items = folder.resolve(ItemsName)
    FolderFiles.sizeOf(items) match
      case None                                    => throw DumpError.NoFile(items.toString)
      case Some(size) if size != index.itemsLength =>
        throw DumpError.Damaged(s"$items: $Broken")
      case Some(_) => ItemStore(index, ItemsFile(items), hash)
