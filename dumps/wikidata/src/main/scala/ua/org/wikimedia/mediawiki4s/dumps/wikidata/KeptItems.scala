package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.util.LinkedHashMap as JLinkedHashMap
import java.util.concurrent.{CancellationException, CompletableFuture}

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.item.Summary

/** An entity that was read, whose names are parsed once for all who wait for it. */
private[wikidata] final class ReadEntity(val line: ItemLine):
  lazy val names: EntityNames = line.names

/** Which names and pages of an entity are wanted: those in some languages, and on some wikis;
  * `None` for all of them.
  */
private[wikidata] final case class Wanted(
    languages: Option[Set[String]],
    sites: Option[Set[String]]
):

  import Wanted.*

  def covers(other: Wanted): Boolean =
    has(languages, other.languages) && has(sites, other.sites)

  def and(other: Wanted): Wanted =
    Wanted(both(languages, other.languages), both(sites, other.sites))

  /** What is wanted of `names`. */
  def of(names: EntityNames): Summary = Summary(
    only(names.labels, languages),
    only(names.descriptions, languages),
    only(names.pages, sites),
    None,
    isThere = true
  )

private[wikidata] object Wanted:

  def of(languages: Set[String], sites: Set[String]): Wanted = Wanted(Some(languages), Some(sites))

  private def has(mine: Option[Set[String]], others: Option[Set[String]]): Boolean =
    mine.forall(all => others.exists(_.subsetOf(all)))

  private def both(
      one: Option[Set[String]],
      other: Option[Set[String]]
  ): Option[Set[String]] =
    for
      some <- one
      more <- other
    yield some ++ more

  private def only(texts: Map[String, String], keys: Option[Set[String]]): Map[String, String] =
    keys.fold(texts)(some => texts.view.filterKeys(some).toMap)

/** Entities of a dump that stay in memory after they were read: names apart from whole ones, the
  * least lately asked for making room. What several threads ask for at once is read by the first of
  * them, for whom the others wait; if it fails they read themselves.
  *
  * @param namesRoom
  *   how many bytes the names may take, about, and `itemsRoom` the whole ones
  * @param read
  *   reads the entities of some codes, each once, in any order, and gives each as soon as it is
  *   there, on the thread that asks
  */
private[wikidata] final class KeptItems(
    namesRoom: Long,
    itemsRoom: Long,
    read: (Vector[Int], (Int, ReadEntity) => Unit) => Unit
):

  import KeptItems.*

  // All three under the lock of this
  private val names = Kept[KeptNames](namesRoom)
  private val items = Kept[ItemLine](itemsRoom)
  private val coming = mutable.Map.empty[Int, CompletableFuture[ReadEntity]]

  /** The entities `codes` whole, which the dump must have. */
  def whole(codes: Vector[Int]): Map[Int, ItemLine] =
    val found = mutable.Map.empty[Int, ItemLine]
    ask(codes)(
      items.get(_).map(ReadEntity(_)),
      (code, entity) => found(code) = entity.line,
      (code, entity) => items.put(code, entity.line, sizeOf(entity.line))
    )
    found.toMap

  /** What is `wanted` of the names of `codes`, and maybe more.
    *
    * @param keepsWhole
    *   whether those that are read stay whole too, as they are likely to be asked for next
    */
  def summaries(codes: Vector[Int], wanted: Wanted, keepsWhole: Boolean): Map[Int, Summary] =
    val kept = synchronized(codes.flatMap(code => ready(code, wanted).map(code -> _))).toMap
    val found = mutable.Map.from(kept)
    ask(codes.filterNot(kept.contains))(
      items.get(_).map(ReadEntity(_)),
      (code, entity) => found(code) = wanted.of(entity.names),
      (code, entity) =>
        keepNames(code, entity, wanted)
        if keepsWhole then items.put(code, entity.line, sizeOf(entity.line))
    )
    found.toMap

  /** Reads what is not kept of `codes`: what is `wanted` of their names, and the whole ones while
    * there is room for them.
    */
  def warm(codes: Vector[Int], wanted: Wanted): Unit =
    val left = synchronized(codes.filter(ready(_, wanted).isEmpty))
    ask(left)(
      items.get(_).map(ReadEntity(_)),
      (_, entity) => entity.names: Unit,
      (code, entity) =>
        keepNames(code, entity, wanted)
        items.putIfRoom(code, entity.line, sizeOf(entity.line))
    )

  /** The kept names of `code`, when they have all that is `wanted`. */
  private def ready(code: Int, wanted: Wanted): Option[Summary] =
    names.get(code).filter(_.has.covers(wanted)).map(_.summary)

  /** Those that were kept of it before stay. */
  private def keepNames(code: Int, entity: ReadEntity, wanted: Wanted): Unit =
    val all = names.get(code).fold(wanted)(_.has.and(wanted))
    val summary = all.of(entity.names)
    names.put(code, KeptNames(summary, all), sizeOf(summary))

  /** Gives `use` the entity of each of `codes`, on this thread: the one that `kept` has, or one
    * that is read by this thread or by another. `kept` and `keep` run under the lock, `keep` after
    * `use` and before anybody else can ask for the entity again.
    */
  @tailrec
  private def ask(codes: Vector[Int])(
      kept: Int => Option[ReadEntity],
      use: (Int, ReadEntity) => Unit,
      keep: (Int, ReadEntity) => Unit
  ): Unit =
    val asked = synchronized(codes.distinct.map(code => code -> sourceOf(code, kept)))
    val own = asked.collect { case (code, Source.Own(future)) => code -> future }.toMap
    try
      if own.nonEmpty then
        read(
          own.keys.toVector,
          (code, entity) =>
            use(code, entity)
            synchronized:
              keep(code, entity)
              coming.remove(code): Unit
            own(code).complete(entity): Unit
        )
    finally
      // Of those that were not read
      synchronized(own.foreach((code, future) => if !future.isDone then coming.remove(code): Unit))
      own.values.foreach(_.cancel(false))
    val failed = asked.flatMap:
      case (code, Source.Ready(entity))  => handed(code, entity, use, keep)
      case (code, Source.Others(future)) =>
        try handed(code, future.get, use, keep)
        catch case _: CancellationException => Some(code)
      case _ => None
    if failed.nonEmpty then ask(failed)(kept, use, keep)

  private def handed(
      code: Int,
      entity: ReadEntity,
      use: (Int, ReadEntity) => Unit,
      keep: (Int, ReadEntity) => Unit
  ): Option[Int] =
    use(code, entity)
    synchronized(keep(code, entity))
    None

  private def sourceOf(code: Int, kept: Int => Option[ReadEntity]): Source =
    kept(code)
      .map(Source.Ready(_))
      .orElse(coming.get(code).map(Source.Others(_)))
      .getOrElse:
        val future = CompletableFuture[ReadEntity]()
        coming(code) = future
        Source.Own(future)

private[wikidata] object KeptItems:

  /** Where the entity comes from that somebody asks for. */
  private enum Source:
    case Ready(entity: ReadEntity)
    case Others(future: CompletableFuture[ReadEntity])
    case Own(future: CompletableFuture[ReadEntity])

  private final case class KeptNames(summary: Summary, has: Wanted)

  // About what a JVM takes for them, beside the texts themselves
  private val PerEntity = 200L
  private val PerText = 120L

  private def sizeOf(line: ItemLine): Long = PerEntity + line.length

  private def sizeOf(summary: Summary): Long =
    PerEntity + Vector(summary.labels, summary.descriptions, summary.pages)
      .map(_.valuesIterator.map(text => PerText + text.length * Character.BYTES).sum)
      .sum

  /** Values with their sizes, together at most `room`; the least lately asked for go first. */
  private final class Kept[A](room: Long):

    private final case class Sized(value: A, size: Long)

    private val all = JLinkedHashMap[Int, Sized](0, LoadFactor, true)
    private var taken = 0L // scalafix:ok DisableSyntax.var

    def get(code: Int): Option[A] = Option(all.get(code)).map(_.value)

    def put(code: Int, value: A, size: Long): Unit =
      Option(all.remove(code)).foreach(before => taken -= before.size)
      if size <= room then
        all.put(code, Sized(value, size)): Unit
        taken += size
        val oldest = all.values.iterator
        while taken > room do
          taken -= oldest.next().size
          oldest.remove()

    def putIfRoom(code: Int, value: A, size: Long): Unit =
      if !all.containsKey(code) && taken + size <= room then put(code, value, size)

  private val LoadFactor = 0.75f
