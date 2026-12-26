package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.util.concurrent.{Executors, TimeUnit, TimeoutException}

/** Prints lines through `say` in the order in which they were given, on a thread of its own, so
  * that a terminal that takes no more of them holds up nobody who gives one. That thread keeps no
  * process from ending. What it has still to print has no bound: a run tells some hundred short
  * lines, and to drop one or to wait would be worse.
  */
private[cli] final class LinePrinter(say: String => Unit):
  import LinePrinter.*

  // One thread, so the lines keep their order.
  private val lines = Executors.newSingleThreadExecutor(Thread.ofVirtual.name("lines").factory)

  def print(line: String): Unit = lines.execute(() => say(line))

  /** Waits until the lines given so far are printed, but not for a terminal that takes none. */
  def settle(): Unit =
    val printed = lines.submit((() => ()): Runnable)
    try printed.get(PatienceSeconds, TimeUnit.SECONDS): Unit
    catch case _: TimeoutException => ()

private object LinePrinter:
  private val PatienceSeconds = 1L
