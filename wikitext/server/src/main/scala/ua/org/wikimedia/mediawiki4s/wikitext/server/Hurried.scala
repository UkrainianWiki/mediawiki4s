package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.util.concurrent.{ExecutionException, FutureTask, TimeUnit, TimeoutException}

import scala.concurrent.duration.FiniteDuration

import sttp.capabilities.Effect
import sttp.client4.wrappers.DelegateBackend
import sttp.client4.{Backend, GenericRequest, Response, SttpClientException}
import sttp.shared.Identity

/** Sends requests by `backend`, each of which fails when its answer is not here whole `within` that
  * time.
  */
final private[server] class Hurried(backend: Backend[Identity], within: FiniteDuration)
    extends DelegateBackend[Identity, Any](backend)
    with Backend[Identity]:

  def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
    // The client's own limit ends when the answer begins, so a thread of its own reads the answer
    val task = FutureTask[Response[T]](() => backend.send(request.readTimeout(within)))
    Thread.ofVirtual().start(task): Unit
    try task.get(within.toMillis, TimeUnit.MILLISECONDS)
    catch
      case error: ExecutionException => throw error.getCause
      case error: TimeoutException   => throw SttpClientException.TimeoutException(request, error)
    finally task.cancel(true): Unit
