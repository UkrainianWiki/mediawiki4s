package ua.org.wikimedia.mediawiki4s.bots.oversight

import sttp.monad.MonadError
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
    val unpaged = items.zipWithIndex.filter((a, _) => pageOf(a).isEmpty).map(_._2)
    val turn = unpaged.zipWithIndex.map((i, k) => i -> k % n).toMap
    val shares = items.zipWithIndex
      .groupBy((a, i) => pageOf(a).fold(turn(i))(worker(_, n)))
      .toVector
      .sortBy(_._1)
    val jobs = shares.map { (w, share) => () =>
      share.foldLeft(m.unit(Vector.empty[(Int, B)])) { case (acc, (a, i)) =>
        m.flatMap(acc)(done => m.map(act(workers(w), a))(b => done :+ (i -> b)))
      }
    }
    m.map(parallel.all(jobs))(_.flatten.sortBy(_._1).map(_._2))
