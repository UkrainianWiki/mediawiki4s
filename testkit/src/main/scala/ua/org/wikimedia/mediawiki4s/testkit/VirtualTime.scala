package ua.org.wikimedia.mediawiki4s.testkit

import scala.concurrent.duration.*

import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.api.Cell
import ua.org.wikimedia.mediawiki4s.api.Limiter

/** A runtime whose sleeps return at once. Each sleep is recorded in `slept` and advances
  * `monotonic`, which starts at zero; like the real runtimes, a sleep of zero or less is no sleep.
  * Cells, limiters, `loop` and `cancelsByInterrupt` come from the underlying runtime.
  */
final class VirtualTime[F[_]] private (underlying: ApiRuntime[F]) extends ApiRuntime[F]:
  private val sleeps: Cell[F, Vector[FiniteDuration]] = underlying.unsafeCell(Vector.empty)

  def slept: F[Vector[FiniteDuration]] = sleeps.get

  def sleep(duration: FiniteDuration): F[Unit] =
    sleeps.modify(s => (if duration > Duration.Zero then s :+ duration else s, ()))

  def monotonic: F[FiniteDuration] =
    sleeps.modify(s => (s, s.foldLeft(Duration.Zero)(_ + _)))

  def unsafeCell[A](initial: A): Cell[F, A] = underlying.unsafeCell(initial)

  def unsafeLimiter(permits: Int): Limiter[F] = underlying.unsafeLimiter(permits)

  def loop[S, B](initial: S)(step: S => F[Either[S, B]]): F[B] = underlying.loop(initial)(step)

  override def cancelsByInterrupt: Boolean = underlying.cancelsByInterrupt

object VirtualTime:
  def apply[F[_]](using underlying: ApiRuntime[F]): VirtualTime[F] = new VirtualTime(underlying)
