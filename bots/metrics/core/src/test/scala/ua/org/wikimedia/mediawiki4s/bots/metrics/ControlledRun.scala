package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}

import scala.jdk.CollectionConverters.*

import org.scalatest.concurrent.Eventually
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{HistorySource, Wikis}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{
  CountSoFar,
  Engine,
  Failure,
  Options,
  Outcome,
  RunControl,
  RunEvent
}
import ua.org.wikimedia.mediawiki4s.dumps.history.*

/** A run with `options` over `reads` and the history files of `site`, on a thread of its own, with
  * a control. Each event is given to `watch` as it is told. The history files are kept in a folder
  * of `dir`.
  */
final class ControlledRun(
    dir: Path,
    options: Options,
    reads: Wikis,
    site: HistorySite,
    now: () => Instant
)(watch: (RunControl, RunEvent) => Unit)
    extends Matchers
    with Eventually:
  import ControlledRun.*

  override implicit val patienceConfig: PatienceConfig =
    PatienceConfig(timeout = Span(LimitSeconds, Seconds))

  private val made = ConcurrentLinkedQueue[CountSoFar]()
  val control: RunControl = RunControl(made.add(_): Unit)
  private val heard = ConcurrentLinkedQueue[RunEvent]()
  private val result = AtomicReference(Option.empty[Either[Throwable, Outcome]])
  private val over = CountDownLatch(1)
  val thread: Thread = Thread.ofVirtual.start { () =>
    def told(event: RunEvent): Unit =
      heard.add(event): Unit
      watch(control, event)
    val files = site.files(dir.resolve("history"))
    val history = HistorySource(files, told)
    val engine = Engine(reads, history, told, now, Some(Engine.SizesPatience), Some(control))
    // Of any kind, an interrupt too: the spec reads how it ended.
    try result.set(Some(Right(engine.run(options))))
    catch case error: Throwable => result.set(Some(Left(error)))
    finally over.countDown()
  }

  def events: Vector[RunEvent] = heard.asScala.toVector

  /** What was counted at each moment, the least first. */
  def soFar: Vector[CountSoFar] = made.asScala.toVector.sortBy(_.done)

  /** How it ended. */
  def ended: Either[Throwable, Outcome] =
    over.await(LimitSeconds, TimeUnit.SECONDS) shouldBe true
    result.get.get

  def isOver: Boolean = over.getCount == 0

  /** The ids of the activities counted, in the order in which they were. */
  def counted: Vector[String] = events.collect { case RunEvent.Counted(id, _, _) => id }

  def notCounted: Vector[(String, Failure)] =
    events.collect { case RunEvent.NotCounted(id, why) => id -> why }

  /** Waits until so many groups have only activities left that were put off. */
  def waits(groups: Int): Unit = eventually(control.waitingGroups shouldBe groups): Unit

private object ControlledRun:
  private val LimitSeconds = 20L
