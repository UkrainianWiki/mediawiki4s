package ua.org.wikimedia.mediawiki4s.bots.oversight.site

import ua.org.wikimedia.mediawiki4s.bots.FanOut
import ua.org.wikimedia.mediawiki4s.id.PageId

/** How one wiki's work is dealt to its workers (on a wiki where the operator has `noratelimit`, one
  * logged-in `Wiki` each). A page always goes to the same worker, [[worker]] of its id, in the
  * finder and in the applier alike, so a page's history reads, its clean edit and the suppressions
  * of its revisions all run on one worker. Work without a page is dealt in turn.
  */
private[oversight] object Dealing:

  /** The worker, among `workers`, of the page `pageId`. */
  def worker(pageId: PageId, workers: Int): Int =
    Math.floorMod(pageId.value, workers.toLong).toInt

  /** `act` on every item, each on the worker of its page (`pageOf`), an item without a page on the
    * next worker in turn; the workers' shares all at once ([[FanOut.each]]), each share in the
    * order of `items`; the results in the order of `items`. A share that fails does not stop the
    * others: once every share has ended, the first failure in worker order is thrown.
    */
  def deal[W, A, B](workers: Vector[W], items: Vector[A])(
      pageOf: A => Option[PageId]
  )(act: (W, A) => B): Vector[B] =
    require(workers.nonEmpty, "at least one worker")
    val n = workers.size
    val indexed = items.zipWithIndex.map(Indexed(_, _))
    val unpaged = indexed.filter(i => pageOf(i.item).isEmpty).map(_.index)
    val turn = unpaged.zipWithIndex.map((index, k) => index -> k % n).toMap
    val shares = indexed
      .groupBy(i => pageOf(i.item).fold(turn(i.index))(worker(_, n)))
      .toVector
      .sortBy((w, _) => w)
    val jobs = shares.map { (w, share) => () =>
      share.map(next => Indexed(act(workers(w), next.item), next.index))
    }
    val done = FanOut.each(jobs, None)(_())
    done.map(_.fold(e => throw e, identity)).flatten.sortBy(_.index).map(_.item)

  /** An item with its index among the items dealt. */
  private final case class Indexed[A](item: A, index: Int)
