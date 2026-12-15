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
    * running job and is thrown once all of their threads have ended. A write that the interrupt cut
    * may still complete on the wiki, its outcome unreported: waiting for a write to end is the
    * caller's business (it asks for no new one and lets the started ones finish).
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
