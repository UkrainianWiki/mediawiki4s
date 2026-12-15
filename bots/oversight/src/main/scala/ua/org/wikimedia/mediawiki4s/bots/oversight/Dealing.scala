package ua.org.wikimedia.mediawiki4s.bots.oversight

import sttp.monad.MonadError
import sttp.monad.syntax.*
import ua.org.wikimedia.mediawiki4s.bots.Parallel

/** How one wiki's work is dealt to its workers (on a wiki where the operator has `noratelimit`, one
  * logged-in `Wiki` each). A page always goes to the same worker, [[worker]] of its id, in the
  * finder and in the applier alike, so a page's history reads, its clean edit and the suppressions
  * of its revisions all run on one worker. Work without a page is dealt in turn.
  */
private[oversight] object Dealing:

  /** The worker, among `workers`, of the page `pageId`. */
  def worker(pageId: Long, workers: Int): Int = Math.floorMod(pageId, workers.toLong).toInt

  /** `act` on every item, each on the worker of its page (`pageOf`), an item without a page on the
    * next worker in turn; the workers' shares run through `parallel`, each share in the order of
    * `items`; the results in the order of `items`.
    */
  def deal[F[_], W, A, B](workers: Vector[W], parallel: Parallel[F], items: Vector[A])(
      pageOf: A => Option[Long]
  )(act: (W, A) => F[B])(using m: MonadError[F]): F[Vector[B]] =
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
      share.foldLeft(m.unit(Vector.empty[Indexed[B]])) { (acc, next) =>
        for
          done <- acc
          result <- act(workers(w), next.item)
        yield done :+ Indexed(result, next.index)
      }
    }
    parallel.all(jobs).map(_.flatten.sortBy(_.index).map(_.item))

  /** An item with its index among the items dealt. */
  private final case class Indexed[A](item: A, index: Int)
