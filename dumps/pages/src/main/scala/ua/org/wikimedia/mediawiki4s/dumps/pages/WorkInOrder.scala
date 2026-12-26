package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.util.concurrent.{CompletableFuture, ExecutionException, Future}

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.control.NonFatal

/** What the `threads` make of each piece of `work`, in the order of the work, at most `most` begun
  * and not given yet. The work itself is taken on the caller's thread, one thread at a time.
  */
private[pages] final class WorkInOrder[A](
    work: Iterator[() => A],
    threads: PageThreads,
    most: Long
):

  private val begun = mutable.Queue.empty[Future[A]]

  // scalafix:off DisableSyntax.var
  private var allBegun = false
  // scalafix:on DisableSyntax.var

  /** The next result, or the failure of its work as it is; `None` when there is no more work. It
    * looks for an interrupt each time, also when nothing is waited for.
    */
  def next(): Option[A] =
    readAhead()
    if Thread.interrupted() then throw InterruptedException()
    Option.when(begun.nonEmpty) {
      try begun.dequeue().get
      catch case e: ExecutionException => throw e.getCause
    }

  /** Lets go of what has not been given. */
  def clear(): Unit = begun.clear()

  @tailrec
  private def readAhead(): Unit =
    if !allBegun && begun.size < most then
      begin()
      readAhead()

  /** Gives the next work to the threads. A failure to take it stands in its place, after the
    * results before it; an interrupt, also one just before the failure, does not wait for them.
    */
  private def begin(): Unit =
    try
      Interruptible[Unit] {
        if work.hasNext then begun += threads.submit(work.next())
        else allBegun = true
      }
    catch
      // An InterruptedException is not one of these, so it goes out at once.
      case NonFatal(e) =>
        allBegun = true
        begun += CompletableFuture.failedFuture(e)
