package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{ByteArrayInputStream, ByteArrayOutputStream, IOException}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.zip.GZIPOutputStream

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{BackendStub, ResponseStub, StubBody}
import sttp.model.StatusCode
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.Namespace

class RedirectDumpSpec extends AnyFlatSpec with Matchers:

  private val Header =
    """-- MariaDB dump 10.19
      |CREATE TABLE `redirect` (
      |  `rd_from` int(8) unsigned NOT NULL DEFAULT 0
      |) ENGINE=InnoDB DEFAULT CHARSET=binary;
      |/*!40000 ALTER TABLE `redirect` DISABLE KEYS */;
      |""".stripMargin

  private def rows(text: String): Vector[RedirectRow] =
    val kept = Vector.newBuilder[RedirectRow]
    val count = RedirectDump.read(ByteArrayInputStream(text.getBytes(UTF_8)))(kept.addOne(_): Unit)
    val all = kept.result()
    count shouldBe all.size
    all

  private def row(id: Long, ns: Namespace, title: String) =
    RedirectRow(PageId(id), ns, title, None, None)

  "RedirectDump.read" should "give the redirect table's rows, an empty interwiki or fragment as none" in {
    rows(
      Header +
        """INSERT INTO `redirect` VALUES
          |(2,0,'Есперанто','',''),(735,4,'Rules',NULL,NULL),(9,0,'Elsewhere','de','Part');
          |""".stripMargin
    ) shouldBe Vector(
      row(2, Namespace.Main, "Есперанто"),
      row(735, Namespace.Project, "Rules"),
      RedirectRow(PageId(9), Namespace.Main, "Elsewhere", Some("de"), Some("Part"))
    )
  }

  it should "refuse a row that is not the redirect table's" in {
    a[DumpError.Damaged] should be thrownBy rows(
      Header + "INSERT INTO `redirect` VALUES (1,0,'A','');"
    )
    a[DumpError.Damaged] should be thrownBy rows(
      Header + "INSERT INTO `redirect` VALUES (1,'main','A','','');"
    )
    a[DumpError.Damaged] should be thrownBy rows(
      Header + "INSERT INTO `redirect` VALUES (1,0,NULL,'','');"
    )
  }

  "DatabaseDumps.database" should "name a wiki's database as the dumps do" in {
    DatabaseDumps.database("uk.wikipedia") shouldBe "ukwiki"
    DatabaseDumps.database("uk.wikisource") shouldBe "ukwikisource"
    DatabaseDumps.database("zh-min-nan.wikipedia") shouldBe "zh_min_nanwiki"
    DatabaseDumps.database("commons.wikimedia") shouldBe "commonswiki"
  }

  private final class Server(answer: PartialFunction[String, Response[StubBody]]):
    val sent = ConcurrentLinkedQueue[String]()
    private val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
      .thenRespondF { (request: GenericRequest[?, ?]) =>
        val address = request.uri.toString
        sent.add(address)
        answer.applyOrElse(address, a => fail(s"unexpected: $a"))
      }
    val dump = RedirectDump(Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ()))

  private val Feed =
    """<?xml version="1.0"?><rss version="2.0"><channel><title>redirect.sql.gz</title>
      |<link>http://download.wikimedia.org/xxwiki/20261201</link></channel></rss>""".stripMargin

  private def gzip(text: String): Array[Byte] =
    val bytes = ByteArrayOutputStream()
    val out = GZIPOutputStream(bytes)
    out.write(text.getBytes(UTF_8))
    out.close()
    bytes.toByteArray

  "RedirectDump" should "find the newest run in the table's feed" in {
    val server = Server {
      case "https://dumps.wikimedia.org/xxwiki/latest/xxwiki-latest-redirect.sql.gz-rss.xml" =>
        ResponseStub.adjust(Feed.getBytes(UTF_8))
    }
    server.dump.latestRun("xx.wikipedia") shouldBe Some(LocalDate.of(2026, 12, 1))
  }

  it should "tell a feed whose run is not a date as damaged" in {
    val server = Server { case _ =>
      ResponseStub.adjust(Feed.replace("20261201", "20261301").getBytes(UTF_8))
    }
    a[DumpError.Damaged] should be thrownBy server.dump.latestRun("xx.wikipedia")
  }

  it should "find no run for a wiki without dumps" in {
    val server = Server { case _ => ResponseStub.adjust(Array.emptyByteArray, StatusCode.NotFound) }
    server.dump.latestRun("xx.wikipedia") shouldBe None
  }

  it should "read the table of that run, from its dated file" in {
    val text = Header + "INSERT INTO `redirect` VALUES (7,0,'Target','','');\n"
    val server = Server {
      case "https://dumps.wikimedia.org/xxwiki/20261201/xxwiki-20261201-redirect.sql.gz" =>
        ResponseStub.adjust(gzip(text))
    }
    val kept = Vector.newBuilder[RedirectRow]
    server.dump.rows("xx.wikipedia", LocalDate.of(2026, 12, 1))(kept.addOne(_): Unit) shouldBe 1
    kept.result() shouldBe Vector(row(7, Namespace.Main, "Target"))
    server.sent.asScala.toVector should have size 1
  }

  it should "give the rows as the file arrives, and not ask for it again when it breaks off" in {
    val rows = (1 to 20000).map(n => s"($n,0,'Ціль_${n * 7919 % 100003}','','')").mkString(",")
    val file = gzip(Header + s"INSERT INTO `redirect` VALUES $rows;\n")
    val half = file.length / 2
    def breaking() = new ByteArrayInputStream(file):
      override def read(into: Array[Byte], from: Int, length: Int): Int =
        if pos >= half then throw IOException("connection reset")
        else super.read(into, from, length.min(half - pos))
    val server = Server { case _ => ResponseStub.adjust(breaking()) }
    val kept = Vector.newBuilder[RedirectRow]
    a[DumpError.Damaged] should be thrownBy
      server.dump.rows("xx.wikipedia", LocalDate.of(2026, 12, 1))(kept.addOne(_): Unit)
    val delivered = kept.result()
    delivered should not be empty
    delivered.size should be < 20000
    delivered.map(_.from).distinct should have size delivered.size.toLong
    server.sent.asScala.toVector should have size 1
  }

  it should "tell a missing file and a failing server" in {
    val missing = Server { case _ =>
      ResponseStub.adjust(Array.emptyByteArray, StatusCode.NotFound)
    }
    a[DumpError.NoFile] should be thrownBy
      missing.dump.rows("xx.wikipedia", LocalDate.of(2026, 12, 1))(_ => ())
    val failing = Server { case _ =>
      ResponseStub.adjust(Array.emptyByteArray, StatusCode.Forbidden)
    }
    a[DumpError.Http] should be thrownBy failing.dump.latestRun("xx.wikipedia")
  }
