package ua.org.wikimedia.mediawiki4s.zio

import scala.concurrent.duration.*

import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.api.Cell
import ua.org.wikimedia.mediawiki4s.api.Continuation
import ua.org.wikimedia.mediawiki4s.api.Limiter
import ua.org.wikimedia.mediawiki4s.api.Pager
import zio.Chunk
import zio.Clock
import zio.Duration
import zio.Ref
import zio.Semaphore
import zio.Task
import zio.Unsafe
import zio.ZIO
import zio.stream.ZStream

/** ZIO and ZIO Streams support: `import ua.org.wikimedia.mediawiki4s.zio.syntax.{*, given}`. */
object syntax:

  /** Sleeps and reads time through ZIO's `Clock`, so `TestClock` can drive it. */
  given zioApiRuntime: ApiRuntime[Task] = new ApiRuntime[Task]:
    def sleep(duration: FiniteDuration): Task[Unit] = ZIO.sleep(Duration.fromScala(duration))

    def monotonic: Task[FiniteDuration] = Clock.nanoTime.map(_.nanos)

    // Ref.unsafe.make allocates the reference and runs nothing
    def unsafeCell[A](initial: A): Cell[Task, A] =
      val ref = Unsafe.unsafe(implicit u => Ref.unsafe.make(initial))
      new Cell[Task, A]:
        def get: Task[A] = ref.get
        def modify[B](f: A => (A, B)): Task[B] = ref.modify(f(_).swap) // ZIO's is A => (B, A)

    // Semaphore.unsafe.make allocates the semaphore's state and runs nothing
    def unsafeLimiter(permits: Int): Limiter[Task] =
      val semaphore = Unsafe.unsafe(implicit u => Semaphore.unsafe.make(permits.toLong))
      new Limiter[Task]:
        // the permit is released on success, failure and interruption
        def withPermit[A](fa: => Task[A]): Task[A] = semaphore.withPermit(ZIO.suspend(fa))

    // ZIO.iterate runs on the runtime's own while-loop; it stops only at a Right
    def loop[S, B](initial: S)(step: S => Task[Either[S, B]]): Task[B] =
      ZIO
        .iterate(Left(initial): Either[S, B])(_.isLeft) {
          case Left(state) => ZIO.suspend(step(state))
          case done        => ZIO.succeed(done)
        }
        .map(_.toOption.get)

  extension [A](pager: Pager[Task, A])
    /** The pager's items, one chunk per response. Nothing is requested until the stream runs, and
      * the next response only once the previous chunk is consumed.
      */
    def zstream: ZStream[Any, Throwable, A] =
      ZStream.paginateChunkZIO(Option.empty[Continuation]) { continuation =>
        // ZIO.suspend keeps a throw while building the request a typed failure, not a defect
        ZIO.suspend(pager.step(continuation)).map { batch =>
          (Chunk.fromIterable(batch.items), batch.next.map(Some(_)))
        }
      }
