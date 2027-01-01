package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.util.NoSuchElementException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.{SynchronousQueue, TimeUnit}

import scala.annotation.tailrec
import scala.util.control.NonFatal

/** The lines of `lines` (stdin), read on a daemon thread of their own and handed over one at a
  * time, so a chain waiting for the next line still sees `stop`: `hasNext` waits in rounds of
  * [[StdinFeed.PollMillis]] and is `false` once `stop()` holds, at the end, or once closed. The
  * thread holds at most one line it has read and not handed over, so stdin is never read ahead
  * further; it starts at the first `hasNext`. A failure of `lines` is thrown by `hasNext`.
  *
  * Only one thread takes lines; `close` may come from any, and interrupts the reading thread (a
  * read of the process's stdin is not interruptible, but the thread is a daemon).
  */
private[mediawiki4s] final class StdinFeed(lines: Iterator[String], stop: () => Boolean)
    extends Iterator[String],
      AutoCloseable:
  import StdinFeed.Mark

  private val handoff = SynchronousQueue[Mark]()
  private val closed = AtomicBoolean(false)
  private var ahead: Option[Mark] = None // scalafix:ok DisableSyntax.var

  private val started = AtomicBoolean(false)
  private val reader: Thread =
    val thread = Thread(() => pump(), StdinFeed.ThreadName)
    thread.setDaemon(true)
    thread

  private def pump(): Unit =
    try
      lines.foreach(line => give(Mark.Line(line)))
      give(Mark.End)
    catch
      case _: InterruptedException => ()
      case NonFatal(error)         =>
        try give(Mark.Failed(error))
        catch case _: InterruptedException => ()

  /** Hands `mark` over once it is taken, or drops it once the feed is closed. */
  @tailrec
  private def give(mark: Mark): Unit =
    if !closed.get && !handoff.offer(mark, StdinFeed.PollMillis, TimeUnit.MILLISECONDS) then
      give(mark)

  @tailrec
  def hasNext: Boolean = ahead match
    case Some(Mark.Line(_))       => true
    case Some(Mark.End)           => false
    case Some(Mark.Failed(error)) => throw error
    case None                     =>
      if closed.get || stop() then false
      else
        if started.compareAndSet(false, true) then reader.start()
        ahead = Option(handoff.poll(StdinFeed.PollMillis, TimeUnit.MILLISECONDS))
        hasNext

  def next(): String =
    if !hasNext then throw NoSuchElementException(StdinFeed.NoMore)
    ahead match
      case Some(Mark.Line(line)) =>
        ahead = None
        line
      case _ => throw NoSuchElementException(StdinFeed.NoMore)

  def close(): Unit =
    closed.set(true)
    if started.get then reader.interrupt()

private[mediawiki4s] object StdinFeed:

  /** How long `hasNext` waits for a line before it looks at the stop signal again. */
  val PollMillis: Long = 100

  private val ThreadName = "mwx-stdin"
  private val NoMore = "stdin has no more lines"

  private enum Mark:
    case Line(text: String)
    case End
    case Failed(error: Throwable)
