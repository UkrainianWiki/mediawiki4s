package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.nio.file.{Files, Path}
import java.sql.{Connection, SQLException}

import scala.collection.mutable
import scala.util.Using

class ToolsDbSpec extends AnyFlatSpec with Matchers:

  private val Variables = Map("TOOL_TOOLSDB_USER" -> "s1", "TOOL_TOOLSDB_PASSWORD" -> "p1")
  private val Tunnel = "MEDIAWIKI4S_REPLICA_TUNNEL"
  private val Service = "tools.db.svc.wikimedia.cloud"
  private val NoHome = Path.of("no-such-folder")

  /** The accounts and addresses that connections were asked with. */
  private final class Asked(answer: => Connection):
    val seen: mutable.ArrayBuffer[(String, String, Address)] = mutable.ArrayBuffer.empty

    def open(account: DbAccount): Open = (address, _) =>
      seen += ((account.user, account.password, address))
      answer

  private def silent: FakeJdbc = FakeJdbc(_ => Vector.empty)

  /** Where `env` leads the database `wlx`, and with which account. */
  private def asked(env: Map[String, String], home: Path): (String, String, Address) =
    val asked = Asked(silent.connection)
    ToolsDb.over(env, home, asked.open).dataSource("wlx").getConnection.close()
    asked.seen.toVector match
      case Vector(one) => one
      case other       => fail(s"${other.size} connections")

  /** Runs `f` with a home folder whose `replica.my.cnf` has the account `s2`. */
  private def withHome[A](f: Path => A): A =
    val home = Files.createTempDirectory("toolsdb")
    val file = home.resolve("replica.my.cnf")
    try
      Files.writeString(file, "[client]\nuser=s2\npassword=p2\n")
      f(home)
    finally Vector(file, home).foreach(path => Files.deleteIfExists(path))

  "a tool's database" should "be on ToolsDB, with the account of the environment" in:
    withHome(asked(Variables, _)) shouldBe ("s1", "p1", Address(Service, 3306, "s1__wlx"))

  it should "take the account of replica.my.cnf when the environment has none" in:
    val replicas = Map("TOOL_REPLICA_USER" -> "s9", "TOOL_REPLICA_PASSWORD" -> "p9")

    withHome(asked(replicas, _)) shouldBe ("s2", "p2", Address(Service, 3306, "s2__wlx"))

  it should "be at the tunnel's port toolsdb" in:
    val env = Variables + (Tunnel -> "ukwiki=3307,toolsdb=3310")

    asked(env, NoHome) shouldBe ("s1", "p1", Address("127.0.0.1", 3310, "s1__wlx"))

  it should "name the -L option that the tunnel lacks" in:
    val tools = ToolsDb.fromEnv(Variables + (Tunnel -> "ukwiki=3307"), NoHome)

    the[ReplicaError] thrownBy tools.dataSource("wlx") shouldBe
      ReplicaError.NoPort("toolsdb", s"-L {port}:$Service:3306")

  it should "fail as NoAccount, naming its own variables" in:
    val missing = the[ReplicaError.NoAccount] thrownBy ToolsDb.fromEnv(Map.empty, NoHome)

    missing.getMessage should include("TOOL_TOOLSDB_USER and TOOL_TOOLSDB_PASSWORD")
    val replicas = the[ReplicaError.NoAccount] thrownBy Access.fromEnv(Map.empty, NoHome)
    replicas.getMessage should include("TOOL_REPLICA_USER and TOOL_REPLICA_PASSWORD")

  "a database's name" should "start with the account's" in:
    ToolsDb.fromEnv(Variables, NoHome).databaseName("wlx") shouldBe "s1__wlx"
    ToolsDb.fromEnv(Variables, NoHome).databaseName("Wlx_2026_p") shouldBe "s1__Wlx_2026_p"

  it should "be refused with anything but letters, digits and _, and not be told" in:
    val tools = ToolsDb.fromEnv(Variables, NoHome)
    val refused = Vector("", "x7-y", "x7?user=root", "x7`", "x7 y", "x7/y", "x7\n", "x7ї")

    for name <- refused do
      val named = the[IllegalArgumentException] thrownBy tools.databaseName(name)
      named.getMessage should (not include "x7" and not include "s1")
      an[IllegalArgumentException] should be thrownBy tools.dataSource(name)

  it should "be refused when the account's name could change where it leads" in:
    for user <- Vector("x7/y", "x7?a=b", "x7 y") do
      val tools = ToolsDb.fromEnv(Variables + ("TOOL_TOOLSDB_USER" -> user), NoHome)
      val named = the[IllegalArgumentException] thrownBy tools.dataSource("wlx")
      named.getMessage should not include "x7"

  "a session" should "have utf8mb4 and UTC, and may write" in:
    val jdbc = silent
    val source = ToolsDb.over(Variables, NoHome, _ => (_, _) => jdbc.connection).dataSource("wlx")
    Using.resource(source.getConnection)(_ => ())

    jdbc.prepared shouldBe Vector(
      "SET NAMES utf8mb4",
      "SET SESSION time_zone = '+00:00', net_write_timeout = 600"
    )

  "the account" should "be in no text and no failure" in:
    val refusal = SQLException("Access denied for user 's1' to database 's1__wlx'", "42000", 1044)
    val tools = ToolsDb.over(Variables, NoHome, _ => (_, _) => throw refusal)
    val source = tools.dataSource("wlx")
    val failure = the[SQLException] thrownBy source.getConnection
    val cause = Option(failure.getCause).getOrElse(fail("no cause"))

    source.toString shouldBe s"DataSource($Service:3306/wlx)"
    tools.toString shouldBe "ToolsDb"
    cause shouldBe ReplicaError.Refused("the login", 1044, "42000")
    for text <- Vector(source.toString, failure.toString, cause.toString) do
      text should (not include "s1" and not include "p1")
