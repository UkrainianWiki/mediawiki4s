package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.util.concurrent.{Executors, Future}

/** The threads of one read of a file, named `dump-pages-` and a number. What they are given they do
  * in its order, each piece of work without waiting for another, so that a few of them can both
  * unpack and read pages, whichever takes longer.
  *
  * @param count
  *   how many; fewer than one are an `IllegalArgumentException`
  */
private[pages] final class PageThreads(val count: Int) extends AutoCloseable:

  if count < 1 then throw IllegalArgumentException(s"$count threads: at least one has to unpack")

  private val pool = Executors.newFixedThreadPool(
    count,
    Thread.ofPlatform().daemon().name("dump-pages-", 0L).factory()
  )

  def submit[A](work: () => A): Future[A] = pool.submit(() => work())

  /** Interrupts the threads and waits until each has left what it is at; what has not begun is not
    * done. Closing them again does nothing.
    */
  def close(): Unit =
    pool.shutdownNow(): Unit
    pool.close()
