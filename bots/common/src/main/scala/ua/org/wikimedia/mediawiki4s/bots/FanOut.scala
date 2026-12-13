package ua.org.wikimedia.mediawiki4s.bots

import java.util.concurrent.Semaphore
import sttp.monad.MonadError
import sttp.shared.Identity

/** Runs one job per site, each on its own virtual thread.
  *
  * Every site runs at once with `parallelism = None` (the default: rate limits are mostly per
  * wiki); with `Some(n)` at most `n` jobs run at once, the others waiting for a permit. The results
  * come in the order of the sites, and a job's exception stays with its site: it never reaches the
  * thread's uncaught-exception handler, which would print its message. Within a site the job is
  * sequential. No monitor is held on a virtual thread (no `synchronized`), so none pins its
  * carrier.
  */
object FanOut:

  def run[A](sites: Seq[Site], parallelism: Option[Int])(
      job: Site => A
  ): Vector[(Site, Either[Throwable, A])] =
    val all = sites.toVector
    all.zip(each(all, parallelism)(job))

  /** `job` of every key, one virtual thread each, at most `parallelism` at once; the results in the
    * order of the keys, once every job has ended. An interrupt of the caller interrupts the jobs
    * and is thrown at once, without waiting for them: a job may still be running, and a write it
    * has already sent may complete on the wiki with its outcome lost.
    */
  def each[K, A](keys: Vector[K], parallelism: Option[Int])(
      job: K => A
  ): Vector[Either[Throwable, A]] =
    parallelism.foreach(n => require(n >= 1, "parallelism must be at least 1"))
    val permits = parallelism.map(Semaphore(_))
    val results = new Array[Either[Throwable, A]](keys.size)
    val threads = keys.zipWithIndex.map { (key, i) =>
      Thread.ofVirtual().start { () =>
        results(i) =
          try
            permits.foreach(_.acquire())
            try Right(job(key))
            finally permits.foreach(_.release())
          catch case e: Throwable => Left(e)
      }
    }
    try threads.foreach(_.join())
    catch
      case e: InterruptedException =>
        threads.foreach(_.interrupt())
        throw e
    // join() orders every write to `results` before this read.
    results.toVector

/** Runs independent jobs and gives their results in job order. */
trait Parallel[F[_]]:
  def all[A](jobs: Vector[() => F[A]]): F[Vector[A]]

object Parallel:

  /** One job after another, in order. */
  def sequential[F[_]](using m: MonadError[F]): Parallel[F] = new Parallel[F]:
    def all[A](jobs: Vector[() => F[A]]): F[Vector[A]] =
      jobs.foldLeft(m.unit(Vector.empty[A])) { (acc, job) =>
        m.flatMap(acc)(done => m.map(m.suspend(job()))(done :+ _))
      }

  /** Every job at once, one virtual thread each ([[FanOut.each]]); once all have ended, the first
    * failure in job order is thrown, else the results are given.
    */
  val threads: Parallel[Identity] = new Parallel[Identity]:
    def all[A](jobs: Vector[() => Identity[A]]): Identity[Vector[A]] =
      FanOut.each(jobs, None)(_()).map(_.fold(e => throw e, identity))
