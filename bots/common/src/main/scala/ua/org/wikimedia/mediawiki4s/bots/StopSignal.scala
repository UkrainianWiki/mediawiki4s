package ua.org.wikimedia.mediawiki4s.bots

import java.util.concurrent.atomic.AtomicBoolean

/** The operator's request to stop, which the front end sets (on Ctrl-C) and the engine reads before
  * each unit of writes it starts. Nothing is interrupted: a write already started runs to its end.
  *
  * A write window is a stretch of the run that sends writes ([[duringWrites]]); a prompt is never
  * inside one, since a console read is not interrupted. Whether a window is open decides what a
  * Ctrl-C does ([[CtrlC]]).
  */
final class StopSignal:
  // A press and the closing of a window take the same lock, so a press is either inside the
  // window (and the run sees the stop when the window closes) or after it (and quits).
  private val guard = Object()
  private val stopping = AtomicBoolean(false)
  private val writing = AtomicBoolean(false)

  /** Asks the run to start no new write. */
  def requestStop(): Unit = stopping.set(true)

  def requested: Boolean = stopping.get

  def inWriteWindow: Boolean = writing.get

  /** A press: requests the stop when a write window is open and no stop was requested yet, and says
    * whether it did; `false` means the caller quits (outside a window, or a second press).
    */
  def stopIfWriting(): Boolean = guard.synchronized {
    writing.get && stopping.compareAndSet(false, true)
  }

  /** `body` with a write window open; windows do not nest. */
  def duringWrites[A](body: => A): A =
    require(writing.compareAndSet(false, true), "write windows do not nest")
    try body
    finally guard.synchronized(writing.set(false))

  override def toString: String = s"StopSignal(requested $requested, writing $inWriteWindow)"

object StopSignal:
  def apply(): StopSignal = new StopSignal
