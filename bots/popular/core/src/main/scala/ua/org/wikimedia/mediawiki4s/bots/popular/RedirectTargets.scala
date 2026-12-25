package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant
import java.util.Arrays

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The redirects of a wiki into its article namespace, each redirect's own id with the title it
  * names, as read at `readAt` from `source`: read whole at `firstReadAt` and brought up to date
  * since with the changes up to `readAt`.
  *
  * Held as arrays: the ids in order, beside each the index of its target in a table of distinct
  * titles, whose UTF-8 bytes lie end to end, so a list of a million redirects is a few objects and
  * a title many redirects name is kept once.
  */
final class RedirectTargets private (
    ids: Array[Long],
    targets: Array[Int],
    starts: Array[Int],
    bytes: Array[Byte],
    val readAt: Instant,
    val firstReadAt: Instant,
    val source: RedirectSource
):

  def size: Int = ids.length

  /** The title the redirect `id` names, `None` when `id` is not one of the redirects. */
  def targetOf(id: PageId): Option[PageTitle] =
    val at = Arrays.binarySearch(ids, id.value)
    Option.when(at >= 0)(title(targets(at)))

  /** The titles the redirects name, each once. */
  def distinctTargets: Vector[PageTitle] = targets.distinct.sorted.map(title).toVector

  /** Every redirect with its target, in the order of the ids. */
  def foreach(use: (PageId, PageTitle) => Unit): Unit =
    ids.indices.foreach(at => use(PageId(ids(at)), title(targets(at))))

  /** This list with `changes` applied, read at `readAt`: the ids `changes.removed` taken out, then
    * `changes.redirects` put in, each with its own title. It keeps the instant it was read whole.
    */
  def updated(changes: RedirectChanges, readAt: Instant): RedirectTargets =
    val builder = RedirectTargets.Builder(readAt, firstReadAt, source)
    foreach((id, target) => if !changes.removed.contains(id) then builder.add(id, target))
    changes.redirects.foreach(page => builder.add(page.pageId, page.title))
    builder.result()

  /** The bytes of the distinct titles, which a spec reads to see a title kept once. */
  private[popular] def titleByteCount: Int = bytes.length

  private def title(index: Int): PageTitle =
    PageTitle(String(bytes, starts(index), starts(index + 1) - starts(index), UTF_8))

object RedirectTargets:

  /** A list read whole at `readAt`. */
  def builder(readAt: Instant, source: RedirectSource): Builder = Builder(readAt, readAt, source)

  /** A list read whole at `firstReadAt` and brought up to date to `readAt`. */
  private[popular] def builder(
      readAt: Instant,
      firstReadAt: Instant,
      source: RedirectSource
  ): Builder = Builder(readAt, firstReadAt, source)

  /** Collects redirects in any order; a later redirect of an id already added replaces it. */
  final class Builder private[RedirectTargets] (
      readAt: Instant,
      firstReadAt: Instant,
      source: RedirectSource
  ):
    private val ids = mutable.ArrayBuilder.make[Long]
    private val targets = mutable.ArrayBuilder.make[Int]
    private val indexOf = mutable.HashMap.empty[String, Int]
    private val titles = mutable.ArrayBuffer.empty[String]

    def add(id: PageId, target: PageTitle): Unit =
      ids += id.value
      targets += indexOf.getOrElseUpdate(target.value, { titles += target.value; titles.size - 1 })

    def result(): RedirectTargets =
      val allIds = ids.result()
      val allTargets = targets.result()
      // Stable, so that of the redirects of one id the last added comes last and is kept.
      val order = allIds.indices.toArray.sortBy(allIds(_))
      val kept = order.indices.filter(at =>
        at == order.length - 1 || allIds(order(at + 1)) != allIds(order(at))
      )
      val encoded = titles.map(_.getBytes(UTF_8))
      val starts = encoded.scanLeft(0)(_ + _.length).toArray
      RedirectTargets(
        kept.map(at => allIds(order(at))).toArray,
        kept.map(at => allTargets(order(at))).toArray,
        starts,
        encoded.toArray.flatten,
        readAt,
        firstReadAt,
        source
      )
