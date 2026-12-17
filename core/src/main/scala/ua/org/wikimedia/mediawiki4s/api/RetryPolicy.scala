package ua.org.wikimedia.mediawiki4s.api

import scala.annotation.tailrec
import scala.concurrent.duration.*

/** How a request is retried: `maxAttempts` in all, waits doubling from `initialDelay` up to
  * `maxDelay`, and at least `lagFloor` after a `maxlag` refusal.
  */
final case class RetryPolicy(
    maxAttempts: Int = RetryPolicy.DefaultMaxAttempts,
    initialDelay: FiniteDuration = RetryPolicy.DefaultInitialDelay,
    maxDelay: FiniteDuration = RetryPolicy.DefaultMaxDelay,
    lagFloor: FiniteDuration = RetryPolicy.DefaultLagFloor
):
  require(maxAttempts >= 1, s"maxAttempts must be at least 1: $maxAttempts")

  /** The wait after `failedAttempts` failures: `initialDelay * 2^(failedAttempts - 1)`, at most
    * `maxDelay`.
    */
  def backoff(failedAttempts: Int): FiniteDuration =
    @tailrec def go(delay: FiniteDuration, n: Int): FiniteDuration =
      if n > 0 && delay < maxDelay then
        go(
          if delay > maxDelay / RetryPolicy.Growth then maxDelay else delay * RetryPolicy.Growth,
          n - 1
        )
      else if delay > maxDelay then maxDelay
      else delay
    go(initialDelay, failedAttempts - 1)

object RetryPolicy:

  private val DefaultMaxAttempts = 10

  private val DefaultInitialDelay = 5.seconds

  private val DefaultMaxDelay = 120.seconds

  private val DefaultLagFloor = 5.seconds

  /** Each wait doubles the one before. */
  private val Growth = 2
