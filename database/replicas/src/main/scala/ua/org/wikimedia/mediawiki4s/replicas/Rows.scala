package ua.org.wikimedia.mediawiki4s.replicas

import java.util.concurrent.atomic.AtomicReference

import scala.collection.mutable

/** The rows of an answer. Nothing is asked until a method reads them, and each call asks again, so
  * two calls may see different data. The rows are given on the caller's thread as they come, and a
  * failure of the caller's function ends the answer and reaches the caller as it is.
  *
  *   - '''Order''' is not promised: a long list goes out in parts. Sort where it matters.
  *   - '''What was not found''' is not told: a page or an account of the asked list that does not
  *     exist only has no rows here. The lookups that give a `Map` show it.
  *   - '''Slow work''' belongs after the lookup, on a batch collected first: the connection is open
  *     until the last row, and the server gives up on a caller that does not read for 10 minutes
  *     ([[ReplicaError.Lost]]).
  *   - '''Another lookup''' for a row, inside `foreach`, is for the same thread only; see
  *     [[Replicas]].
  *
  * @param run
  *   asks, gives each row to the step until it answers `false`, and counts the rows given
  */
final class Rows[A] private[replicas] (run: (A => Boolean) => Long):

  /** Gives every row to `use`; the number of rows. */
  def foreach(use: A => Unit): Long =
    run: row =>
      use(row)
      true

  /** Every row added to `zero`, in the order they come. */
  def foldLeft[B](zero: B)(add: (B, A) => B): B =
    val sum = AtomicReference(zero)
    foreach(row => sum.set(add(sum.get, row))): Unit
    sum.get

  /** The first `n` rows, or all when there are fewer; no row after them is read. */
  def take(n: Int): Vector[A] =
    if n <= 0 then Vector.empty
    else
      val taken = mutable.ArrayBuffer.empty[A]
      run: row =>
        taken += row
        taken.size < n
      : Unit
      taken.toVector

  /** All the rows, in memory. */
  def toVector: Vector[A] = foldLeft(Vector.newBuilder[A])(_ += _).result()

  /** The rows, each as `f` gives it. */
  def map[B](f: A => B): Rows[B] = Rows(step => run(row => step(f(row))))
