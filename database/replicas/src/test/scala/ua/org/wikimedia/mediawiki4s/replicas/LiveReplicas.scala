package ua.org.wikimedia.mediawiki4s.replicas

import java.io.IOException
import java.net.{InetAddress, ServerSocket}
import java.nio.file.Path

import scala.util.Using

/** Whether Wikimedia's own replicas can be asked through a tunnel. */
object LiveReplicas:

  private val Tunnel = "MEDIAWIKI4S_REPLICA_TUNNEL"

  /** What `env` and `home` lack for asking `hosts`, `None` when it is all there. The account is
    * looked for last, so none is read without a tunnel. `open` tells whether something listens on a
    * local port.
    */
  def missing(
      hosts: Vector[String],
      env: Map[String, String],
      home: Path,
      open: Int => Boolean
  ): Option[String] =
    try
      Access.tunnel(env) match
        case None        => Some(s"$Tunnel is not set")
        case Some(ports) =>
          hosts
            .flatMap(host => withoutPort(host, ports.get(host), open))
            .headOption
            .orElse(withoutAccount(env, home))
    catch case e: IllegalArgumentException => Some(e.getMessage)

  private def withoutPort(
      host: String,
      port: Option[Int],
      open: Int => Boolean
  ): Option[String] =
    port.fold(Some(s"$Tunnel has no port for $host"))(number =>
      Option.unless(open(number))(
        s"nothing listens on the local port $number for $host: open the tunnel"
      )
    )

  private def withoutAccount(env: Map[String, String], home: Path): Option[String] =
    try
      Access.fromEnv(env, home): Unit
      None
    catch case e: ReplicaError.NoAccount => Some(e.getMessage)

  /** Whether something listens on the local `port`: it cannot then be opened once more. Nothing
    * connects to it, since a connection would go on through the tunnel to the server.
    */
  def listening(port: Int): Boolean =
    try Using.resource(ServerSocket(port, 1, InetAddress.getLoopbackAddress))(_ => false)
    catch case _: IOException => true
