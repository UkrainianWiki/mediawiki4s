package ua.org.wikimedia.mediawiki4s.dumps.pages

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.dumps.Http

/** Work of the library's own, not a caller's function, that an interrupt of its thread may end. */
private[pages] object Interruptible:

  /** What `work` gives. When it fails and the thread was interrupted, whatever the failure is, it
    * is an `InterruptedException`, and the thread's interrupt is then cleared.
    */
  def apply[A](work: => A): A =
    try work
    catch
      case NonFatal(e) if Http.interrupted(e) =>
        Thread.interrupted(): Unit
        throw InterruptedException(e.getMessage)
