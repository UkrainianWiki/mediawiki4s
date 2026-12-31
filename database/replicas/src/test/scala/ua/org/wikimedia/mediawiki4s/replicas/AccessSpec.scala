package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.nio.file.{Files, Path}
import java.util.Comparator

import scala.collection.mutable
import scala.util.Using

class AccessSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val account = Map("TOOL_REPLICA_USER" -> "s1", "TOOL_REPLICA_PASSWORD" -> "p1")

  private val folders = mutable.ArrayBuffer.empty[Path]

  private def folder(): Path =
    val made = Files.createTempDirectory("replicas-access")
    folders += made
    made

  override def afterAll(): Unit =
    for made <- folders do
      Using.resource(Files.walk(made)): paths =>
        paths.sorted(Comparator.reverseOrder[Path]).forEach(Files.delete(_))

  private def withFile(text: String): Path =
    val home = folder()
    Files.writeString(home.resolve("replica.my.cnf"), text): Unit
    home

  private def found(access: Access): (String, String) = access match
    case Access.Toolforge(account) => (account.user, account.password)
    case other                     => fail(other.toString)

  "fromEnv" should "be Toolforge with the account of the environment" in:
    found(Access.fromEnv(account, folder())) shouldBe ("s1", "p1")

  it should "read replica.my.cnf of $TOOL_DATA_DIR, then of the home folder" in:
    val data = withFile("[client]\nuser = 's2'\npassword=\"p#2\"\n")
    val home = withFile("# made up\n[mysql]\nuser=s9\n\n[client]\nuser=s3\npassword = p3\n")
    val named = Map("TOOL_DATA_DIR" -> data.toString)

    found(Access.fromEnv(named, home)) shouldBe ("s2", "p#2")
    found(Access.fromEnv(Map("TOOL_DATA_DIR" -> folder().toString), home)) shouldBe ("s3", "p3")
    found(Access.fromEnv(Map.empty, home)) shouldBe ("s3", "p3")

  it should "take the environment's account over the file's" in:
    val home = withFile("[client]\nuser=s2\npassword=p2\n")

    found(Access.fromEnv(account, home)) shouldBe ("s1", "p1")
    found(Access.fromEnv(account - "TOOL_REPLICA_PASSWORD", home)) shouldBe ("s2", "p2")

  it should "count a file that cannot be read, or lacks a password, as absent" in:
    val unreadable = folder()
    Files.createDirectory(unreadable.resolve("replica.my.cnf")): Unit
    val home = withFile("[client]\nuser=s3\npassword=p3\n")

    found(Access.fromEnv(Map("TOOL_DATA_DIR" -> unreadable.toString), home)) shouldBe ("s3", "p3")
    a[ReplicaError.NoAccount] should be thrownBy
      Access.fromEnv(Map.empty, withFile("[client]\nuser=s2\n"))

  it should "count an empty user or password as absent, and try the next file" in:
    val home = withFile("[client]\nuser=s3\npassword=p3\n")
    val empty = Vector("user=\npassword=p2", "user=s2\npassword=", "user=s2\npassword=''")

    for settings <- empty do
      val data = withFile(s"[client]\n$settings\n")
      found(Access.fromEnv(Map("TOOL_DATA_DIR" -> data.toString), home)) shouldBe ("s3", "p3")

  /** The password of a file whose `[client]` section has this line for it. */
  private def password(line: String): String =
    val (_, word) = found(Access.fromEnv(Map.empty, withFile(s"[client]\nuser=s1\n$line\n")))
    word

  it should "end a line of the file at a # outside quotes, as MariaDB does" in:
    password("password=p1#2") shouldBe "p1"
    password("password = p1 # made up") shouldBe "p1"
    password("password='p1' # it's made up") shouldBe "p1"
    password("password='p#1'") shouldBe "p#1"
    password("password=\"p'#1\"#2") shouldBe "p'#1"
    // Quotes count anywhere in the line, an escaped one inside quotes does not end them, and a
    // backslash outside quotes escapes nothing.
    password("password=p'#1'#2") shouldBe "p'#1'"
    password("password=p'#1") shouldBe "p'#1"
    password("""password='p\'#1'#2""") shouldBe "p'#1"
    password("""password='p\\'#1'""") shouldBe """p\"""
    password("""password=p\'#1""") shouldBe "p'#1"
    // A ; starts a comment only as the first character of a line.
    password("password=p1;2") shouldBe "p1;2"
    a[ReplicaError.NoAccount] should be thrownBy password("password#=p1")
    a[ReplicaError.NoAccount] should be thrownBy password("password=#p1")

  it should "take a section's name up to its bracket, whatever follows" in:
    val home = withFile("[client] # made up [x]\nuser=s3\npassword=p3\n[mysql] #\nuser=s9\n")

    found(Access.fromEnv(Map.empty, home)) shouldBe ("s3", "p3")

  it should "decode the escapes of a value in the file, and only there" in:
    val all = """a\b\t\n\r\s\\\"\'z"""
    val decoded = "a\b\t\n\r \\\"'z"

    password(s"password=$all") shouldBe decoded
    password(s"password='$all'") shouldBe decoded
    password(s"password = \"$all\"") shouldBe decoded
    // A pair of backslashes is one, so what follows it is no escape; another letter is none either.
    password("""password=a\\nb""") shouldBe """a\nb"""
    password("""password=a\qb$1\""") shouldBe """a\qb$1\"""
    password("""password=\sa\s""") shouldBe " a "

    val env = Map("TOOL_REPLICA_USER" -> "s1", "TOOL_REPLICA_PASSWORD" -> all)
    found(Access.fromEnv(env, folder())) shouldBe ("s1", all)

  it should "be a tunnel when MEDIAWIKI4S_REPLICA_TUNNEL is set" in:
    val env = account +
      ("MEDIAWIKI4S_REPLICA_TUNNEL" -> "ukwiki=3307, links.commonswiki=3309")

    Access.fromEnv(env, folder()) match
      case Access.Tunnel(ports, found) =>
        ports shouldBe Map("ukwiki" -> 3307, "links.commonswiki" -> 3309)
        found.user shouldBe "s1"
      case other => fail(other.toString)

  it should "refuse a tunnel it cannot read, naming the variable and not its text" in:
    val unread =
      Vector("s7", "s7=x", "s7=0", "s7=65536", "=3307", "s7=3307,", "s7=1=2", "s7=3307,s7=3309")

    for text <- unread do
      val refused = the[IllegalArgumentException] thrownBy
        Access.fromEnv(account + ("MEDIAWIKI4S_REPLICA_TUNNEL" -> text), folder())
      refused.getMessage should include("MEDIAWIKI4S_REPLICA_TUNNEL")
      refused.getMessage should not include "s7"
      Option(refused.getCause) shouldBe None

  it should "fail as NoAccount when there is no account anywhere" in:
    a[ReplicaError.NoAccount] should be thrownBy Access.fromEnv(Map.empty, folder())

  "an access" should "not show its account" in:
    val secret = DbAccount("s1", "p1")
    val shown = Vector(
      secret.toString,
      Access.Toolforge(secret).toString,
      Access.Tunnel(Map.empty, secret).toString,
      Access.Server("db.example.org", 3306, secret, "", Tls.Verified).toString
    )

    for text <- shown do text should (not include "s1" and not include "p1")

  private val Described = Map("MEDIAWIKI4S_REPLICA_TUNNEL" -> "ukwiki=3307")

  /** What is found where Toolforge's dumps are mounted at `mounted`, else nowhere. */
  private def reached(
      env: Map[String, String],
      home: Path = folder(),
      mounted: Path = folder().resolve("nothing")
  ): Either[String, Option[Access]] = Access.found(env, home, mounted)

  "found" should "be the tunnel that is described" in:
    reached(account ++ Described) should matchPattern { case Right(Some(Access.Tunnel(_, _))) => }

  it should "be Toolforge in a job and on a login host, with an account" in:
    val home = withFile("[client]\nuser=s3\npassword=p3\n")
    val job = reached(account + ("TOOL_DATA_DIR" -> "/example"))
    for found <- Vector(job, reached(Map.empty, home, mounted = folder())) do
      found should matchPattern { case Right(Some(Access.Toolforge(_))) => }
    reached(Map.empty, mounted = folder()) shouldBe Right(None)

  it should "be nothing elsewhere, with an account or without" in:
    reached(Map.empty) shouldBe Right(None)
    reached(account) shouldBe Right(None)
    reached(account + ("MEDIAWIKI4S_REPLICA_TUNNEL" -> "")) shouldBe Right(None)

  it should "tell why a tunnel cannot be used, without its text or the account" in:
    val unread = reached(account + ("MEDIAWIKI4S_REPLICA_TUNNEL" -> "example")).left.toOption.get
    unread should startWith("MEDIAWIKI4S_REPLICA_TUNNEL does not read")
    unread should not include "example"
    reached(Described).left.toOption.get should startWith("no account found")
