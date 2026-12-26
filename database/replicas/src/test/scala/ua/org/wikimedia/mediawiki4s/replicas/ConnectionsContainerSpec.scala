package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.sql.{Connection, SQLException}
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.{FutureTask, TimeUnit}

import scala.annotation.tailrec
import scala.concurrent.duration.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.Container
import ua.org.wikimedia.mediawiki4s.dumps.RowView
import ua.org.wikimedia.mediawiki4s.dumps.tables.{CategoryLinksTable, LinkTargetTable, PageTable}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, TitleText}

/** The connections, the runner and the typed tables on the two servers of
  * `scripts/replica-container.sh`, whose rows are in `docker/replicas/rows.sql`.
  */
class ConnectionsContainerSpec extends AnyFlatSpec with Matchers with NeedsReplicaContainer:

  private val About = "a made-up query"
  private val BrokenView = 1356
  private val AccessDenied = 1045
  private val UntrustedCertificate = -1
  private val CommandDenied = 1142
  private val ReadOnlyTransaction = 1792

  private def uk: WikiReplica = ReplicaContainer.replicas.wiki("uk.wikipedia")
  private def commons: WikiReplica = ReplicaContainer.replicas.wiki("commonswiki")

  private def number(row: RowView): Long = row.long(0)

  /** What `sql` gives on `wiki`'s main host, as a lookup would. */
  private def rows(wiki: WikiReplica, sql: String): Rows[Long] =
    Rows(step => wiki.main(_.rows(Sql(sql), About)(row => step(number(row)))))

  /** The first row of `sql`, as texts. */
  private def texts(connection: Connection, sql: String): Vector[String] =
    Using.resource(connection.prepareStatement(sql)): statement =>
      val answer = statement.executeQuery()
      answer.next() shouldBe true
      Vector.tabulate(answer.getMetaData.getColumnCount)(column => answer.getString(column + 1))

  /** Waits until a condition on the threads of the test's account counts `expected` of them. The
    * waiting is the server's, between two looks.
    */
  private def awaitThreads(condition: Sql, expected: Long): Unit =
    val count = Sql(
      "SELECT COUNT(*) FROM information_schema.processlist WHERE id <> CONNECTION_ID() AND "
    ) ++ condition
    uk.main: session =>
      @tailrec
      def look(left: Int): Unit =
        val found = session.all(count, About)(number).head
        if found != expected then
          if left == 0 then fail(s"$found threads and not $expected")
          session.rows(Sql("SELECT SLEEP(0.05)"), About)(_ => true): Unit
          look(left - 1)
      look(100)

  "read" should "give a table's rows, whatever is in a title" taggedAs Container in:
    val fields = PageTable.id ++ PageTable.namespace ++ PageTable.title ++ PageTable.isRedirect ++
      PageTable.random ++ PageTable.touched ++ PageTable.linksUpdated ++ PageTable.latest ++
      PageTable.length ++ PageTable.lang
    val pages = uk.read(PageTable)(fields).toVector.sortBy(_.id.value)

    pages.map(_.id) shouldBe Vector(101L, 102L, 103L, 104L).map(PageId(_))
    pages.map(_.title) shouldBe Vector(
      TitleText("Приклад сторінки"),
      TitleText("Example's \\ page"),
      TitleText("Приклад сторінки"),
      TitleText("Приклад з 'лапками' і \\ 50%")
    )
    pages.map(_.namespace) shouldBe Vector(
      Namespace.Main,
      Namespace.Main,
      Namespace.Talk,
      Namespace.Main
    )
    pages.map(_.isRedirect) shouldBe Vector(false, false, true, false)
    pages.map(_.random) shouldBe Vector(0.25, 0.5, 0.75, 0.125)
    pages.map(_.touched).distinct shouldBe Vector(Instant.parse("2026-01-01T00:00:00Z"))
    pages.map(_.linksUpdated) shouldBe
      Vector(Some(Instant.parse("2026-01-02T03:04:05Z")), None, None, None)
    pages.map(_.latest) shouldBe Vector(
      Some(RevisionId(7001)),
      Some(RevisionId(7002)),
      None,
      Some(RevisionId(7004))
    )
    pages.map(_.length) shouldBe Vector(120L, 10L, 0L, 40L)
    pages.map(_.lang) shouldBe Vector(Some("uk"), None, None, None)

  it should "ask Commons' links host for its tables, which the main host lacks" taggedAs
    Container in:
      // The view leaves the target without a link out.
      commons
        .read(LinkTargetTable)(LinkTargetTable.namespace ++ LinkTargetTable.title)
        .toVector
        .map(target => (target.namespace, target.title)) should contain theSameElementsAs
        Vector(
          (Namespace.Category, TitleText("Example files")),
          (Namespace.Template, TitleText("Example box"))
        )

      val refused = Using.resource(commons.dataSource.getConnection): connection =>
        the[SQLException] thrownBy texts(connection, "SELECT lt_id FROM linktarget")
      refused.getErrorCode shouldBe BrokenView

  it should "give a time in UTC, whatever the server's zone" taggedAs Container in:
    commons
      .read(CategoryLinksTable)(CategoryLinksTable.timestamp)
      .toVector
      .map(_.timestamp)
      .distinct shouldBe
      Vector(Instant.parse("2026-01-02T03:04:05Z"))

  "a row" should "read each type of column as the driver gives it" taggedAs Container in:
    val version = Sql(
      "SELECT fr_id, fr_metadata, fr_timestamp, fr_description_id, fr_deleted FROM filerevision " +
        "WHERE fr_file = 401"
    )
    commons
      .main(_.all(version, About) { row =>
        row.long(0) shouldBe 8589934592L // BIGINT, over an Int
        row.bytes(1) shouldBe Array(0xff, 0x00, 0xc3, 0x28).map(_.toByte) // BLOB
        row.text(2) shouldBe "20260102030405" // BINARY(14)
        row.long(3) shouldBe 1L // DECIMAL: the view's if(…, 0, a BIGINT)
        row.long(4) shouldBe 0L // SMALLINT
      })
      .size shouldBe 1

    val accounts = Sql("SELECT user_is_temp, user_editcount, user_email FROM user ORDER BY user_id")
    val read = uk.main(_.all(accounts, About) { row =>
      if !row.isNull(1) then row.long(1) shouldBe 12L
      else a[NumberFormatException] should be thrownBy row.long(1)
      row.isNull(2) shouldBe true // the view's NULL, of no type
      a[NoSuchElementException] should be thrownBy row.bytes(2)
      (row.long(0), row.isNull(1))
    })
    read shouldBe Vector((0L, false), (1L, true)) // TINYINT(1)

    val redirect = Sql("SELECT rd_fragment, rd_interwiki FROM redirect")
    uk.main(_.all(redirect, About) { row =>
      val cut = Array(0xd0, 0x9f, 0xd1).map(_.toByte)
      row.bytes(0) shouldBe cut // VARBINARY that is not UTF-8
      row.holds(0, cut) shouldBe true
      row.isNull(1) shouldBe true
    }).size shouldBe 1

    val lags = Sql("SELECT lag FROM heartbeat_p.heartbeat ORDER BY lag")
    uk.main(_.all(lags, About) { row =>
      a[NumberFormatException] should be thrownBy row.long(0)
      row.text(0)
    }) shouldBe Vector("0.5000", "2.2500") // DECIMAL

  "lag" should "be the greatest that the asked host tells" taggedAs Container in:
    commons.lag shouldBe 2250.millis
    commons.linksLag shouldBe 7.seconds

  "a query" should "be TimedOut after its limit" taggedAs Container in:
    val limited = ReplicaContainer.replicas.within(1.second).wiki("ukwiki")

    the[ReplicaError] thrownBy rows(limited, "SELECT SLEEP(5)").toVector shouldBe
      ReplicaError.TimedOut(About)

  it should "have NoTable for a broken view and for none, and NoColumn" taggedAs Container in:
    def failure(ask: => Any): ReplicaError = the[ReplicaError] thrownBy ask

    failure(rows(commons, "SELECT lt_id FROM linktarget").toVector) shouldBe
      ReplicaError.NoTable(About)
    failure(commons.links(_.all(Sql("SELECT rev_id FROM revision"), About)(number))) shouldBe
      ReplicaError.NoTable(About)
    failure(rows(uk, "SELECT nothing FROM page").toVector) shouldBe ReplicaError.NoColumn(About)

  it should "stop early without reading the rest, and leave no thread" taggedAs Container in:
    // Reading the whole answer takes longer than the limit.
    val start = System.nanoTime
    val taken = rows(uk, "SELECT CONNECTION_ID() FROM seq_1_to_30000000").take(10)
    val elapsed = (System.nanoTime - start).nanos

    taken.size shouldBe 10
    elapsed should be < 1.second
    awaitThreads(Sql("id = ") ++ Sql.value(taken.head), 0)
    rows(uk, "SELECT seq FROM seq_1_to_200000").foreach(_ => ()) shouldBe 200000L

  it should "be Lost when the server ends the connection" taggedAs Container in:
    def killed(wiki: WikiReplica)(id: Long): Unit =
      Using.resource(wiki.dataSource.getConnection): connection =>
        connection.prepareStatement(s"KILL $id").execute(): Unit

    val before = the[ReplicaError] thrownBy uk.main: session =>
      session.all(Sql("SELECT CONNECTION_ID()"), About)(number).foreach(killed(uk))
      session.all(Sql("SELECT 1"), About)(number)
    before shouldBe ReplicaError.Lost(About)

    val seen = AtomicLong()
    val amid = the[ReplicaError] thrownBy
      rows(uk, "SELECT CONNECTION_ID() FROM seq_1_to_10000000").foreach: id =>
        if seen.getAndIncrement() == 0 then killed(uk)(id)
    amid shouldBe ReplicaError.Lost(About)
    seen.get should be > 0L

  it should "end at once when its virtual thread is interrupted" taggedAs Container in:
    val query = "SELECT SLEEP(5) FROM page WHERE page_id = 101"
    val asked = FutureTask: () =>
      an[InterruptedException] should be thrownBy rows(uk, query).toVector
      Thread.currentThread.isInterrupted shouldBe false
    val thread = Thread.ofVirtual().start(asked)
    awaitThreads(Sql("info = ") ++ Sql.value(query), 1)

    val start = System.nanoTime
    thread.interrupt()
    asked.get(30, TimeUnit.SECONDS)
    (System.nanoTime - start).nanos should be < 2.seconds

  "a login" should "be Refused with a wrong password, which no text holds" taggedAs Container in:
    val access = ReplicaContainer.access(DbAccount("replica", "wrong-word"))
    val wiki = Replicas(access).wiki("ukwiki")

    the[ReplicaError] thrownBy wiki.lag shouldBe
      ReplicaError.Refused("the login", AccessDenied, "28000")
    val refused = the[SQLException] thrownBy wiki.dataSource.getConnection
    refused.getErrorCode shouldBe AccessDenied
    refused.getCause shouldBe a[ReplicaError.Refused]
    refused.getMessage should (not include "wrong-word" and not include "'replica'")

  "a server of one's own" should "be reached with TLS only when its certificate is trusted" taggedAs
    Container in:
      // The local servers have certificates that no trust store holds.
      val untrusted = Replicas(ReplicaContainer.server(Tls.Verified)).wiki("ukwiki")
      the[ReplicaError] thrownBy untrusted.lag shouldBe a[ReplicaError.Unreachable]
      val refused = the[SQLException] thrownBy untrusted.dataSource.getConnection
      (refused.getErrorCode, refused.getSQLState) shouldBe (UntrustedCertificate, "08000")

      Replicas(ReplicaContainer.server(Tls.Off)).wiki("ukwiki").lag shouldBe 2250.millis

  "a data source" should "give sessions set up as the lookups' are" taggedAs Container in:
    val source = ReplicaContainer.replicas.within(30.seconds).wiki("ukwiki").dataSource
    val settings = "SELECT @@character_set_client, @@time_zone, @@net_write_timeout, " +
      "@@tx_read_only, @@max_statement_time"

    Using.resource(source.getConnection)(texts(_, settings)) shouldBe
      Vector("utf8mb4", "+00:00", "600", "1", "30.000000")

  it should "refuse to write" taggedAs Container in:
    def refusal(sql: String): Int =
      Using.resource(uk.dataSource.getConnection): connection =>
        val refused = the[SQLException] thrownBy connection.prepareStatement(sql).execute()
        refused.getErrorCode

    // The account may write nowhere, and the session would refuse what the account may do.
    refusal("INSERT INTO user_groups (ug_user, ug_group) VALUES (1001, 'example')") shouldBe
      CommandDenied
    refusal("CREATE TEMPORARY TABLE example (id INT)") shouldBe ReadOnlyTransaction
