package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.nio.file.Path

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.replicas.Access

class ReplicaChoiceSpec extends AnyFlatSpec with Matchers with InputFiles:

  private val Tunnel = "MEDIAWIKI4S_REPLICA_TUNNEL" -> "ukwiki=3307"
  private val Variables =
    Map("TOOL_REPLICA_USER" -> "s1", "TOOL_REPLICA_PASSWORD" -> "example")
  private val Account = Seq("[client]", "user=s1", "password=example")

  private def choice(
      env: Map[String, String],
      home: Path = folder(),
      mounted: Path = folder().resolve("nothing")
  ) = ReplicaChoice.of(env, home, mounted)

  private def withAccount(): Path =
    val home = folder()
    write(home.resolve("replica.my.cnf"), Account): Unit
    home

  "The replicas" should "be read through the tunnel that is described" in {
    val access = choice(Variables + Tunnel).toOption.flatten.get
    access should matchPattern { case Access.Tunnel(_, _) => }
    ReplicaChoice.line(access) should endWith("from the wikis' replicas through the tunnel")
  }

  they should "be read directly on Toolforge, in a job and on a login host" in {
    val job = choice(Variables + ("TOOL_DATA_DIR" -> "/example"))
    val host = choice(Map.empty, withAccount(), folder())
    for found <- Vector(job, host) do
      found should matchPattern { case Right(Some(Access.Toolforge(_))) => }
  }

  they should "not be read elsewhere, with an account or without" in {
    choice(Map.empty) shouldBe Right(None)
    choice(Map.empty, withAccount()) shouldBe Right(None)
    // Somebody whose tunnel is closed now.
    choice(Variables) shouldBe Right(None)
    choice(Map("MEDIAWIKI4S_REPLICA_TUNNEL" -> "")) shouldBe Right(None)
  }

  they should "not be read on Toolforge without an account" in {
    choice(Map.empty, mounted = folder()) shouldBe Right(None)
  }

  "A tunnel" should "be refused when it does not read or has no account" in {
    val unread = choice(Variables + ("MEDIAWIKI4S_REPLICA_TUNNEL" -> "ukwiki"))
    unread.left.toOption.get should startWith("MEDIAWIKI4S_REPLICA_TUNNEL does not read")
    val alone = choice(Map(Tunnel))
    alone.left.toOption.get should startWith("no account found")
    for found <- Vector(unread, alone) do
      found.left.toOption.get should endWith("run with --no-replicas to ask the wikis' API instead")
  }
