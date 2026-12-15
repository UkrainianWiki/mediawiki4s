package ua.org.wikimedia.mediawiki4s.bots

import scala.util.control.NonFatal

/** Runs one job per site, each on its own virtual thread (ox's `par` and `parLimit`).
  *
  * Every site runs at once with `parallelism = None` (the default: rate limits are mostly per
  * wiki); with `Some(n)` at most `n` jobs run at once, the others waiting for their turn. The
  * results come in the order of the sites, and a job's exception stays with its site: it never
  * cancels another site's job, and never reaches the thread's uncaught-exception handler, which
  * would print its message. Within a site the job is sequential.
  */
object FanOut:

  def run[A](sites: Seq[Site], parallelism: Option[Int])(
      job: Site => A
  ): Vector[(Site, Either[Throwable, A])] =
    val all = sites.toVector
    all.zip(each(all, parallelism)(job))

  /** `job` of every key, one virtual thread each, at most `parallelism` at once; the results in the
    * order of the keys, once every job has ended. A job's non-fatal failure is its `Left`. An
    * interrupt of the caller (or a job's `InterruptedException` or fatal error) interrupts every
    * running job and is thrown once all of them have ended: a write a job had sent ends before the
    * call returns, though its outcome is then not returned.
    */
  def each[K, A](keys: Vector[K], parallelism: Option[Int])(
      job: K => A
  ): Vector[Either[Throwable, A]] =
    parallelism.foreach(n => require(n >= 1, "parallelism must be at least 1"))
    val jobs = keys.map { key => () =>
      try Right(job(key))
      catch case NonFatal(e) => Left(e)
    }
    parallelism.fold(ox.par(jobs))(n => ox.parLimit(n)(jobs)).toVector

/** Runs independent jobs and gives their results in job order. */
trait Parallel:
  def all[A](jobs: Vector[() => A]): Vector[A]

object Parallel:

  /** One job after another, in order. */
  val sequential: Parallel = new Parallel:
    def all[A](jobs: Vector[() => A]): Vector[A] = jobs.map(_())

  /** Every job at once, one virtual thread each ([[FanOut.each]]); once all have ended, the first
    * failure in job order is thrown, else the results are given.
    */
  val threads: Parallel = new Parallel:
    def all[A](jobs: Vector[() => A]): Vector[A] =
      FanOut.each(jobs, None)(_()).map(_.fold(e => throw e, identity))
