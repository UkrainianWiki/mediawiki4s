package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.{Executors, Future, ThreadFactory}

import scala.annotation.tailrec

/** The threads of one read, that of the thread which makes them, named `dump-pages-` and a number.
  * What they are given they do in its order, each piece of work without waiting for another, so
  * that a few of them can both unpack and read pages, whichever takes longer.
  *
  * @param count
  *   how many; fewer than one are an `IllegalArgumentException`
  */
private[pages] final class PageThreads(val count: Int) extends AutoCloseable:

  if count < 1 then throw IllegalArgumentException(s"$count threads: at least one has to unpack")

  private val pool = Executors.newFixedThreadPool(count, PageThreads.factory(Thread.currentThread))

  def submit[A](work: () => A): Future[A] = pool.submit(() => work())

  /** Interrupts the threads and waits until each has left what it is at; what has not begun is not
    * done. Closing them again does nothing.
    */
  def close(): Unit =
    pool.shutdownNow(): Unit
    pool.close()

private[pages] object PageThreads:

  /** Whether `reader` cannot go on before the current thread does: it is that thread, or the
    * current one is of a read of `reader`'s, or of a read made by a thread of such a one.
    */
  def isWaitedForBy(reader: Thread): Boolean =
    @tailrec
    def go(thread: Thread): Boolean =
      thread == reader || (thread match
        case worker: Worker => go(worker.reader)
        case _              => false)
    go(Thread.currentThread)

  /** A thread that works for the read of `reader`. */
  private final class Worker(val reader: Thread, work: Runnable, name: String)
      extends Thread(work, name)

  private def factory(reader: Thread): ThreadFactory =
    val made = AtomicInteger()
    work =>
      val worker = Worker(reader, work, s"dump-pages-${made.getAndIncrement()}")
      worker.setDaemon(true)
      worker
