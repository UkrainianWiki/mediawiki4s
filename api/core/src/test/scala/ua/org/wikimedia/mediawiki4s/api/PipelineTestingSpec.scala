package ua.org.wikimedia.mediawiki4s.api

import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.{Await, ExecutionContext, Future, Promise}
import scala.concurrent.duration.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The gate the concurrency specs rely on: `CountingLimiters` counts a caller only once the limiter
  * has queued it, and no longer once its effect has started.
  */
class PipelineTestingSpec extends AnyFlatSpec with Matchers:

  /** A `Future` runtime whose second call of `withPermit` stops before it reaches the limiter:
    * `entered` opens when it has been called, and it goes on to the limiter once `proceed` opens.
    */
  private final class PausedSecondCall(using ExecutionContext) extends ApiRuntime[Future]:
    private val underlying = ApiRuntime.futureRuntime
    private val calls = new AtomicInteger(0)
    val entered = new CountDownLatch(1)
    val proceed = new CountDownLatch(1)

    def sleep(duration: FiniteDuration): Future[Unit] = underlying.sleep(duration)
    def monotonic: Future[FiniteDuration] = underlying.monotonic
    def unsafeCell[A](initial: A): Cell[Future, A] = underlying.unsafeCell(initial)
    def loop[S, B](initial: S)(step: S => Future[Either[S, B]]): Future[B] =
      underlying.loop(initial)(step)
    def unsafeLimiter(permits: Int): Limiter[Future] =
      val limiter = underlying.unsafeLimiter(permits)
      new Limiter[Future]:
        def withPermit[A](fa: => Future[A]): Future[A] =
          if calls.incrementAndGet() == 2 then
            entered.countDown()
            if !proceed.await(5, TimeUnit.SECONDS) then throw new AssertionError("never resumed")
          limiter.withPermit(fa)

  private def await[A](f: Future[A]): A = Await.result(f, 5.seconds)

  /** Runs the case on a pool of one thread; the paused caller calls from a thread of its own. */
  private def onOneThread(body: ExecutionContext ?=> Unit): Unit =
    val pool = Executors.newFixedThreadPool(1)
    try body(using ExecutionContext.fromExecutor(pool))
    finally pool.shutdownNow()

  "CountingLimiters" should "count a caller only once the limiter has queued it, until its effect starts" in onOneThread {
    val paused = PausedSecondCall()
    val counting = PipelineTesting.CountingLimiters(paused)
    val limiter = counting.unsafeLimiter(1)
    // The first caller is given the permit at once and keeps it.
    val firstStarted = Promise[Unit]()
    val release = Promise[Unit]()
    val first = limiter.withPermit {
      firstStarted.success(())
      release.future
    }
    await(firstStarted.future)
    counting.waitingAt(1) shouldBe 0
    // The second caller has called withPermit but has not reached the limiter's queue.
    val secondStarted = Promise[Unit]()
    val second = Promise[Future[Unit]]()
    val caller = new Thread(new Runnable:
      def run(): Unit =
        second.success(limiter.withPermit {
          secondStarted.success(())
          Future.unit
        }))
    caller.start()
    paused.entered.await(5, TimeUnit.SECONDS) shouldBe true
    counting.waitingAt(1) shouldBe 0
    // Once the limiter has queued it, it counts.
    paused.proceed.countDown()
    counting.awaitWaitingAt(1, 1)
    counting.waitingAt(1) shouldBe 1
    // Given the permit, it no longer counts once its effect has started.
    release.success(())
    await(first)
    await(secondStarted.future)
    counting.waitingAt(1) shouldBe 0
    await(await(second.future))
    caller.join(5000)
  }
