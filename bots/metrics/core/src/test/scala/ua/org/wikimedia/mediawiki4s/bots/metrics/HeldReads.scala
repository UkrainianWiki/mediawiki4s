package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.util.concurrent.{Semaphore, TimeUnit}

import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{CategoryRead, WikiReads, Wikis}

/** The wikis of `under`, where the read of each category of `titles` waits until it is let go. How
  * a read that an interrupt ends goes on is for `ended` to say.
  */
final class HeldReads(under: Wikis, titles: Set[String])(ended: InterruptedException => Unit)
    extends Wikis:
  import HeldReads.*

  /** One whose interrupted reads throw the interrupt itself. */
  def this(under: Wikis, titles: String*) = this(under, titles.toSet)(throw _)

  private val gates = titles.map(_ -> Gate()).toMap

  /** Whether the read of `title` has come, once for each call. */
  def isAsked(title: String): Boolean = reached(gates(title).asked)

  /** Whether an interrupt has ended a read of `title`, once for each call. */
  def isCut(title: String): Boolean = reached(gates(title).cut)

  /** Lets one read of `title` go on, the present or the next. */
  def open(title: String): Unit = gates(title).open.release()

  /** How many reads of `title` came that no call has asked about, and how many were cut. */
  def left(title: String): (Int, Int) =
    (gates(title).asked.availablePermits, gates(title).cut.availablePermits)

  def apply(wiki: String): WikiReads =
    val inner = under(wiki)
    new WikiReads:
      export inner.{category as _, *}
      def category(title: String): CategoryRead =
        gates.get(title).foreach { gate =>
          gate.asked.release()
          try gate.open.acquire()
          catch
            case error: InterruptedException =>
              gate.cut.release()
              ended(error)
        }
        inner.category(title)

  export under.{editedAnywhereBefore, hashtagTool, ready, registeredGlobally, source, timed}

object HeldReads:
  private val LimitSeconds = 20L

  private final class Gate:
    val asked: Semaphore = Semaphore(0)
    val open: Semaphore = Semaphore(0)
    val cut: Semaphore = Semaphore(0)

  private def reached(gate: Semaphore): Boolean = gate.tryAcquire(LimitSeconds, TimeUnit.SECONDS)
