package ua.org.wikimedia.mediawiki4s.cats

import scala.concurrent.duration.FiniteDuration

import _root_.cats.Functor
import _root_.cats.effect.Async
import _root_.cats.effect.Ref
import _root_.cats.effect.SyncIO
import _root_.cats.effect.std.Semaphore
import fs2.Chunk
import fs2.Stream
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.api.Cell
import ua.org.wikimedia.mediawiki4s.api.Continuation
import ua.org.wikimedia.mediawiki4s.api.Limiter
import ua.org.wikimedia.mediawiki4s.api.Pager

/** cats-effect and fs2 support: `import ua.org.wikimedia.mediawiki4s.cats.syntax.{*, given}`. */
object syntax:

  /** Sleeps and reads time on `F`'s own clock, so `TestControl` can drive it. */
  given catsApiRuntime[F[_]](using F: Async[F]): ApiRuntime[F] = new ApiRuntime[F]:
    def sleep(duration: FiniteDuration): F[Unit] = F.sleep(duration)

    def monotonic: F[FiniteDuration] = F.monotonic

    // Ref.unsafe allocates the reference and runs nothing
    def unsafeCell[A](initial: A): Cell[F, A] =
      val ref = Ref.unsafe[F, A](initial)
      new Cell[F, A]:
        def get: F[A] = ref.get
        def modify[B](f: A => (A, B)): F[B] = ref.modify(f)

    // Semaphore.in runs in SyncIO, which only allocates the semaphore's state reference
    def unsafeLimiter(permits: Int): Limiter[F] =
      val semaphore = Semaphore.in[SyncIO, F](permits.toLong).unsafeRunSync()
      new Limiter[F]:
        // the permit is released on success, failure and cancellation
        def withPermit[A](fa: => F[A]): F[A] = semaphore.permit.surround(F.defer(fa))

    def loop[S, B](initial: S)(step: S => F[Either[S, B]]): F[B] =
      F.tailRecM(initial)(state => F.defer(step(state)))

  extension [F[_], A](pager: Pager[F, A])
    /** The pager's items, one chunk per response. Nothing is requested until the stream runs, and
      * the next response only once the previous chunk is consumed.
      */
    def stream(using F: Functor[F]): Stream[F, A] =
      Stream.suspend(
        Stream.unfoldChunkLoopEval[F, Option[Continuation], A](None) { continuation =>
          F.map(pager.step(continuation)) { batch =>
            (Chunk.from(batch.items), batch.next.map(Some(_)))
          }
        }
      )
