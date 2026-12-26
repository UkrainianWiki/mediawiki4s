package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.net.{InetAddress, ServerSocket}
import java.nio.file.Files
import java.sql.{Connection, SQLException}
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.{CountDownLatch, CyclicBarrier, FutureTask, Semaphore, TimeUnit}

import scala.collection.mutable
import scala.concurrent.duration.*
import scala.util.{Failure, Try, Using}

import ua.org.wikimedia.mediawiki4s.dumps.RowView

class ConnectionsSpec extends AnyFlatSpec with Matchers:

  private val Place = Address("db.example.org", 3307, "ukwiki_p")
  private val Server = "db.example.org:3307"
  private val About = "made-up numbers"
  private val Query = Sql("SELECT n FROM t")

  private val Names = "SET NAMES utf8mb4"
  private val Zone = "SET SESSION time_zone = '+00:00', net_write_timeout = 600"
  private val ReadOnly = "SET SESSION TRANSACTION READ ONLY"

  private def numbers(values: Long*): Vector[Vector[AnyRef]] =
    values.toVector.map(value => Vector(Long.box(value)))

  /** Answers a query with `rows`, and the session's settings with nothing. */
  private def fake(rows: => Vector[Vector[AnyRef]]): FakeJdbc =
    FakeJdbc(text => if text.startsWith("SET ") then Vector.empty else rows)

  private def over(jdbc: FakeJdbc): Connections = Connections(1, (_, _) => jdbc.connection)

  private def read(connections: Connections): Vector[Long] =
    connections.use(Place, None)(_.all(Query, About)(_.long(0)))

  private def lost(): SQLException = SQLException("secret text", "08S01", -1)

  /** Runs `work` on a thread of its own. */
  private def started[A](work: => A): FutureTask[A] =
    val task = FutureTask(() => work)
    Thread.ofVirtual().start(task): Unit
    task

  private def ended[A](task: FutureTask[A]): A = task.get(30, TimeUnit.SECONDS)

  private def await(latch: CountDownLatch): Unit =
    latch.await(30, TimeUnit.SECONDS) shouldBe true: Unit

  /** Permits that tell when a caller finds none left. */
  private class Watched(permits: Int) extends Semaphore(permits):
    val blocked: CountDownLatch = CountDownLatch(1)

    override def acquire(): Unit =
      if !tryAcquire() then
        blocked.countDown()
        super.acquire()

  "a connection" should "set the session up before the first query" in:
    val jdbc = fake(numbers(1))
    read(over(jdbc)) shouldBe Vector(1L)

    jdbc.prepared shouldBe Vector(Names, Zone, ReadOnly, Query.text)
    jdbc.networkTimeouts shouldBe Vector.empty
    jdbc.fetchSizes shouldBe Vector(1000)

  it should "set a time limit only when there is one" in:
    val jdbc = fake(numbers(1))
    over(jdbc).use(Place, Some(30L))(_.all(Query, About)(_.long(0))): Unit

    jdbc.prepared shouldBe
      Vector(Names, Zone, ReadOnly, "SET SESSION max_statement_time = 30", Query.text)
    jdbc.networkTimeouts shouldBe Vector(60000)

  it should "have its time limit for the setting up too" in:
    val atSetUp = mutable.ArrayBuffer.empty[Int]
    lazy val jdbc: FakeJdbc = FakeJdbc: text =>
      if text == Names then atSetUp ++= jdbc.networkTimeouts
      Vector.empty
    over(jdbc).use(Place, Some(30L))(_ => ())

    atSetUp.toVector shouldBe Vector(60000)

  it should "wait for the server as long as the driver can, for a limit beyond that" in:
    Settings(Some(Int.MaxValue.toLong), readOnly = true).readTimeout shouldBe Some(Int.MaxValue)
    Settings(None, readOnly = true).readTimeout shouldBe None

  it should "be named without the account, with TLS as its access says" in:
    val account = DbAccount("s1", "p1")
    def url(access: Access): String =
      val address = access.address(Host.main("ukwiki"), Cluster.Analytics)
      Connections.url(address, access.tls, 10.seconds)
    def named(server: String, mode: String): String =
      s"jdbc:mariadb://$server?sslMode=$mode&connectTimeout=10000&tinyInt1isBit=false"

    url(Access.Toolforge(account)) shouldBe
      named("ukwiki.analytics.db.svc.wikimedia.cloud:3306/ukwiki_p", "disable")
    url(Access.Tunnel(Map("ukwiki" -> 3307), account)) shouldBe
      named("127.0.0.1:3307/ukwiki_p", "disable")
    url(Access.Server("db.example.org", 3310, account, "", Tls.Off)) shouldBe
      named("db.example.org:3310/ukwiki", "disable")
    url(Access.Server("db.example.org", 3310, account, "", Tls.Verified)) shouldBe
      named("db.example.org:3310/ukwiki", "verify-full")

  it should "name the JVM's trust store, without which the driver takes any certificate" in:
    val strict = "fallbackToSystemTrustStore" -> "false"
    val own = Map(
      "javax.net.ssl.trustStore" -> "example.p12",
      "javax.net.ssl.trustStorePassword" -> "p2",
      "javax.net.ssl.trustStoreType" -> "PKCS12",
      "java.home" -> "no-such-folder"
    )
    Connections.trustStore(own) shouldBe Map(
      "trustStore" -> "example.p12",
      "trustStorePassword" -> "p2",
      "trustStoreType" -> "PKCS12",
      strict
    )

    val home = Files.createTempDirectory("jvm")
    val security = Files.createDirectories(home.resolve("lib/security"))
    val stock = security.resolve("cacerts")
    val local = security.resolve("jssecacerts")
    val unnamed = Map("java.home" -> home.toString)
    val empty = unnamed + ("javax.net.ssl.trustStore" -> "")
    try
      for properties <- Vector(unnamed, empty) do
        Connections.trustStore(properties) shouldBe Map("trustStore" -> stock.toString, strict)
      Files.createFile(local)
      for properties <- Vector(unnamed, empty) do
        Connections.trustStore(properties) shouldBe Map("trustStore" -> local.toString, strict)
    finally
      Vector(local, security, home.resolve("lib"), home).foreach(path => Files.deleteIfExists(path))

  it should "bind the values of a query and serve several" in:
    val jdbc = fake(numbers(1, 2))
    val counts = over(jdbc).use(Place, None): session =>
      val first = session.rows(Query ++ Sql.value("x") ++ Sql.value(7001L), About)(_ => true)
      (first, session.all(Query, About)(_.long(0)).size)

    counts shouldBe (2L, 2)
    jdbc.bound shouldBe Vector(Vector("x", Long.box(7001)), Vector.empty)
    jdbc.ended shouldBe Vector("close")

  it should "be closed after an answer read whole, and aborted after another" in:
    val whole = fake(numbers(1, 2))
    over(whole).use(Place, None)(_.rows(Query, About)(_ => true)) shouldBe 2L
    whole.ended shouldBe Vector("close")

    val stopped = fake(numbers(1, 2))
    over(stopped).use(Place, None)(_.rows(Query, About)(_ => false)) shouldBe 1L
    stopped.ended shouldBe Vector("abort")

    val failure = IllegalStateException("made up")
    val failed = fake(numbers(1, 2))
    the[IllegalStateException] thrownBy
      over(failed).use(Place, None)(_.rows(Query, About)(_ => throw failure)) shouldBe failure
    failed.ended shouldBe Vector("abort")

  it should "pass a failure of the caller on as it is, an SQLException too" in:
    val failure = SQLException("the caller's", "08S01")

    the[SQLException] thrownBy
      over(fake(numbers(1))).use(Place, None)(_.rows(Query, About)(_ => throw failure)) shouldBe
      failure

  it should "not hide the first failure, or an answer, behind one of its end" in:
    val failure = IllegalStateException("made up")
    val jdbc = FakeJdbc(_ => numbers(1), Set("abort", "close"))
    val connections = over(jdbc)

    the[IllegalStateException] thrownBy
      connections.use(Place, None)(_.rows(Query, About)(_ => throw failure)) shouldBe failure
    read(connections) shouldBe Vector(1L)
    jdbc.ended shouldBe Vector("abort", "close")

  it should "be aborted when the session cannot be set up" in:
    val jdbc = FakeJdbc(text =>
      if text == Zone then throw SQLException("secret", "42000", 1193) else Vector.empty
    )
    val permits = Semaphore(1)
    val refused = the[ReplicaError.Refused] thrownBy
      read(new Connections(permits, (_, _) => jdbc.connection))

    refused.code shouldBe 1193
    refused.getMessage should not include "secret"
    jdbc.ended shouldBe Vector("abort")
    permits.availablePermits shouldBe 1

  it should "keep the answer and the flag when the interrupt comes with the last row wanted" in:
    val jdbc = fake(numbers(1, 2))
    val connections = over(jdbc)
    val rows = Rows[Long](step =>
      connections.use(Place, None)(_.rows(Query, About)(row => step(row.long(0))))
    )
    try
      rows
        .map { number =>
          Thread.currentThread.interrupt()
          number
        }
        .take(1) shouldBe Vector(1L)
      Thread.currentThread.isInterrupted shouldBe true
    finally Thread.interrupted(): Unit
    jdbc.ended shouldBe Vector("abort")

  "connections" should "let no more than the limit be open" in:
    val permits = Watched(2)
    val opened = AtomicInteger()
    val holding = CountDownLatch(2)
    val gates = Vector.fill(2)(CountDownLatch(1))
    val connections = new Connections(
      permits,
      (_, _) =>
        opened.incrementAndGet(): Unit
        fake(numbers(1)).connection
    )
    val holders = gates.map: gate =>
      started:
        connections.use(Place, None): _ =>
          holding.countDown()
          await(gate)
    await(holding)
    val third = started(read(connections))
    await(permits.blocked)
    opened.get shouldBe 2

    gates.head.countDown()
    ended(third) shouldBe Vector(1L)
    opened.get shouldBe 3
    gates.last.countDown()
    holders.foreach(ended(_))
    permits.availablePermits shouldBe 2

  it should "let a lookup inside another go through" in:
    val single = Connections(1, (_, _) => fake(numbers(1)).connection)
    ended(started(single.use(Place, None)(_ => read(single)))) shouldBe Vector(1L)

    val permits = Semaphore(2)
    val double = new Connections(permits, (_, _) => fake(numbers(1)).connection)
    val both = CyclicBarrier(2)
    val nesting = Vector.fill(2):
      started:
        double.use(Place, None): _ =>
          both.await(30, TimeUnit.SECONDS): Unit
          read(double)
    nesting.map(ended(_)) shouldBe Vector(Vector(1L), Vector(1L))
    permits.availablePermits shouldBe 2

  it should "open nothing for a thread interrupted while it waits, and stay whole" in:
    val permits = Watched(1)
    val opened = AtomicInteger()
    val connections = new Connections(
      permits,
      (_, _) =>
        opened.incrementAndGet(): Unit
        fake(numbers(1)).connection
    )
    val waiting = FutureTask(() => an[InterruptedException] should be thrownBy read(connections))
    connections.use(Place, None): _ =>
      val thread = Thread.ofVirtual().start(waiting)
      await(permits.blocked)
      thread.interrupt()
      ended(waiting)

    opened.get shouldBe 1
    permits.availablePermits shouldBe 1
    read(connections) shouldBe Vector(1L)

  it should "stay whole after a failure to open" in:
    val permits = Semaphore(1)
    val tries = AtomicInteger()
    val connections = new Connections(
      permits,
      (_, _) => if tries.incrementAndGet() <= 2 then throw lost() else fake(numbers(1)).connection
    )

    a[ReplicaError.Unreachable] should be thrownBy read(connections)
    a[ReplicaError.Unreachable] should be thrownBy read(connections)
    permits.availablePermits shouldBe 1
    read(connections) shouldBe Vector(1L)

  it should "keep the outer lookup's permit when an inner one fails" in:
    val permits = Semaphore(1)
    val opened = AtomicInteger()
    val connections = new Connections(
      permits,
      (_, _) => if opened.incrementAndGet() == 2 then throw lost() else fake(numbers(1)).connection
    )
    connections.use(Place, None): _ =>
      a[ReplicaError.Unreachable] should be thrownBy read(connections)
      permits.availablePermits shouldBe 0
      read(connections) shouldBe Vector(1L)

    permits.availablePermits shouldBe 1

  it should "refuse a limit that lets none through" in:
    an[IllegalArgumentException] should be thrownBy Connections(0, (_, _) => fail("opened"))

  "a failure" should "be an InterruptedException when the thread was interrupted" in:
    val jdbc = fake:
      Thread.currentThread.interrupt()
      throw lost()
    try
      an[InterruptedException] should be thrownBy read(over(jdbc))
      Thread.currentThread.isInterrupted shouldBe false
    finally Thread.interrupted(): Unit
    jdbc.ended shouldBe Vector("abort")

  it should "be an InterruptedException after a query that succeeds, before any row" in:
    val jdbc = fake:
      Thread.currentThread.interrupt()
      numbers(1)
    val seen = Vector.newBuilder[Long]
    try
      an[InterruptedException] should be thrownBy
        over(jdbc).use(Place, None)(_.all(Query, About)(seen += _.long(0)))
      Thread.currentThread.isInterrupted shouldBe false
    finally Thread.interrupted(): Unit
    seen.result() shouldBe Vector.empty
    jdbc.ended shouldBe Vector("abort")

  it should "be an InterruptedException between two rows" in:
    val jdbc = fake(numbers(1, 2, 3))
    val seen = Vector.newBuilder[Long]
    try
      an[InterruptedException] should be thrownBy
        over(jdbc).use(Place, None):
          _.rows(Query, About): row =>
            seen += row.long(0)
            Thread.currentThread.interrupt()
            true
      Thread.currentThread.isInterrupted shouldBe false
    finally Thread.interrupted(): Unit
    seen.result() shouldBe Vector(1L)
    jdbc.ended shouldBe Vector("abort")

  it should "be an InterruptedException while more rows are fetched" in:
    val jdbc = fake(numbers(1) :+ FakeJdbc.endsAfter(Thread.currentThread.interrupt()))
    try
      an[InterruptedException] should be thrownBy read(over(jdbc))
      Thread.currentThread.isInterrupted shouldBe false
    finally Thread.interrupted(): Unit
    jdbc.ended shouldBe Vector("abort")

  it should "be Unreachable until the session is set up" in:
    val closed = Connections(1, (_, _) => throw lost())
    the[ReplicaError] thrownBy read(closed) shouldBe ReplicaError.Unreachable(Server)

    val unset = FakeJdbc(text => if text == Zone then throw lost() else Vector.empty)
    the[ReplicaError] thrownBy read(over(unset)) shouldBe ReplicaError.Unreachable(Server)

  it should "be Lost from the first query on" in:
    val first = fake(throw lost())
    the[ReplicaError] thrownBy read(over(first)) shouldBe ReplicaError.Lost(About)
    first.ended shouldBe Vector("abort")

    val asked = AtomicInteger()
    val second = fake(if asked.incrementAndGet() == 2 then throw lost() else numbers(1))
    val failure = the[ReplicaError] thrownBy over(second).use(Place, None): session =>
      session.all(Query, About)(_.long(0)) shouldBe Vector(1L)
      session.all(Query, About)(_.long(0))
    failure shouldBe ReplicaError.Lost(About)
    second.ended shouldBe Vector("abort")

    val broken = fake(numbers(1) :+ FakeJdbc.ends(lost()))
    the[ReplicaError] thrownBy read(over(broken)) shouldBe ReplicaError.Lost(About)
    broken.ended shouldBe Vector("abort")

  it should "be a ReplicaError when a row's value brings it" in:
    val reads = Vector[RowView => Any](_.long(0), _.text(0), _.bytes(0), _.isNull(0))
    for value <- reads do
      val jdbc = fake(Vector(Vector(lost())))
      the[ReplicaError] thrownBy
        over(jdbc).use(Place, None)(_.all(Query, About)(value)) shouldBe ReplicaError.Lost(About)

  it should "be Unreachable when the driver finds nobody listening" in:
    val port = Using.resource(ServerSocket(0, 1, InetAddress.getLoopbackAddress))(_.getLocalPort)
    val closed = Address("127.0.0.1", port, "ukwiki_p")
    val connections = Connections(1, Connections.driver(DbAccount("s1", "p1"), Tls.Off))

    the[ReplicaError] thrownBy connections.use(closed, None)(_ => ()) shouldBe
      ReplicaError.Unreachable(closed.server)

  it should "be Unreachable, and send no password, when the certificate is not trusted" in:
    val folder = Files.createTempDirectory("keys")
    val keys = folder.resolve("example.p12")
    val password = "made-up-password"

    def opened(jvm: Map[String, String]): (Try[Unit], String) =
      Using.resource(FakeTlsServer(keys)): server =>
        val driver = Connections.driver(DbAccount("s1", password), Tls.Verified, jvm)
        val result = Try(Connections(1, driver).use(server.address, None)(_ => ()))
        (result, server.received)

    val stock = Map("java.home" -> sys.props("java.home"))
    val trusting = stock ++ Map(
      "javax.net.ssl.trustStore" -> keys.toString,
      "javax.net.ssl.trustStorePassword" -> FakeTlsServer.StorePassword,
      "javax.net.ssl.trustStoreType" -> "PKCS12"
    )
    try
      FakeTlsServer.makeKeys(keys)
      for jvm <- Vector(stock, stock + ("javax.net.ssl.trustStore" -> "")) do
        val (result, received) = opened(jvm)
        received shouldBe ""
        result.failed.get shouldBe a[ReplicaError.Unreachable]

      // The server does ask for the password and sees it, once its certificate is trusted.
      val (_, received) = opened(trusting)
      received should include(password)
    finally Vector(keys, folder).foreach(path => Files.deleteIfExists(path))

  /** What a lookup limited to 1 s, with no margin, gives over a server that falls silent after
    * `rows` rows, and how many rows came. It fails when the lookup still waits long after.
    */
  private def overSilence(rows: Int)(use: Int => Unit): (Try[Long], Int) =
    val permits = Semaphore(1)
    val connections = new Connections(
      permits,
      Connections.driver(DbAccount("s1", "p1"), Tls.Off),
      Settings(_, readOnly = true, Duration.Zero)
    )
    val seen = AtomicInteger()
    Using.resource(FakeSilentServer(rows)): server =>
      val asked = started:
        Try:
          connections.use(server.address, Some(1L)):
            _.rows(Query, About): _ =>
              use(seen.incrementAndGet())
              true
      val result = asked.get(5, TimeUnit.SECONDS)
      permits.availablePermits shouldBe 1
      (result, seen.get)

  it should "be Lost when the server falls silent before its answer" in:
    val (result, seen) = overSilence(0)(_ => ())

    result shouldBe Failure(ReplicaError.Lost(About))
    seen shouldBe 0

  it should "be Lost when the server falls silent amid the rows, but not for a slow caller" in:
    // The driver reads 1000 rows at a time. The caller takes longer over the first than one read may
    // wait, and still gets all that came.
    val (result, seen) = overSilence(2500): row =>
      if row == 1 then Thread.sleep(1200)

    result shouldBe Failure(ReplicaError.Lost(About))
    seen shouldBe 2000

  "a data source" should "set a connection up, without a permit and with no fetch size" in:
    val jdbc = fake(numbers(1))
    val source =
      Connections.dataSource(
        (_, _) => jdbc.connection,
        Place,
        Settings(Some(30L), readOnly = false)
      )

    val connection: Connection = source.getConnection
    connection.close()
    jdbc.prepared shouldBe Vector(Names, Zone, "SET SESSION max_statement_time = 30")
    jdbc.networkTimeouts shouldBe Vector(60000)
    jdbc.fetchSizes shouldBe Vector.empty
    source.toString shouldBe s"DataSource($Server/ukwiki_p)"

  it should "open a connection within the login timeout, 10 s at most" in:
    val waits = mutable.ArrayBuffer.empty[FiniteDuration]
    val source = Connections.dataSource(
      (_, wait) =>
        waits += wait
        fake(numbers(1)).connection
      ,
      Place,
      Settings(None, readOnly = true)
    )
    source.getLoginTimeout shouldBe 0
    source.getConnection.close()
    for seconds <- Vector(3, 30, Int.MaxValue, 0) do
      source.setLoginTimeout(seconds)
      source.getLoginTimeout shouldBe seconds
      source.getConnection.close()

    waits.toVector shouldBe Vector(10, 3, 10, 10, 10).map(_.seconds)
    Connections.url(Place, Tls.Off, 3.seconds) should include("connectTimeout=3000&")

  it should "refuse a login timeout below 0, and keep the one it has" in:
    val source = Connections.dataSource(
      (_, _) => fail("opened"),
      Place,
      Settings(None, readOnly = true)
    )
    source.setLoginTimeout(3)
    an[SQLException] should be thrownBy source.setLoginTimeout(-1)
    source.getLoginTimeout shouldBe 3

  it should "fail as an SQLException that holds no account" in:
    val refusal = SQLException("Access denied for user 's1'", "28000", 1045)
    val source =
      Connections.dataSource((_, _) => throw refusal, Place, Settings(None, readOnly = true))
    val failure = the[SQLException] thrownBy source.getConnection

    failure.getMessage should not include "s1"
    failure.getErrorCode shouldBe 1045
    failure.getSQLState shouldBe "28000"
    failure.getCause shouldBe a[ReplicaError.Refused]
