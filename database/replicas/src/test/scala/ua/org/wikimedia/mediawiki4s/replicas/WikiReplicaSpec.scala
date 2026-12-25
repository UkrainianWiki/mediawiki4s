package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.nio.charset.StandardCharsets.UTF_8
import java.sql.SQLException
import java.util.concurrent.{CyclicBarrier, FutureTask, Semaphore, TimeUnit}

import scala.collection.mutable
import scala.concurrent.duration.*

import ua.org.wikimedia.mediawiki4s.dumps.tables.{CategoryLinksTable, PageTable}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.TitleText

class WikiReplicaSpec extends AnyFlatSpec with Matchers:

  private val account = DbAccount("s1", "p1")
  private val access = Access.Toolforge(account)

  /** Replicas whose every query answers with `rows`. */
  private class Fixture(rows: Vector[AnyRef]*):
    val hosts: mutable.ArrayBuffer[Address] = mutable.ArrayBuffer.empty
    val jdbc: FakeJdbc =
      FakeJdbc(text => if text.startsWith("SET ") then Vector.empty else rows.toVector)
    val replicas: Replicas = Replicas.over(
      access,
      Cluster.Analytics,
      Connections(
        1,
        (address, _) =>
          hosts += address
          jdbc.connection
      )
    )

    def query: String = jdbc.prepared.last

  private def text(value: String): AnyRef = value.getBytes(UTF_8)

  "read" should "ask the table's host for the selected columns" in:
    val fixture = Fixture(Vector(Long.box(101), text("Приклад_сторінки")))
    val rows =
      fixture.replicas.wiki("uk.wikipedia").read(PageTable)(PageTable.id ++ PageTable.title)
    fixture.hosts shouldBe Vector.empty

    val page = rows.toVector.head
    page.id shouldBe PageId(101)
    page.title shouldBe TitleText("Приклад сторінки")
    fixture.query shouldBe "SELECT `page_id`, `page_title` FROM `page`"
    fixture.hosts shouldBe
      Vector(Address("ukwiki.analytics.db.svc.wikimedia.cloud", 3306, "ukwiki_p"))

  it should "ask the links host of Commons for a links table" in:
    val fixture = Fixture(Vector(Long.box(101)))
    fixture.replicas
      .wiki("commonswiki")
      .read(CategoryLinksTable)(CategoryLinksTable.from)
      .foreach(_ => ()) shouldBe 1L

    fixture.hosts.map(_.host) shouldBe
      Vector("links.commonswiki.analytics.db.svc.wikimedia.cloud")

  it should "name the column of a value that does not read, and not the value" in:
    val bad = Fixture(Vector(text("secret")))
    val unread = the[ReplicaError.Unreadable] thrownBy
      bad.replicas.wiki("ukwiki").read(PageTable)(PageTable.id).toVector
    unread shouldBe ReplicaError.Unreadable("the page table", "page_id")
    unread.getMessage should not include "secret"
    Option(unread.getCause) shouldBe None
    bad.jdbc.ended shouldBe Vector("abort")

    val none = Fixture(Vector(Long.box(101), FakeJdbc.Null))
    the[ReplicaError.Unreadable] thrownBy none.replicas
      .wiki("ukwiki")
      .read(PageTable)(PageTable.id ++ PageTable.title)
      .toVector shouldBe ReplicaError.Unreadable("the page table", "page_title")

  it should "keep the driver's failure at a value, and not ask whether the value is NULL" in:
    val lost = Fixture(Vector(SQLException("secret text", "08S01", -1)))
    the[ReplicaError] thrownBy
      lost.replicas.wiki("ukwiki").read(PageTable)(PageTable.id).toVector shouldBe
      ReplicaError.Lost("the page table")
    lost.jdbc.reads.toVector shouldBe Vector("getLong")

  it should "read a NULL that the schema allows" in:
    Fixture(Vector(FakeJdbc.Null)).replicas
      .wiki("ukwiki")
      .read(PageTable)(PageTable.lang)
      .toVector
      .map(_.lang) shouldBe Vector(None)

  it should "stop where the caller does" in:
    val fixture = Fixture(Vector(Long.box(101)), Vector(Long.box(102)))
    fixture.replicas.wiki("ukwiki").read(PageTable)(PageTable.id).take(1).size shouldBe 1
    fixture.jdbc.ended shouldBe Vector("abort")

  it should "let each of as many threads as there are connections ask again for a row" in:
    val permits = Semaphore(2)
    val replicas = Replicas.over(
      access,
      Cluster.Analytics,
      new Connections(
        permits,
        (_, _) =>
          FakeJdbc(text =>
            if text.startsWith("SET ") then Vector.empty else Vector(Vector(Long.box(101)))
          ).connection
      )
    )
    val ids = replicas.wiki("ukwiki").read(PageTable)(PageTable.id)
    val both = CyclicBarrier(2)
    val lookups = Vector.fill(2):
      val task = FutureTask: () =>
        ids.foreach: _ =>
          both.await(30, TimeUnit.SECONDS): Unit
          ids.foreach(_ => ()): Unit
      Thread.ofVirtual().start(task): Unit
      task

    lookups.map(_.get(30, TimeUnit.SECONDS)) shouldBe Vector(1L, 1L)
    permits.availablePermits shouldBe 2

  "lag" should "read the seconds as a duration" in:
    val level = Fixture(Vector("0.0000"))
    level.replicas.wiki("ukwiki").lag shouldBe Duration.Zero
    level.query shouldBe "SELECT lag FROM heartbeat_p.heartbeat"
    Fixture(Vector("12.5")).replicas.wiki("ukwiki").lag shouldBe 12500.millis

  it should "be the greatest of several" in:
    Fixture(Vector("1.0"), Vector("3.0"), Vector("2.0")).replicas
      .wiki("ukwiki")
      .lag shouldBe 3.seconds

  it should "ask the links host for its own" in:
    val fixture = Fixture(Vector("1.0"))
    fixture.replicas.wiki("commonswiki").linksLag shouldBe 1.second
    fixture.replicas.wiki("commonswiki").lag shouldBe 1.second

    fixture.hosts.map(_.host.takeWhile(_ != '.')) shouldBe Vector("links", "commonswiki")

  it should "not read without a number" in:
    val unread = ReplicaError.Unreadable("the replica's lag", "lag")
    for rows <- Vector(Vector.empty, Vector(Vector("secret")), Vector(Vector(FakeJdbc.Null))) do
      the[ReplicaError] thrownBy
        Fixture(rows*).replicas.wiki("ukwiki").lag shouldBe unread

  "within" should "share the connections" in:
    val fixture = Fixture(Vector("1.0"))
    val permits = Semaphore(1)
    val replicas = Replicas.over(
      access,
      Cluster.Analytics,
      new Connections(
        permits,
        (_, _) =>
          permits.availablePermits shouldBe 0
          fixture.jdbc.connection
      )
    )
    replicas.within(1.second).wiki("ukwiki").lag shouldBe 1.second
    replicas.within(1.second).within(2.seconds).wiki("ukwiki").lag shouldBe 1.second
    permits.availablePermits shouldBe 1

  it should "limit the time of a query, in whole seconds rounded up" in:
    def limits(limit: FiniteDuration): Vector[String] =
      val fixture = Fixture(Vector("1.0"))
      fixture.replicas.within(limit).wiki("ukwiki").lag: Unit
      fixture.jdbc.prepared.filter(_.contains("max_statement_time")).toVector

    limits(30.seconds) shouldBe Vector("SET SESSION max_statement_time = 30")
    limits(1500.millis) shouldBe Vector("SET SESSION max_statement_time = 2")
    limits(1.milli) shouldBe Vector("SET SESSION max_statement_time = 1")
    an[IllegalArgumentException] should be thrownBy Fixture().replicas.within(Duration.Zero)

  "a wiki's data sources" should "go to its two hosts" in:
    val wiki = Fixture().replicas.wiki("commonswiki")

    wiki.dataSource.toString shouldBe
      "DataSource(commonswiki.analytics.db.svc.wikimedia.cloud:3306/commonswiki_p)"
    wiki.linksDataSource.toString shouldBe
      "DataSource(links.commonswiki.analytics.db.svc.wikimedia.cloud:3306/commonswiki_p)"

  "a list" should "go out in parts of 500 distinct values" in:
    val parts = Vector.newBuilder[Vector[Int]]
    WikiReplica.inParts((1 to 501) ++ (1 to 501))(parts += _)
    parts.result().map(_.size) shouldBe Vector(500, 1)
    parts.result().flatten shouldBe (1 to 501)

    WikiReplica.inParts(Vector.empty[Int])(_ => fail("asked"))

  "the texts" should "hold no account" in:
    val secret = Replicas(Access.Toolforge(DbAccount("secret-user", "secret-word")))
    val wiki = secret.wiki("uk.wikipedia")

    secret.toString shouldBe "Replicas(Analytics)"
    wiki.toString shouldBe "WikiReplica(ukwiki)"
    wiki.dataSource.toString should not include "secret"
