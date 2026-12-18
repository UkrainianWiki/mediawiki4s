package ua.org.wikimedia.mediawiki4s.cli

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** The operator's request to stop, which the front end sets (on Ctrl-C) and the engine reads before
  * each unit of writes it starts. Nothing is interrupted: a write already started runs to its end.
  *
  * A write window is a stretch of the run that sends writes ([[duringWrites]]); a prompt is never
  * inside one, since a console read is not interrupted. Whether a window is open decides what a
  * Ctrl-C does ([[CtrlC]]).
  */
final class StopSignal:
  // A press and the closing of a window take the same lock, so a press is either inside the
  // window (and the run sees the stop when the window closes) or after it (and quits). Every change
  // of `stopping` takes it too, so a press checks and sets it in one step, and a press's exit
  // status is published before the stop becomes visible: a run that reads `requested` reads it.
  private val guard = Object()
  private val stopping = AtomicBoolean(false)
  private val writing = AtomicBoolean(false)
  private val pressedWith = AtomicReference[Option[ExitStatus]](None)

  /** Asks the run to start no new write. */
  def requestStop(): Unit = guard.synchronized(stopping.set(true))

  def requested: Boolean = stopping.get

  def inWriteWindow: Boolean = writing.get

  /** A press: requests the stop when a write window is open and no stop was requested yet, and says
    * whether it did; `false` means the caller quits (outside a window, or a second press).
    */
  def stopIfWriting(): Boolean = press(None)

  /** [[stopIfWriting]] by a signal whose exit status is `status`, which [[stoppedWith]] then gives,
    * so the run can end with the status of the signal that stopped it.
    */
  def stopIfWriting(status: ExitStatus): Boolean = press(Some(status))

  private def press(status: Option[ExitStatus]): Boolean = guard.synchronized {
    val stops = writing.get && !stopping.get
    if stops then
      pressedWith.set(status)
      stopping.set(true)
    stops
  }

  /** The exit status of the signal whose press requested the stop; none when no press did (or one
    * through [[stopIfWriting]] without an [[ExitStatus]], or [[requestStop]]).
    */
  def stoppedWith: Option[ExitStatus] = pressedWith.get

  /** `body` with a write window open; windows do not nest. */
  def duringWrites[A](body: => A): A =
    require(writing.compareAndSet(false, true), "write windows do not nest")
    try body
    finally guard.synchronized(writing.set(false))

  override def toString: String = s"StopSignal(requested $requested, writing $inWriteWindow)"

object StopSignal:
  def apply(): StopSignal = new StopSignal
