package ua.org.wikimedia.mediawiki4s.api

import java.util.concurrent.CompletableFuture
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec
import scala.collection.immutable.Queue
import scala.concurrent.ExecutionContext
import scala.concurrent.Future
import scala.concurrent.Promise
import scala.concurrent.duration.*

import sttp.shared.Identity

/** What the pipeline needs beyond sttp's `MonadError`: time, a mutable cell, permits and a
  * stack-safe loop. `core` ships instances for `Identity` and `Future`; effect-library modules
  * supply their own.
  */
trait ApiRuntime[F[_]]:
  def sleep(duration: FiniteDuration): F[Unit]
  def monotonic: F[FiniteDuration] // for write pacing
  def unsafeCell[A](initial: A): Cell[F, A] // allocation only, no I/O
  def unsafeLimiter(permits: Int): Limiter[F]
  def loop[S, B](initial: S)(step: S => F[Either[S, B]]): F[B] // stack-safe

  /** Whether a call is cancelled by interrupting the thread that runs it, as on the blocking
    * runtime, where a call runs on its caller's thread. Then a failure that comes while that
    * thread's interrupt flag is set ends a call being cancelled: it is not retried, and a token
    * fetch that fails so is not shared with other callers. `false` by default: an effect runtime
    * cancels without interrupting threads, and a pool thread's flag says nothing about the call
    * running on it. A failure that an interrupt caused (an `InterruptedException` in its cause
    * chain) ends a cancelled call on every runtime.
    */
  def cancelsByInterrupt: Boolean = false

/** A mutable reference. `modify` may run `f` more than once under contention, so `f` is pure. */
trait Cell[F[_], A]:
  def get: F[A]
  def modify[B](f: A => (A, B)): F[B]

/** Bounds how many effects run at once; the permit is released when the effect succeeds or fails.
  */
trait Limiter[F[_]]:
  def withPermit[A](fa: => F[A]): F[A]

object ApiRuntime:

  /** A compare-and-set cell, shared by the instances that need no more than `AtomicReference`. */
  private final class AtomicCell[F[_], A](initial: A, lift: (=> Any) => Any) extends Cell[F, A]:
    private val ref = new AtomicReference[A](initial)
    def get: F[A] = lift(ref.get).asInstanceOf[F[A]]
    def modify[B](f: A => (A, B)): F[B] = lift {
      @tailrec def go(): B =
        val current = ref.get
        val (next, result) = f(current)
        if ref.compareAndSet(current, next) then result else go()
      go()
    }.asInstanceOf[F[B]]

  /** Blocks the calling thread; for the synchronous backend. */
  given identityRuntime: ApiRuntime[Identity] = new ApiRuntime[Identity]:
    override def cancelsByInterrupt: Boolean = true

    def sleep(duration: FiniteDuration): Identity[Unit] =
      if duration > Duration.Zero then
        Thread.sleep(duration.toMillis, (duration.toNanos % 1000000L).toInt)

    def monotonic: Identity[FiniteDuration] = System.nanoTime().nanos

    def unsafeCell[A](initial: A): Cell[Identity, A] =
      new AtomicCell[Identity, A](initial, a => a)

    def unsafeLimiter(permits: Int): Limiter[Identity] =
      val semaphore = new Semaphore(permits, true)
      new Limiter[Identity]:
        def withPermit[A](fa: => Identity[A]): Identity[A] =
          semaphore.acquire()
          try fa
          finally semaphore.release()

    def loop[S, B](initial: S)(step: S => Identity[Either[S, B]]): Identity[B] =
      var state = initial
      var result: Option[B] = None
      while result.isEmpty do
        step(state) match
          case Left(next) => state = next
          case Right(b)   => result = Some(b)
      result.get

  /** Never blocks a thread: sleeping and waiting for a permit complete promises. */
  given futureRuntime(using ec: ExecutionContext): ApiRuntime[Future] =
    new ApiRuntime[Future]:
      def sleep(duration: FiniteDuration): Future[Unit] =
        if duration <= Duration.Zero then Future.unit
        else
          val promise = Promise[Unit]()
          CompletableFuture
            .delayedExecutor(duration.toNanos, TimeUnit.NANOSECONDS, r => ec.execute(r))
            .execute(() => promise.success(()))
          promise.future

      def monotonic: Future[FiniteDuration] = Future.successful(System.nanoTime().nanos)

      def unsafeCell[A](initial: A): Cell[Future, A] =
        new AtomicCell[Future, A](initial, a => Future.fromTry(scala.util.Try(a)))

      def unsafeLimiter(permits: Int): Limiter[Future] = new FutureLimiter(permits)

      def loop[S, B](initial: S)(step: S => Future[Either[S, B]]): Future[B] =
        Future.unit.flatMap(_ => step(initial)).flatMap {
          case Left(next) => loop(next)(step)
          case Right(b)   => Future.successful(b)
        }

  /** Fair: waiters are served in arrival order, and a released permit is handed straight to the
    * first waiter, so a newcomer cannot overtake it.
    */
  private final class FutureLimiter(permits: Int)(using ExecutionContext) extends Limiter[Future]:
    private final case class State(available: Int, waiting: Queue[Promise[Unit]])
    private val state = new AtomicReference(State(permits, Queue.empty))

    @tailrec private def acquire(): Future[Unit] =
      val current = state.get
      if current.available > 0 then
        if state.compareAndSet(current, current.copy(available = current.available - 1)) then
          Future.unit
        else acquire()
      else
        val promise = Promise[Unit]()
        if state.compareAndSet(current, current.copy(waiting = current.waiting.enqueue(promise)))
        then promise.future
        else acquire()

    @tailrec private def release(): Unit =
      val current = state.get
      current.waiting.dequeueOption match
        case Some((next, rest)) =>
          if state.compareAndSet(current, current.copy(waiting = rest)) then next.success(())
          else release()
        case None =>
          if !state.compareAndSet(current, current.copy(available = current.available + 1)) then
            release()

    def withPermit[A](fa: => Future[A]): Future[A] =
      acquire().flatMap { _ =>
        Future.unit.flatMap(_ => fa).transform { result =>
          release()
          result
        }
      }
