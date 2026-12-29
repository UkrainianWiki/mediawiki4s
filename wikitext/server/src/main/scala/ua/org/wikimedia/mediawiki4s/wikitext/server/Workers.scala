package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.util.concurrent.*

import scala.concurrent.duration.{Deadline, FiniteDuration}

/** Does `atOnce` things at the same time while `waiting` more wait, each `within` a time. */
final private[server] class Workers(atOnce: Int, waiting: Int, within: FiniteDuration):

  import Workers.*

  private val queue: BlockingQueue[Runnable] =
    if waiting > 0 then ArrayBlockingQueue(waiting) else SynchronousQueue()

  // Deeply nested pages take more stack than a thread has by itself.
  private val threads: ThreadFactory = task =>
    val thread = Thread(None.orNull, task, "wikitext-server", StackBytes)
    thread.setDaemon(true)
    thread

  private val pool = ThreadPoolExecutor(atOnce, atOnce, 0L, TimeUnit.SECONDS, queue, threads)

  /** What `work` gives, which is told until when it has time. When the time is over it is
    * interrupted, and its place is free once it has ended.
    */
  def run[A](work: Deadline => A): Either[NotDone, A] =
    val until = Deadline.now + within
    val task = FutureTask[A](() => work(until))
    try
      pool.execute(task)
      try Right(task.get(within.toMillis, TimeUnit.MILLISECONDS))
      catch
        case _: TimeoutException =>
          task.cancel(true): Unit
          // One that had not begun leaves its place to another.
          pool.remove(task): Unit
          Left(NotDone.TooLong)
        case failure: ExecutionException => Left(NotDone.Failed(failure.getCause))
    catch case _: RejectedExecutionException => Left(NotDone.TooMany)

  def stop(): Unit = pool.shutdownNow(): Unit

private[server] object Workers:

  private val StackBytes = 64L << 20

  /** Why there is no result. */
  enum NotDone:
    case TooMany, TooLong
    case Failed(error: Throwable)
