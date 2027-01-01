package ua.org.wikimedia.mediawiki4s.api

import java.util.Locale

import sttp.model.Uri

/** Names the wiki at `endpoint` in the continuations that its pagers hand out, and refuses those
  * that name another: the address is under [[WikiMark.Key]], in the spelling of
  * [[WikiMark.canonical]].
  */
private[mediawiki4s] final class WikiMark(endpoint: Uri):
  import WikiMark.{canonical, without, Key}

  private val address = canonical(endpoint).toString

  def marked(continuation: Continuation): Continuation =
    Continuation(continuation.params + (Key -> address))

  /** `continuation` without the key. One that names another wiki is an error, which names both; one
    * without the key, as a server's own `continue` object, is taken as it is.
    */
  def opened(continuation: Continuation): Either[IllegalArgumentException, Continuation] =
    continuation.params.get(Key).filter(_ != address) match
      case Some(other) =>
        Left(
          IllegalArgumentException(
            s"$Key=$other: the continuation is of another wiki, not of this one ($address)"
          )
        )
      case None => Right(without(continuation))

private[mediawiki4s] object WikiMark:

  /** The continuation key that holds the wiki's address; it is never sent to the server. */
  val Key: String = "mediawiki4s-wiki"

  /** The default port of each scheme, which an address may name or leave out. */
  private val DefaultPorts = Map("https" -> 443, "http" -> 80)

  /** `endpoint` with its scheme and host in lower case, without a default port, a fragment or user
    * info, so the spellings of one address name one wiki; http and https, another port or another
    * path stay other wikis. A query in the address is kept, so it is in every continuation: an
    * endpoint should hold no secret there.
    */
  def canonical(endpoint: Uri): Uri =
    val scheme = endpoint.scheme.map(_.toLowerCase(Locale.ROOT))
    val lowered = endpoint.host.fold(endpoint)(host => endpoint.host(host.toLowerCase(Locale.ROOT)))
    val port = endpoint.port.filterNot(port => scheme.flatMap(DefaultPorts.get).contains(port))
    lowered.scheme(scheme).port(port).fragment(None).userInfo(None)

  /** `continuation` less [[Key]], whichever wiki it names. */
  def without(continuation: Continuation): Continuation = Continuation(continuation.params - Key)
