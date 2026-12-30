package ua.org.wikimedia.mediawiki4s

import _root_.cats.effect.IO
import _root_.cats.effect.unsafe.implicits.global
import sttp.client4.impl.cats.CatsMonadAsyncError

trait CatsEffectTestHelpers {
  implicit val ioRuntime: _root_.cats.effect.unsafe.IORuntime = global

  /** The sttp monad of `IO`, for a scripted backend. */
  val monad: CatsMonadAsyncError[IO] = new CatsMonadAsyncError[IO]

  /** Runs the effect and rethrows its failure. */
  def run[A](fa: => IO[A]): A = fa.unsafeRunSync()
}
