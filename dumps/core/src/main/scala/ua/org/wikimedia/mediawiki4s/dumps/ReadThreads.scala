package ua.org.wikimedia.mediawiki4s.dumps

import java.util.concurrent.atomic.{AtomicInteger, AtomicLong}
import java.util.concurrent.{Executors, Future, ThreadFactory}

import scala.annotation.tailrec

/** The threads of one read, that of the thread which makes them, named `name` and a number. What
  * they are given they do in its order, each piece of work without waiting for another, so that a
  * few of them can both unpack and read what is unpacked, whichever takes longer.
  *
  * @param count
  *   how many; fewer than one are an `IllegalArgumentException`
  * @param name
  *   what the names of the threads begin with, `dump-pages-`
  */
private[dumps] final class ReadThreads(val count: Int, name: String) extends AutoCloseable:

  if count < 1 then throw IllegalArgumentException(s"$count threads: at least one has to unpack")

  import ReadThreads.*

  private val read = Read(Thread.currentThread, Begun.getAndIncrement())

  private val pool = Executors.newFixedThreadPool(count, factory(read, name))

  def submit[A](work: () => A): Future[A] = pool.submit(() => work())

  /** Whether the read of these threads, which goes on now, cannot go on before the current thread
    * does: that is the reader, one of these threads, or one of a read made within this one. The
    * threads of a read that the reader had begun before are none of these: that one waits for this.
    */
  def waitForCurrentThread: Boolean =
    @tailrec
    def go(thread: Thread): Boolean =
      thread match
        case worker: Worker if worker.of.reader == read.reader => worker.of.number >= read.number
        case worker: Worker                                    => go(worker.of.reader)
        case _                                                 => false
    Thread.currentThread == read.reader || go(Thread.currentThread)

  /** Interrupts the threads and waits until each has left what it is at; what has not begun is not
    * done. Closing them again does nothing.
    */
  def close(): Unit =
    pool.shutdownNow(): Unit
    pool.close()

private[dumps] object ReadThreads:

  private val Begun = AtomicLong()

  /** A read of the thread `reader`; its `number` is higher than that of any begun before. */
  private final case class Read(reader: Thread, number: Long)

  /** One of the threads `of` a read. */
  private final class Worker(val of: Read, work: Runnable, name: String) extends Thread(work, name)

  private def factory(read: Read, name: String): ThreadFactory =
    val made = AtomicInteger()
    work =>
      val worker = Worker(read, work, s"$name${made.getAndIncrement()}")
      worker.setDaemon(true)
      worker
