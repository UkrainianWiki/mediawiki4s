package ua.org.wikimedia.mediawiki4s.api

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.{LinkedBlockingQueue, TimeUnit}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import scala.collection.immutable.Queue
import scala.collection.mutable
import scala.collection.mutable.ListBuffer
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.concurrent.duration.*
import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.api.ParamValue.*
import ua.org.wikimedia.mediawiki4s.testkit.*

/** What the pipeline specs share: a pipeline over a scripted backend and virtual time, and the one
  * read most of their steps script.
  */
private[mediawiki4s] object PipelineTesting:

  def fixture(steps: Step*)(
      config: WikiConfig = TestWiki.config
  ): (Pipeline[Identity], ScriptedBackend[Identity], VirtualTime[Identity]) =
    val backend = ScriptedBackend.sync(steps*)
    val time = VirtualTime[Identity]
    (new Pipeline(config, backend, time), backend, time)

  val q: ApiRequest = ApiRequest("query", "list" -> Single("allpages"))
  val ok: Reply = Reply.json("""{"batchcomplete":true}""")
  def qStep(reply: Reply): Step = Step.api("action" -> "query", "list" -> "allpages")(reply)

  /** A synchronous backend that keeps every request as the pipeline built it, so that a spec can
    * read the order of a form body or of multipart parts, and then answers from `scripted`.
    */
  final class Capturing(scripted: ScriptedBackend[Identity]) extends Backend[Identity]:
    val requests: ListBuffer[GenericRequest[?, ?]] = ListBuffer.empty
    val monad: MonadError[Identity] = scripted.monad
    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      requests += request
      scripted.send(request)
    def close(): Unit = ()

  /** A `Future` runtime whose sleeps wait until the spec wakes them, one at a time and in the order
    * they were asked for. Its clock starts at zero and advances by a sleep's duration when the spec
    * wakes it. Cells, limiters and `loop` are those of the real `Future` runtime. Nothing in it
    * depends on wall-clock time; `nextSleep` only bounds how long a broken spec hangs.
    */
  final class GatedTime(using ExecutionContext) extends ApiRuntime[Future]:
    private val underlying = ApiRuntime.futureRuntime
    private val pending = new AtomicReference(Queue.empty[(FiniteDuration, Promise[Unit])])
    private val asked = new LinkedBlockingQueue[FiniteDuration]()
    private val clock = new AtomicReference[FiniteDuration](Duration.Zero)

    def sleep(duration: FiniteDuration): Future[Unit] =
      if duration <= Duration.Zero then Future.unit
      else
        val promise = Promise[Unit]()
        pending.updateAndGet(_.enqueue(duration -> promise))
        asked.put(duration)
        promise.future

    def monotonic: Future[FiniteDuration] = Future.successful(clock.get)
    def unsafeCell[A](initial: A): Cell[Future, A] = underlying.unsafeCell(initial)
    def unsafeLimiter(permits: Int): Limiter[Future] = underlying.unsafeLimiter(permits)
    def loop[S, B](initial: S)(step: S => Future[Either[S, B]]): Future[B] =
      underlying.loop(initial)(step)

    /** The duration of the next sleep asked for, once some request has asked for it. */
    def nextSleep(): FiniteDuration =
      Option(asked.poll(5, TimeUnit.SECONDS)).getOrElse(
        throw new AssertionError("no sleep was asked for")
      )

    /** The sleeps asked for and not yet woken or failed. */
    def sleeping: Vector[FiniteDuration] = pending.get.map((duration, _) => duration).toVector

    /** Ends the oldest sleep: the clock advances by its duration and it completes. */
    def wake(): Unit =
      val (duration, promise) = oldest()
      clock.updateAndGet(_ + duration)
      promise.success(())

    /** Fails the oldest sleep with `error`, as a cancelled or interrupted wait would. */
    def failSleep(error: Throwable): Unit =
      val (_, promise) = oldest()
      promise.failure(error)

    private def oldest(): (FiniteDuration, Promise[Unit]) =
      val before = pending.getAndUpdate(_.drop(1))
      before.headOption.getOrElse(throw new AssertionError("nothing is sleeping"))

  /** A runtime that counts the callers waiting for a permit, over all its limiters, so that a spec
    * can wait until callers have queued up instead of relying on scheduling. A caller counts once
    * the limiter has queued it, that is once its call of the underlying `withPermit` has returned
    * without its effect having started (the `Future` limiter queues a caller inside that call),
    * until its effect starts. Counting it from its call instead would let a spec go on while the
    * caller is still on its way into the queue, and a caller that comes later could overtake it. A
    * limiter that blocks in `withPermit` (the `Identity` runtime's) never shows a caller as
    * waiting. The `Future` limiter starts an effect as a separate task, so a caller that is given
    * the permit, at once or by the `release` of the caller before it, still counts for that one
    * task: a spec that counts the waiters of a limiter whose holder may just have taken the permit
    * first waits until the holder's effect has started (it sent a request, or
    * [[HeldGrants.reached]]). Limiters are numbered from 1 in the order they are created, so that a
    * spec can also wait at one limiter. Everything else is `underlying`'s; the waits only bound how
    * long a broken spec hangs.
    */
  final class CountingLimiters[F[_]](underlying: ApiRuntime[F]) extends ApiRuntime[F]:
    private val lock = new Object
    private val waiting = mutable.Map.empty[Int, Int].withDefaultValue(0)
    private val limiters = AtomicInteger(0)

    def sleep(duration: FiniteDuration): F[Unit] = underlying.sleep(duration)
    def monotonic: F[FiniteDuration] = underlying.monotonic
    def unsafeCell[A](initial: A): Cell[F, A] = underlying.unsafeCell(initial)
    def loop[S, B](initial: S)(step: S => F[Either[S, B]]): F[B] = underlying.loop(initial)(step)
    override def cancelsByInterrupt: Boolean = underlying.cancelsByInterrupt

    def unsafeLimiter(permits: Int): Limiter[F] =
      val index = limiters.incrementAndGet()
      val limiter = underlying.unsafeLimiter(permits)
      new Limiter[F]:
        def withPermit[A](fa: => F[A]): F[A] =
          val call = new Call(index)
          val result = limiter.withPermit {
            granted(call)
            fa
          }
          queued(call)
          result

    /** One call of `withPermit` at the limiter numbered `limiter`; its fields are guarded by
      * `lock`.
      */
    private final class Call(val limiter: Int):
      val queued = AtomicBoolean(false)
      val granted = AtomicBoolean(false)

    /** The limiter has queued the call, or already given it the permit. */
    private def queued(call: Call): Unit = lock.synchronized {
      call.queued.set(true)
      if !call.granted.get then
        waiting(call.limiter) = waiting(call.limiter) + 1
        lock.notifyAll()
    }

    private def granted(call: Call): Unit = lock.synchronized {
      call.granted.set(true)
      if call.queued.get then waiting(call.limiter) = waiting(call.limiter) - 1
    }

    /** How many callers wait for a permit of the limiter numbered `limiter` now. */
    def waitingAt(limiter: Int): Int = lock.synchronized(waiting(limiter))

    /** Returns once at least `n` callers wait for a permit, over all limiters. */
    def awaitWaiting(n: Int): Unit = awaitCount(n, "")(waiting.values.sum)

    /** Returns once at least `n` callers wait for a permit of the limiter numbered `limiter`. */
    def awaitWaitingAt(limiter: Int, n: Int): Unit =
      awaitCount(n, s" of limiter $limiter")(waiting(limiter))

    private def awaitCount(n: Int, where: String)(count: => Int): Unit = lock.synchronized {
      val deadline = System.nanoTime + 5.seconds.toNanos
      while count < n do
        val left = deadline - System.nanoTime
        if left <= 0 then
          throw new AssertionError(s"$count callers wait for a permit$where, not $n")
        lock.wait((left / 1000000).max(1))
    }

  /** A `Future` runtime that can hold a permit once it is given, and a change of a cell before it
    * is made.
    *
    * The effect run under the `grant`-th permit (from 1) that the limiter numbered `limiter` gives
    * starts only once the promise returned by `hold(limiter, grant)` is completed, so that the
    * caller keeps the permit meanwhile and does nothing; `reached(limiter, grant)` completes when
    * that permit is given. Limiters are numbered from 1 in the order they are created, as
    * [[CountingLimiters]] numbers them when it is the underlying runtime (a caller held here is
    * then not counted as waiting). `granted` lists the number of the limiter of each permit given
    * so far, in order, so that a spec can tell which limiter a session action used.
    *
    * `holdChange(matches)` holds the first later change of any cell from a value to one that
    * `matches` (the change is computed from the value the cell holds when `modify` is called): the
    * change is made only once its gate is completed, and its `reached` completes when it is asked
    * for. Nothing waits on wall-clock time. Everything else is `underlying`'s.
    */
  final class HeldGrants(underlying: ApiRuntime[Future])(using ExecutionContext)
      extends ApiRuntime[Future]:
    private val created = new AtomicInteger(0)
    private val holds = new AtomicReference(Map.empty[(Int, Int), Promise[Unit]])
    private val reachedAt = new AtomicReference(Map.empty[(Int, Int), Promise[Unit]])
    private val log = new AtomicReference(Vector.empty[Int])
    private val changes = new AtomicReference(Vector.empty[HeldChange])

    /** A held change: `reached` completes when it is asked for, `gate` lets it be made. */
    final class HeldChange private[HeldGrants] (val matches: (Any, Any) => Boolean):
      private[HeldGrants] val taken = new AtomicBoolean(false)
      private[HeldGrants] val asked = Promise[Unit]()
      val gate: Promise[Unit] = Promise[Unit]()
      def reached: Future[Unit] = asked.future

    def sleep(duration: FiniteDuration): Future[Unit] = underlying.sleep(duration)
    def monotonic: Future[FiniteDuration] = underlying.monotonic
    def loop[S, B](initial: S)(step: S => Future[Either[S, B]]): Future[B] =
      underlying.loop(initial)(step)

    def unsafeCell[A](initial: A): Cell[Future, A] =
      val cell = underlying.unsafeCell(initial)
      new Cell[Future, A]:
        def get: Future[A] = cell.get
        def modify[B](f: A => (A, B)): Future[B] =
          if changes.get.forall(_.taken.get) then cell.modify(f)
          else
            cell.get.flatMap { current =>
              val (next, _) = f(current)
              changes.get.find(c =>
                c.matches(current, next) && c.taken.compareAndSet(false, true)
              ) match
                case Some(change) =>
                  change.asked.success(())
                  change.gate.future.flatMap(_ => cell.modify(f))
                case None => cell.modify(f)
            }

    /** The gate of the `grant`-th permit of the limiter numbered `limiter`. */
    def hold(limiter: Int, grant: Int): Promise[Unit] =
      val gate = Promise[Unit]()
      holds.updateAndGet(_ + ((limiter, grant) -> gate))
      gate

    /** Completes when the `grant`-th permit of the limiter numbered `limiter` is given. */
    def reached(limiter: Int, grant: Int): Future[Unit] = signal(limiter, grant).future

    /** Holds the first later change of a cell from `a` to `b` with `matches(a, b)`. */
    def holdChange(matches: (Any, Any) => Boolean): HeldChange =
      val change = new HeldChange(matches)
      changes.updateAndGet(_ :+ change)
      change

    /** The number of the limiter of each permit given so far, in order. */
    def granted: Vector[Int] = log.get

    private def signal(limiter: Int, grant: Int): Promise[Unit] =
      reachedAt.updateAndGet(m =>
        if m.contains((limiter, grant)) then m else m + ((limiter, grant) -> Promise[Unit]())
      )(limiter -> grant)

    def unsafeLimiter(permits: Int): Limiter[Future] =
      val index = created.incrementAndGet()
      val grants = new AtomicInteger(0)
      val limiter = underlying.unsafeLimiter(permits)
      new Limiter[Future]:
        def withPermit[A](fa: => Future[A]): Future[A] =
          limiter.withPermit {
            val grant = grants.incrementAndGet()
            log.updateAndGet(_ :+ index)
            signal(index, grant).trySuccess(())
            holds.get.get((index, grant)).fold(fa)(gate => gate.future.flatMap(_ => fa))
          }

  /** A `Future` backend that passes each request to `scripted` at once, so that it is recorded as
    * sent, and can hold back the answer to the n-th request until the spec completes a promise.
    * `nextSend` reports a request once `scripted` has recorded and answered it (the scripted
    * backend records inside `F`, after `send` returns), so that a request the spec issues after
    * `nextSend` returned is recorded after it.
    */
  final class Held(scripted: ScriptedBackend[Future])(using ExecutionContext)
      extends Backend[Future]:
    private val sends = new AtomicInteger(0)
    private val gates = new AtomicReference(Map.empty[Int, Promise[Unit]])
    private val entered = new LinkedBlockingQueue[Int]()
    val monad: MonadError[Future] = scripted.monad

    /** The answer to the n-th request (from 1) arrives once the returned promise is completed. */
    def hold(n: Int): Promise[Unit] =
      val gate = Promise[Unit]()
      gates.updateAndGet(_ + (n -> gate))
      gate

    /** The number of the next request handed to this backend, once `scripted` has recorded it. */
    def nextSend(): Int =
      Option(entered.poll(5, TimeUnit.SECONDS)).fold(throw new AssertionError("nothing was sent"))(
        _.intValue
      )

    def send[T](request: GenericRequest[T, Any & Effect[Future]]): Future[Response[T]] =
      val n = sends.incrementAndGet()
      val answer = scripted.send(request)
      answer.onComplete(_ => entered.put(n))
      gates.get.get(n).fold(answer)(gate => answer.flatMap(r => gate.future.map(_ => r)))

    def close(): Future[Unit] = Future.unit
