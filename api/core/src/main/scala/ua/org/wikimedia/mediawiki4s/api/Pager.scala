package ua.org.wikimedia.mediawiki4s.api

import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{ApiMessage, DecodeError}

/** One response's worth of items, and where to continue from, if anywhere. */
final case class Batch[+A](
    items: Vector[A],
    next: Option[Continuation],
    warnings: List[ApiMessage]
)

/** The only continuation loop of the library: every other way to read all of a result is built on
  * `step`.
  *
  * The position in the result is the whole `continue` object of an answer: the next request is the
  * first one with every key of it set, and no key is read or named here (`ApiResponse.next` has the
  * older `query-continue`). The pagers of `wiki.query` add a key of their own, the place in the
  * page set, which is never sent, so their position may hold it alone. To a caller a
  * [[Continuation]] is opaque: it is given back whole. The loop is stack-safe for every `F`.
  *
  * A continuation that a pager of a `Wiki` hands out also names its wiki, by the address of its
  * API, so it can be stored: an equal pager of any `Wiki` of that address goes on from it, and one
  * of another wiki refuses it.
  */
trait Pager[F[_], A]:

  /** One step, from the start or from a continuation: one request, but for `pages` and `batches` of
    * `wiki.query`, whose step sends as many as a batch takes to be complete. An answer whose
    * continuation is the one it was asked with does not advance and fails with `DecodeError`. A
    * continuation of another wiki fails with `IllegalArgumentException` inside `F`, before a
    * request is sent.
    */
  def step(continuation: Option[Continuation]): F[Batch[A]]
  def all: F[Vector[A]] // stack-safe for every F
  def take(n: Int): F[Vector[A]] // stops requesting once n items are held
  def foldLeft[B](zero: B)(f: (B, A) => B): F[B]
  def map[B](f: A => B): Pager[F, B]

object Pager:

  private[mediawiki4s] def fromStep[F[_], A](monad: MonadError[F], runtime: ApiRuntime[F])(
      step: Option[Continuation] => F[Batch[A]]
  ): Pager[F, A] =
    new Impl(monad, runtime, step)

  private final class Impl[F[_], A](
      monad: MonadError[F],
      runtime: ApiRuntime[F],
      run: Option[Continuation] => F[Batch[A]]
  ) extends Pager[F, A]:

    def step(continuation: Option[Continuation]): F[Batch[A]] =
      monad.suspend {
        monad.flatMap(run(continuation)) { batch =>
          if batch.next.isDefined && batch.next == continuation then
            monad.error(
              DecodeError(
                "the continuation does not advance",
                new IllegalStateException(s"continue=${batch.next.get.params}")
              )
            )
          else monad.unit(batch)
        }
      }

    /** Runs batches until `done` is satisfied or the result ends; `acc` is the state so far. */
    private def drive[B](zero: B)(add: (B, Vector[A]) => B)(done: B => Boolean): F[B] =
      runtime.loop[(Option[Continuation], B), B]((None, zero)) { case (continuation, acc) =>
        monad.map(step(continuation)) { batch =>
          val updated = add(acc, batch.items)
          batch.next match
            case Some(next) if !done(updated) => Left((Some(next), updated))
            case _                            => Right(updated)
        }
      }

    def all: F[Vector[A]] = drive(Vector.empty[A])(_ ++ _)(_ => false)

    def take(n: Int): F[Vector[A]] =
      if n <= 0 then monad.unit(Vector.empty)
      else monad.map(drive(Vector.empty[A])(_ ++ _)(_.size >= n))(_.take(n))

    def foldLeft[B](zero: B)(f: (B, A) => B): F[B] =
      drive(zero)((acc, items) => items.foldLeft(acc)(f))(_ => false)

    def map[B](f: A => B): Pager[F, B] =
      new Impl[F, B](monad, runtime, c => monad.map(step(c))(b => b.copy(items = b.items.map(f))))

  extension [A](pager: Pager[Identity, A])
    /** Requests the next batch only when the previous one is used up. */
    def iterator: Iterator[A] =
      // The state is the continuation of the next step, `None` once a batch had no next.
      val items = Iterator
        .unfold(Option(Option.empty[Continuation])) {
          case None               => None
          case Some(continuation) =>
            val batch = pager.step(continuation)
            Some((batch.items, batch.next.map(Some(_))))
        }
        .flatten
      new Iterator[A]:
        def hasNext: Boolean = items.hasNext

        def next(): A =
          if hasNext then items.next() else throw new NoSuchElementException("end of pager")
