package ua.org.wikimedia.mediawiki4s.codegen

import java.io.{ByteArrayInputStream, ByteArrayOutputStream, InputStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPOutputStream

import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{ResponseStub, StubBody, SyncBackendStub}
import sttp.model.StatusCode

class TableCrawlSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val temp = TempDirs()
  override def afterAll(): Unit = temp.deleteAll()

  private val Agent = "ExampleBot/1.0 (https://example.org/ExampleBot)"
  private val Wikis = Vector("xxwiki", "yywiki")
  private val Commit = "0123456789abcdef0123456789abcdef01234567"
  private val Raw = "https://raw.githubusercontent.com"
  private val Dumps = "https://dumps.wikimedia.org"

  private val Sources =
    s"# a comment\ncore\texample/wiki\t$Commit\tsql/tables.json\tMIT\n" +
      s"extra\texample/extra\t$Commit\tclient/sql/extra.json\tGPL-2.0-or-later\n"
  private val CoreAddress = s"$Raw/example/wiki/$Commit/sql/tables.json"
  private val ExtraAddress = s"$Raw/example/extra/$Commit/client/sql/extra.json"

  /** A schema file, spaced as no writer would, so that only an unedited copy equals it. */
  private def schema(table: String): String =
    s"""[ {"name":  "$table", "comment": "é",\n\t"columns": [] } ]\n\n"""

  private def create(table: String): String =
    s"""CREATE TABLE `$table` (
       |  `x_id` int(8) unsigned NOT NULL COMMENT 'one; two é',
       |  PRIMARY KEY (`x_id`)
       |) ENGINE=InnoDB DEFAULT CHARSET=binary;""".stripMargin

  private def dump(table: String): String =
    s"""-- Host: db.example.org    Database: xxwiki
       |DROP TABLE IF EXISTS `$table`;
       |/*!40101 SET character_set_client = utf8mb4 */;
       |${create(table)}
       |/*!40101 SET character_set_client = @saved_cs_client */;
       |INSERT INTO `$table` VALUES (1);
       |""".stripMargin

  private def gzip(bytes: Array[Byte]): Array[Byte] =
    val out = ByteArrayOutputStream()
    Using.resource(GZIPOutputStream(out))(_.write(bytes))
    out.toByteArray

  private def gzip(text: String): Array[Byte] = gzip(text.getBytes(UTF_8))

  private def ok(text: String): Response[StubBody] = ResponseStub.adjust(text, StatusCode.Ok)
  private def ok(bytes: Array[Byte]): Response[StubBody] =
    ResponseStub.adjust(bytes, StatusCode.Ok)

  private def listing(runs: String*): String =
    runs.map(run => s"""<a href="$run/">$run/</a>  01-Dec-2026""").mkString("\n") +
      """<a href="latest/">latest/</a>"""

  /** A run's status with a job for each table, done but for `unfinished`, and one that is no
    * table's and never done.
    */
  private def status(wiki: String, run: String, tables: Seq[String], unfinished: String*): String =
    val jobs = tables.map { table =>
      val done = !unfinished.contains(table)
      s"${table.replace("_", "")}table" -> ujson.Obj(
        "status" -> (if done then "done" else "waiting"),
        "files" ->
          (if done then ujson.Obj(s"$wiki-$run-$table.sql.gz" -> ujson.Obj()) else ujson.Obj())
      )
    }
    val history = "metahistorybz2dump" -> ujson.Obj("status" -> "in-progress")
    ujson.write(ujson.Obj("jobs" -> ujson.Obj.from(jobs :+ history)))

  private def fileOf(wiki: String, run: String, table: String): String =
    s"$Dumps/$wiki/$run/$wiki-$run-$table.sql.gz"

  private def runPages(wiki: String, run: String, tables: String*) =
    Map(
      s"$Dumps/$wiki/" -> ok(listing(run)),
      s"$Dumps/$wiki/$run/dumpstatus.json" -> ok(status(wiki, run, tables))
    ) ++ tables.map(table => fileOf(wiki, run, table) -> ok(gzip(dump(table))))

  /** Two schema files; `xxwiki` publishes `page` and `page_props`, `yywiki` `page` and `wb_x`. */
  private val site: Map[String, Response[StubBody]] =
    Map(CoreAddress -> ok(schema("page")), ExtraAddress -> ok(schema("wb_x"))) ++
      runPages("xxwiki", "20261201", "page_props", "page") ++
      runPages("yywiki", "20261101", "page", "wb_x")

  /** Answers the addresses of `pages`, any other with a 404, and keeps what was asked. */
  private final class FakeSite(pages: Map[String, Response[StubBody]]):
    val requests: ArrayBuffer[GenericRequest[?, ?]] = ArrayBuffer.empty
    def asked: Vector[String] = requests.toVector.map(_.uri.toString)
    val backend: SyncBackend = SyncBackendStub.whenRequestMatchesPartial { case request =>
      requests += request
      pages.getOrElse(request.uri.toString, ResponseStub.adjust("absent", StatusCode.NotFound))
    }

  /** A `snapshots/tables` folder with these files. */
  private def folder(files: (String, String)*): Path =
    val directory = temp.create("table-crawl-spec").resolve("snapshots").resolve("tables")
    files.foreach { (name, text) =>
      val file = directory.resolve(name)
      Files.createDirectories(file.getParent)
      Files.writeString(file, text)
    }
    directory

  private def contents(directory: Path): Map[String, String] =
    Using.resource(Files.walk(directory)) { stream =>
      stream
        .iterator()
        .asScala
        .filter(Files.isRegularFile(_))
        .map(file => directory.relativize(file).toString -> Files.readString(file))
        .toMap
    }

  private def record(directory: Path, fake: FakeSite): TablesRecorded =
    TableCrawl.record(directory, Wikis, Agent, fake.backend)

  private def published(directory: Path): Vector[Vector[String]] =
    TsvFile.entries(Files.readString(directory.resolve("published.tsv")), 5).map(_.fields)

  /** Fails with a `CrawlError` that says `parts`, and leaves the folder as it was. */
  private def refused(
      pages: Map[String, Response[StubBody]],
      directory: Path = folder("sources.tsv" -> Sources)
  )(parts: String*): Unit =
    val before = contents(directory)
    val message = intercept[CrawlError](record(directory, FakeSite(pages))).getMessage
    parts.foreach(part => message should include(part))
    contents(directory) shouldBe before

  "record" should "ask for each source, each wiki's run and each table once, in order" in {
    val fake = FakeSite(site)
    record(folder("sources.tsv" -> Sources), fake)
    fake.asked shouldBe Vector(
      CoreAddress,
      ExtraAddress,
      s"$Dumps/xxwiki/",
      s"$Dumps/xxwiki/20261201/dumpstatus.json",
      s"$Dumps/yywiki/",
      s"$Dumps/yywiki/20261101/dumpstatus.json",
      fileOf("xxwiki", "20261201", "page"),
      fileOf("xxwiki", "20261201", "page_props"),
      fileOf("yywiki", "20261101", "wb_x")
    )
    fake.requests.flatMap(_.header("User-Agent")).toVector shouldBe Vector.fill(9)(Agent)
  }

  it should "write the schemas as downloaded, the tables and their CREATE TABLE alone" in {
    val directory = folder("sources.tsv" -> Sources)
    record(directory, FakeSite(site)) shouldBe TablesRecorded(schemas = 2, tables = 3, true)
    published(directory) shouldBe Vector(
      Vector("page", "xxwiki", "20261201", "pagetable", "current"),
      Vector("page_props", "xxwiki", "20261201", "pagepropstable", "current"),
      Vector("wb_x", "yywiki", "20261101", "wbxtable", "current")
    )
    Files.readString(directory.resolve("published.tsv")) should startWith("# ")
    contents(directory) - "published.tsv" shouldBe Map(
      "sources.tsv" -> Sources,
      "schemas/core.json" -> schema("page"),
      "schemas/extra.json" -> schema("wb_x"),
      "created/page.sql" -> s"${create("page")}\n",
      "created/page_props.sql" -> s"${create("page_props")}\n",
      "created/wb_x.sql" -> s"${create("wb_x")}\n"
    )
  }

  it should "change nothing the second time" in {
    val directory = folder("sources.tsv" -> Sources)
    record(directory, FakeSite(site)).changed shouldBe true
    val before = contents(directory)
    record(directory, FakeSite(site)).changed shouldBe false
    contents(directory) shouldBe before
  }

  it should "read a table's file only up to the end of its CREATE TABLE" in {
    // random rows, so that the packed file is long too
    val rows = Array.ofDim[Byte](1 << 20)
    Random(1).nextBytes(rows)
    val packed = gzip(dump("page").getBytes(UTF_8) ++ rows)
    val served = AtomicLong(0)
    val body: InputStream = new ByteArrayInputStream(packed):
      override def read(): Int =
        served.incrementAndGet()
        super.read()
      override def read(into: Array[Byte], offset: Int, length: Int): Int =
        val count = super.read(into, offset, length)
        served.addAndGet(count.toLong)
        count
    val address = fileOf("xxwiki", "20261201", "page")
    val directory = folder("sources.tsv" -> Sources)
    record(directory, FakeSite(site + (address -> ResponseStub.adjust(body, StatusCode.Ok))))
    Files.readString(directory.resolve("created/page.sql")) shouldBe s"${create("page")}\n"
    served.get should (be > 0L and be < 32L * 1024)
  }

  it should "pass over a run that is not complete or has no status yet" in {
    val address = (run: String) => s"$Dumps/xxwiki/$run/dumpstatus.json"
    val pages = site ++ Map(
      s"$Dumps/xxwiki/" -> ok(listing("20261001", "20261101", "20261201", "20261220")),
      address("20261201") -> ok(status("xxwiki", "20261201", Seq("page", "page_props"), "page")),
      address("20261101") -> ok(status("xxwiki", "20261101", Seq("page"))),
      fileOf("xxwiki", "20261101", "page") -> ok(gzip(dump("page")))
    )
    val directory = folder("sources.tsv" -> Sources)
    val fake = FakeSite(pages)
    record(directory, fake)
    published(directory) shouldBe Vector(
      Vector("page", "xxwiki", "20261101", "pagetable", "current"),
      Vector("wb_x", "yywiki", "20261101", "wbxtable", "current")
    )
    fake.asked.filter(_.startsWith(s"$Dumps/xxwiki/2026")) shouldBe Vector(
      address("20261220"),
      address("20261201"),
      address("20261101"),
      fileOf("xxwiki", "20261101", "page")
    )
  }

  it should "keep a listed table that no wiki publishes any more, with its file" in {
    val directory = folder(
      "sources.tsv" -> Sources,
      "published.tsv" ->
        ("gone\tzzwiki\t20260101\tgoneitemstable\tcurrent\n" +
          "page\txxwiki\t20260101\toldtable\tkept\n"),
      "created/gone.sql" -> "CREATE TABLE as it was\n"
    )
    val fake = FakeSite(site)
    record(directory, fake).tables shouldBe 4
    published(directory).take(2) shouldBe
      Vector(
        Vector("gone", "zzwiki", "20260101", "goneitemstable", "kept"),
        Vector("page", "xxwiki", "20261201", "pagetable", "current")
      )
    Files.readString(directory.resolve("created/gone.sql")) shouldBe "CREATE TABLE as it was\n"
    fake.asked.filter(_.contains("zzwiki")) shouldBe empty
  }

  it should "tell a kept table by the runs, whatever its date" in {
    // both were last in the run of the wiki's newest recorded date
    val directory = folder(
      "sources.tsv" -> Sources,
      "published.tsv" ->
        ("gone\tyywiki\t20261101\tgonetable\tcurrent\n" +
          "lost\tyywiki\t20261101\tlosttable\tcurrent\n"),
      "created/gone.sql" -> "gone\n",
      "created/lost.sql" -> "lost\n"
    )
    record(directory, FakeSite(site))
    published(directory).map(line => (line.head, line.last)) shouldBe Vector(
      ("gone", "kept"),
      ("lost", "kept"),
      ("page", "current"),
      ("page_props", "current"),
      ("wb_x", "current")
    )
  }

  it should "read the file of a table added by hand from the run its line names" in {
    val directory =
      folder(
        "sources.tsv" -> Sources,
        "published.tsv" -> "added\tzzwiki\t20260101\taddedtable\tkept\n"
      )
    val address = fileOf("zzwiki", "20260101", "added")
    record(directory, FakeSite(site + (address -> ok(gzip(dump("added"))))))
    Files.readString(directory.resolve("created/added.sql")) shouldBe s"${create("added")}\n"
    published(directory).head shouldBe Vector("added", "zzwiki", "20260101", "addedtable", "kept")
  }

  it should "keep the name a run gives a table's job, which the table does not tell" in {
    val run = ujson.Obj(
      "status" -> "done",
      "files" -> ujson.Obj("xxwiki-20261201-page.sql.gz" -> ujson.Obj())
    )
    def named(job: String) = site + (s"$Dumps/xxwiki/20261201/dumpstatus.json" ->
      ok(ujson.write(ujson.Obj("jobs" -> ujson.Obj(job -> run)))))
    val directory = folder("sources.tsv" -> Sources)
    record(directory, FakeSite(named("pagestable")))
    published(directory).head shouldBe Vector("page", "xxwiki", "20261201", "pagestable", "current")
    refused(named("page\ttable"))("dumpstatus.json", "job")
  }

  it should "remove the recorded files that are no longer listed, and no others" in {
    val directory = folder(
      "sources.tsv" -> Sources,
      "schemas/old.json" -> "[]",
      "created/old.sql" -> "",
      "created/README.md" -> "kept"
    )
    record(directory, FakeSite(site)).changed shouldBe true
    contents(directory).keySet.filter(name =>
      name.contains("old") || name.contains("README")
    ) shouldBe Set("created/README.md")
  }

  it should "refuse a schema file that is not a JSON array of tables" in {
    Vector("not json", "{}", "[]", "[1]", """[{"name": "page"}]""", """[{"columns": []}]""")
      .foreach(text => refused(site + (ExtraAddress -> ok(text)))(ExtraAddress))
  }

  it should "refuse a dump without the CREATE TABLE of its table" in {
    val address = fileOf("yywiki", "20261101", "wb_x")
    def dumped(bytes: Array[Byte]) = site + (address -> ok(bytes))
    refused(dumped(gzip("-- nothing\n")))(address, "no CREATE TABLE")
    refused(dumped(gzip(dump("other"))))(address, "no CREATE TABLE")
    refused(dumped(gzip(dump("wb_x").takeWhile(_ != ')'))))(address, "no CREATE TABLE")
    // the statement comes after more than is read
    refused(dumped(gzip("-- nothing\n" * 200000 + dump("wb_x"))))(address, "1048576")
    // cut in the header, and not gzip at all
    refused(dumped(gzip(dump("wb_x")).take(40)))(address)
    refused(dumped("not gzip, whatever it is".getBytes(UTF_8)))(address)
  }

  it should "refuse an answer that is not a success" in {
    refused(site - ExtraAddress)(ExtraAddress, "404")
    refused(site - s"$Dumps/yywiki/")(s"$Dumps/yywiki/", "404")
    val address = fileOf("yywiki", "20261101", "wb_x")
    refused(site + (address -> ResponseStub.adjust("", StatusCode.ServiceUnavailable)))(
      address,
      "503"
    )
    refused(
      site + (s"$Dumps/yywiki/20261101/dumpstatus.json" ->
        ResponseStub.adjust("", StatusCode.ServiceUnavailable))
    )("dumpstatus.json", "503")
  }

  it should "refuse a wiki without a complete run and a status of another shape" in {
    val address = s"$Dumps/yywiki/20261101/dumpstatus.json"
    refused(site - address)("yywiki", "no complete run")
    refused(site + (address -> ok(status("yywiki", "20261101", Seq.empty))))("no complete run")
    refused(site + (address -> ok("<html>")))(address)
    refused(site + (address -> ok("""{"jobs": []}""")))(address)
    refused(site + (address -> ok("""{"jobs": {"pagetable": {"status": "done"}}}""")))(
      address,
      "pagetable"
    )
    refused(site + (address -> ok(status("yywiki", "20261101", Seq("../page")))))(address)
  }

  it should "refuse a bad line of its lists before it asks for anything" in {
    def bad(files: (String, String)*)(parts: String*): Unit =
      val directory = folder(files*)
      val fake = FakeSite(site)
      val message = intercept[CrawlError](record(directory, fake)).getMessage
      parts.foreach(part => message should include(part))
      fake.asked shouldBe empty
    bad()("sources.tsv")
    bad("sources.tsv" -> "# nothing\n")("sources.tsv")
    bad("sources.tsv" -> "core\texample/wiki\tmaster\tsql/tables.json\tMIT\n")(
      "sources.tsv",
      "line 1"
    )
    bad("sources.tsv" -> s"../core\texample/wiki\t$Commit\ta.json\tMIT\n")("sources.tsv", "line 1")
    bad("sources.tsv" -> s"core\texample\t$Commit\ta.json\tMIT\n")("sources.tsv", "line 1")
    bad("sources.tsv" -> s"core\texample/wiki\t$Commit\t../a.json\tMIT\n")("sources.tsv", "line 1")
    bad("sources.tsv" -> s"core\texample/wiki\t$Commit\ta.json\n")("sources.tsv", "line 1")
    bad("sources.tsv" -> s"core\texample/wiki\t$Commit\ta.json\tnone\n")("sources.tsv", "line 1")
    bad("sources.tsv" -> s"core\texample/wiki\t$Commit\n")("sources.tsv", "line 1")
    bad(
      "sources.tsv" ->
        s"core\texample/wiki\t$Commit\ta.json\tMIT\ncore\texample/wiki\t$Commit\tb.json\tMIT\n"
    )("sources.tsv", "core")
    bad("sources.tsv" -> Sources, "published.tsv" -> "page\txxwiki\tlatest\tpagetable\tcurrent\n")(
      "published.tsv"
    )
    bad("sources.tsv" -> Sources, "published.tsv" -> "page\txxwiki\t20261201\tpagetable\n")(
      "published.tsv"
    )
    bad("sources.tsv" -> Sources, "published.tsv" -> "page\txxwiki\t20261201\tpagetable\told\n")(
      "published.tsv",
      "line 1"
    )
    bad("sources.tsv" -> Sources, "published.tsv" -> "page\txxwiki\t20261201\tpage\tcurrent\n")(
      "published.tsv"
    )
    bad(
      "sources.tsv" -> Sources,
      "published.tsv" -> "../page\txxwiki\t20261201\tpagetable\tcurrent\n"
    )(
      "published.tsv"
    )
  }

  "The recorded tables" should "be current, but globalimagelinks, which is kept" in {
    val directory = Path.of(getClass.getResource("/tables/published.tsv").toURI).getParent
    TableSchema.published(directory).filter(_.kept).map(_.table) shouldBe
      Vector("globalimagelinks")
  }

  it should "be listed as the crawl writes them" in {
    val file = Path.of(getClass.getResource("/tables/published.tsv").toURI)
    TableCrawl.listing(TableSchema.published(file.getParent)) shouldBe Files.readString(file)
  }

  "snapshotTables" should "read the three wikis as the project and print one line" in {
    val pages = Map(CoreAddress -> ok(schema("page")), ExtraAddress -> ok(schema("wb_x"))) ++
      runPages("ukwiki", "20261201", "page") ++
      runPages("wikidatawiki", "20261201", "page", "wb_x") ++
      runPages("commonswiki", "20261201", "page", "extra")
    val directory = folder("sources.tsv" -> Sources)
    val root = directory.getParent.getParent
    def run(env: Map[String, String]): (String, FakeSite) =
      val fake = FakeSite(pages)
      val out = ByteArrayOutputStream()
      Console.withOut(out)(Main.snapshotTables(root, env, fake.backend))
      (out.toString(UTF_8), fake)

    val (first, asProject) = run(Map.empty)
    first shouldBe "snapshots/tables: 2 schema files, 3 tables; changed\n"
    asProject.requests.flatMap(_.header("User-Agent")).toSet shouldBe Set(Main.ProjectAgent)
    published(directory).map(_.take(2)) shouldBe Vector(
      Vector("extra", "commonswiki"),
      Vector("page", "ukwiki"),
      Vector("wb_x", "wikidatawiki")
    )

    val (second, asOperator) = run(Map("MEDIAWIKI4S_USER_AGENT" -> Agent))
    second shouldBe "snapshots/tables: 2 schema files, 3 tables; unchanged\n"
    asOperator.requests.flatMap(_.header("User-Agent")).toSet shouldBe Set(Agent)
  }
