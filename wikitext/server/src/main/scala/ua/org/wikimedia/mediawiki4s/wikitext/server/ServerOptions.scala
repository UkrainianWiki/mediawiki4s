package ua.org.wikimedia.mediawiki4s.wikitext.server

import scala.concurrent.duration.FiniteDuration

/** How an [[ApiServer]] listens and how much it takes on.
  *
  * @param address
  *   the address to listen on, `127.0.0.1` for this computer alone
  * @param port
  *   0 for one that the system picks
  * @param hosts
  *   the names, without a port, by which the server may be called; any other `Host` is refused, so
  *   that a site cannot reach it by a name of its own that leads here
  * @param origins
  *   the sites whose pages may ask, such as `https://uk.wikipedia.org`
  * @param atOnce
  *   how many requests are answered at the same time
  * @param waiting
  *   how many more may wait for that
  * @param within
  *   how long a request may take, its waiting included
  * @param idle
  *   how long a client may send and take nothing while a request or an answer is under way
  * @param room
  *   how many bytes of bodies are held at the same time; a request for which there is no room left
  *   is refused
  */
final case class ServerOptions(
    address: String,
    port: Int,
    hosts: Set[String],
    origins: Origins,
    atOnce: Int,
    waiting: Int,
    within: FiniteDuration,
    idle: FiniteDuration,
    room: Int
)

/** The sites whose pages a browser lets read the answers. */
enum Origins:
  case All
  case Only(sites: Set[String])

  def allow(origin: String): Boolean = this match
    case All         => true
    case Only(sites) => sites(origin)
