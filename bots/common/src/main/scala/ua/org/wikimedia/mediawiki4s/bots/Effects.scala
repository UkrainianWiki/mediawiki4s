package ua.org.wikimedia.mediawiki4s.bots

import sttp.monad.MonadError
import sttp.monad.syntax.*

/** Helpers over an effect `F` with a `MonadError[F]`, which the bots' ports run in. */
object Effects:

  /** `f` on each element, one after another, each started once the one before has ended; the
    * results in the order of `xs`.
    */
  def each[F[_], A, B](xs: Seq[A])(f: A => F[B])(using m: MonadError[F]): F[Vector[B]] =
    xs.foldLeft(m.unit(Vector.empty[B])) { (acc, x) =>
      for
        done <- acc
        next <- f(x)
      yield done :+ next
    }
