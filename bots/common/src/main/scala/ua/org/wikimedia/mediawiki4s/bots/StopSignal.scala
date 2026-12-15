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
  private val stopping = AtomicBoolean(false)
  private val writing = AtomicBoolean(false)

  /** Asks the run to start no new write. */
  def requestStop(): Unit = stopping.set(true)

  def requested: Boolean = stopping.get

  def inWriteWindow: Boolean = writing.get

  /** `body` with a write window open; windows do not nest. */
  def duringWrites[A](body: => A): A =
    require(writing.compareAndSet(false, true), "write windows do not nest")
    try body
    finally writing.set(false)

  override def toString: String = s"StopSignal(requested $requested, writing $inWriteWindow)"

object StopSignal:
  def apply(): StopSignal = new StopSignal
