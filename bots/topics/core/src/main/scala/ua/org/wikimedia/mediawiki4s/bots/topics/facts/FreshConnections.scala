package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import sttp.capabilities.Effect
import sttp.client4.*
// An sttp backend says what its effect is; the direct style of the bots is `Identity`'s.
import sttp.monad.{IdentityMonad, MonadError} // scalafix:ok DisableSyntax.effectPolymorphism
import sttp.shared.Identity

/** A client that sends each request with a client of its own from `open`, and so over a connection
  * of its own. What [[StatementSource.wikidata]] sends over.
  *
  * On 24 December 2026 Wikidata's query service often sent the answer to a second request on a
  * connection at under 100 KB a second (compressed) and cut it after about 100 s, over HTTP/1.1 and
  * HTTP/2, `curl` too. On a connection of its own the same answer, 21 MB compressed, mostly came
  * whole in less than twenty seconds. An answer on a new connection is cut now and then as well,
  * which a [[StatementSource]] notices.
  */
private[topics] final class FreshConnections(open: () => Backend[Identity])
    extends Backend[Identity]:

  /** Clients of the JDK. */
  def this() = this(() => DefaultSyncBackend())

  override def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
    // The body is read within `send`, so the client can be closed once it returns.
    val backend = open()
    try backend.send(request)
    finally backend.close()

  override def close(): Unit = ()

  // scalafix:off DisableSyntax.effectPolymorphism
  override def monad: MonadError[Identity] = IdentityMonad
  // scalafix:on DisableSyntax.effectPolymorphism
