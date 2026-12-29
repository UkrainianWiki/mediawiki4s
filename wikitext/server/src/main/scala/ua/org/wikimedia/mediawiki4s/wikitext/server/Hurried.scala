package ua.org.wikimedia.mediawiki4s.wikitext.server

import scala.concurrent.duration.FiniteDuration

import sttp.capabilities.Effect
import sttp.client4.wrappers.DelegateBackend
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.shared.Identity

/** Sends requests by `backend`, each of which fails when its answer does not come `within` that
  * time.
  */
final private[server] class Hurried(backend: Backend[Identity], within: FiniteDuration)
    extends DelegateBackend[Identity, Any](backend)
    with Backend[Identity]:

  def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
    backend.send(request.readTimeout(within))
