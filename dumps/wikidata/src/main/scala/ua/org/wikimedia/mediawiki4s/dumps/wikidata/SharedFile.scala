package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.RandomAccessFile
import java.nio.file.Path
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

import ua.org.wikimedia.mediawiki4s.dumps.FolderFiles

/** A file that many threads may read at once: each reads through a file of its own, so that none
  * waits for another, and an interrupt of one closes no other's.
  */
private[wikidata] final class SharedFile(file: Path, opened: () => RandomAccessFile)
    extends AutoCloseable:

  /** The files that are open and not in use. */
  private val idle = ConcurrentLinkedQueue[RandomAccessFile]()
  private val closed = AtomicBoolean()

  /** What `read` gives of the open file; after [[close]] it is an `IllegalStateException`. */
  def use[A](read: RandomAccessFile => A): A =
    requireOpen()
    FolderFiles.naming(file):
      val open = Option(idle.poll()).getOrElse(opened())
      try read(open)
      finally
        idle.add(open): Unit
        // Closed in the meantime, by another thread
        if closed.get then closeIdle()

  def requireOpen(): Unit =
    if closed.get then throw IllegalStateException(s"$file is closed")

  def close(): Unit =
    closed.set(true)
    closeIdle()

  private def closeIdle(): Unit =
    Iterator.continually(Option(idle.poll())).takeWhile(_.isDefined).flatten.foreach(_.close())
