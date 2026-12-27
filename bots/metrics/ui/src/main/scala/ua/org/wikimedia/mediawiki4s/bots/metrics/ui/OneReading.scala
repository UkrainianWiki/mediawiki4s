package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

/** One reading at a time, which asks others and may take minutes, and the changes of the files that
  * it is of. Once the server ends neither begins.
  *
  * @param busy
  *   the refusal of a reading beside another
  * @param ending
  *   that of everything once the server ends
  */
private[ui] final class OneReading[E](busy: E, ending: E):
  import OneReading.Doing

  /** Held while the files are read or written, so that what is told is of one state of them. */
  private val files = ReentrantLock()

  private val doing = AtomicReference[Doing](Doing.Nothing)

  def locked[A](act: => A): A =
    files.lock()
    try act
    finally files.unlock()

  /** Every change of the files goes through this. */
  def changing[A](change: => Either[E, A]): Either[E, A] =
    locked(if isEnded then Left(ending) else change)

  /** What `act` gives, which may be interrupted and so must write nothing. */
  def reading[A](act: => A): Either[E, A] =
    val began = Doing.Reading(Thread.currentThread)
    if !doing.compareAndSet(Doing.Nothing, began) then Left(if isEnded then ending else busy)
    else
      try
        val had = act
        Either.cond(!isEnded, had, ending)
      // Whatever the interrupt of [[end]] became is no failure to tell.
      catch case _: Throwable if isEnded => Left(ending)
      finally doing.compareAndSet(began, Doing.Nothing): Unit

  /** Ends a reading that is under way, and lets none begin. Nothing is written once it is back. */
  def end(): Unit =
    doing.getAndSet(Doing.Ended) match
      case Doing.Reading(thread) => thread.interrupt()
      case _                     => ()
    // A change that is being written is let finish.
    locked(())

  private def isEnded: Boolean = doing.get() == Doing.Ended

private object OneReading:

  private enum Doing:
    case Nothing
    case Reading(thread: Thread)
    case Ended
