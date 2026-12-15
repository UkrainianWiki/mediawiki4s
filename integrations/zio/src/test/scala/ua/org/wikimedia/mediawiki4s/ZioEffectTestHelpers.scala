package ua.org.wikimedia.mediawiki4s

import sttp.client4.impl.zio.RIOMonadAsyncError
import _root_.zio.{Runtime, Task, Unsafe, ZIO}

trait ZioEffectTestHelpers {
  implicit private val zioRuntime: Runtime[Any] = Runtime.default

  /** The sttp monad of `Task`, for a scripted backend. */
  val monad: RIOMonadAsyncError[Any] = new RIOMonadAsyncError[Any]

  /** Runs the effect and rethrows its failure; a defect is rethrown too. */
  def run[A](fa: => Task[A]): A =
    Unsafe.unsafe(implicit u => zioRuntime.unsafe.run(fa).getOrThrow())

  /** Runs an effect that cannot fail; a defect surfaces as a thrown FiberFailure. */
  protected def runZIO[A](effect: ZIO[Any, Nothing, A]): A =
    Unsafe.unsafe(implicit u => zioRuntime.unsafe.run(effect).getOrThrowFiberFailure())
}
