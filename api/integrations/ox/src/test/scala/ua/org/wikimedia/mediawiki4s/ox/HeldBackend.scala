package ua.org.wikimedia.mediawiki4s.ox

import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.testkit.ScriptedBackend

/** Answers from `underlying`, but holds the reply to each of the first `holdFirst` requests: the
  * request reaches the script (it is recorded in `sent`), `entered` is counted down, and the reply
  * waits for `release`. The wait is `CountDownLatch.await`, which an interrupt ends with an
  * `InterruptedException`, as a real backend's blocking read does.
  */
final class HeldBackend(underlying: ScriptedBackend[Identity], holdFirst: Int)
    extends Backend[Identity]:
  val entered = new CountDownLatch(holdFirst)
  val release = new CountDownLatch(1)
  private val requests = new AtomicInteger(0)

  val monad: MonadError[Identity] = underlying.monad

  def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
    val response = underlying.send(request)
    if requests.incrementAndGet() <= holdFirst then
      entered.countDown()
      release.await()
    response

  def close(): Unit = ()
