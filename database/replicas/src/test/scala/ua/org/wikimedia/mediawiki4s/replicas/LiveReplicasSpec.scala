package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.net.{InetAddress, ServerSocket}
import java.nio.file.Files

class LiveReplicasSpec extends AnyFlatSpec with Matchers:

  private val home = Files.createTempDirectory("mediawiki4s-no-account")
  private val hosts = Vector("ukwiki", "commonswiki")
  private val tunnel = Map("MEDIAWIKI4S_REPLICA_TUNNEL" -> "ukwiki=3307,commonswiki=3308")
  private val account =
    Map("TOOL_REPLICA_USER" -> "example", "TOOL_REPLICA_PASSWORD" -> "example-password")

  private def missing(env: Map[String, String], open: Int => Boolean): Option[String] =
    LiveReplicas.missing(hosts, env, home, open)

  "What a live run lacks" should "be nothing with a tunnel and an account" in {
    missing(tunnel ++ account, _ => true) shouldBe None
  }

  it should "be the tunnel's variable first" in {
    missing(account, _ => true) shouldBe Some("MEDIAWIKI4S_REPLICA_TUNNEL is not set")
  }

  it should "be a host without a port" in {
    missing(Map("MEDIAWIKI4S_REPLICA_TUNNEL" -> "ukwiki=3307") ++ account, _ => true) shouldBe
      Some("MEDIAWIKI4S_REPLICA_TUNNEL has no port for commonswiki")
  }

  it should "be a variable that does not read" in {
    missing(Map("MEDIAWIKI4S_REPLICA_TUNNEL" -> "ukwiki") ++ account, _ => true).get should
      startWith("MEDIAWIKI4S_REPLICA_TUNNEL does not read")
  }

  it should "be a port on which nothing listens" in {
    missing(tunnel ++ account, _ != 3308) shouldBe
      Some("nothing listens on the local port 3308 for commonswiki: open the tunnel")
  }

  it should "be the account, by the names of its variables" in {
    missing(tunnel, _ => true).get should
      (include("TOOL_REPLICA_USER") and include("TOOL_REPLICA_PASSWORD"))
  }

  "A local port" should "be known to be in use without a connection to it" in {
    val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress)
    try LiveReplicas.listening(server.getLocalPort) shouldBe true
    finally server.close()
  }

  it should "be known to be free" in {
    // Another program may take a port between its closing and the question, hence several.
    Iterator.continually(freed()).take(10).exists(port => !LiveReplicas.listening(port)) shouldBe
      true
  }

  /** A port that was open a moment ago. */
  private def freed(): Int =
    val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress)
    try server.getLocalPort
    finally server.close()
