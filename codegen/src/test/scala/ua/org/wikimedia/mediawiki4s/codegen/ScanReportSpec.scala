package ua.org.wikimedia.mediawiki4s.codegen

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.LocalDate

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import scala.jdk.CollectionConverters.*
import scala.util.Using

import ScanFixtures.*

class ScanReportSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val temp = TempDirs()

  override protected def afterAll(): Unit = temp.deleteAll()

  private val date = LocalDate.of(2026, 12, 18)

  private val census = "Of 32 sites asked, 12 answered.\n\n- 1.43 ×6\n- 1.48 ×2\n"

  private val bindings = BindingRequests(
    Vector(
      BindingRequest("compare", "body", "main", Vector("action" -> "compare")),
      BindingRequest("query+info", "row", "main", Vector("action" -> "query")),
      BindingRequest("query+users", "row", "main", Vector("action" -> "query"))
    ),
    Vector("edit")
  )

  private val control = VersionEvidence(
    version = "1.47",
    image = Some("image=mediawiki:1.47\nid=sha256:47\n"),
    setup = Vector.empty,
    upFailed = false,
    diff = Some(
      diffJson(
        "1.47",
        changed = Vector(
          "query+allusers" -> Vector(change("values-added", Some("group"), None, Some("oracle")))
        )
      )
    ),
    probe = Some(
      probeJson(
        "1.47",
        result("compare", "body", "refused", codes = Vector("nosuchrevid")),
        result("query+info", "row", "accepted"),
        result("query+users", "row", "accepted")
      )
    ),
    response = Some(
      responseJson(
        "1.47",
        modules = Vector(
          observed("query+info", finding("NeverSent", "touched", accepted = Some("Entry(a)"))),
          observed("query+users", finding("Unread", "hidden", accepted = Some("Entry(b)")))
        )
      )
    )
  )

  private val old = VersionEvidence(
    version = "1.27",
    image = Some("image=mediawiki:1.27\nid=sha256:27\n"),
    setup = Vector("grant-missing" -> "oversight", "check-skipped" -> "interwiki-rows"),
    upFailed = false,
    diff = Some(
      diffJson(
        "1.27",
        library = Vector(
          mark("fixed-missing", "main", Some("errorformat"), labels = Vector("body", "row")),
          mark("parameter-missing", "compare", Some("fromslots"), labels = Vector("body")),
          mark("write-parameter-missing", "edit", Some("baserevid"))
        ),
        added = Vector("tokens"),
        removed = Vector("validatepassword"),
        changed = Vector(
          "block" -> Vector(change("parameter-renamed", None, Some("user"), Some("target"))),
          "query+allusers" -> Vector(
            change("values-added", Some("group"), None, Some("oracle")),
            change("values-removed", Some("excludegroup"), Some("interface-admin|oracle"), None),
            change("limit", Some("limit"), Some("max=500"), Some("max=5000"))
          )
        )
      )
    ),
    probe = Some(
      probeJson(
        "1.27",
        result("compare", "body", "refused", codes = Vector("baddiff")),
        result("query+info", "row", "warned", legacy = Vector("main" -> "Unrecognized parameter")),
        result("query+users", "row", "refused", codes = Vector("usbaduser_ususers"))
      )
    ),
    response = Some(
      responseJson(
        "1.27",
        gaps = Vector(gap("ordinary page", "pipeline")),
        modules = Vector(
          notObserved("compare"),
          observed("query+info", finding("NeverSent", "touched")),
          observed("query+users").copy(refusals = Vector(refusal("Anonymous", "usbaduser_ususers")))
        ),
        stale = Vector(staleJson("Stale", "query+info")),
        stateGaps = Vector("no kept row of 'ordinary page'")
      )
    )
  )

  /** A version whose up failed before the request layer wrote anything. */
  private val failed = VersionEvidence("1.30", None, Vector.empty, true, None, None, None)

  private val evidence = Vector(old, control, failed)

  private def render(versions: Vector[VersionEvidence]): String =
    ScanReport.render(date, versions, census, bindings)

  private def headings(text: String): Vector[String] =
    text.linesIterator.filter(_.startsWith("## ")).toVector

  /** The words of a bash array `{name}=(…)` of `scripts/version-scan.sh`, which may span lines. */
  private def scriptArray(name: String): Vector[String] =
    val script = Files.readString(Path.of("scripts/version-scan.sh"))
    val start = script.indexOf(s"\n$name=(")
    start should be >= 0
    val open = script.indexOf('(', start)
    script.substring(open + 1, script.indexOf(')', open)).split("\\s+").filter(_.nonEmpty).toVector

  "scripts/version-scan.sh" should "run the versions of each layer the report reads" in {
    scriptArray("ALL_VERSIONS") shouldBe ScanReport.RequestVersions
    scriptArray("RESPONSE_VERSIONS") shouldBe ScanReport.ResponseVersions
  }

  "ScanReport" should "render the sections in order with an empty Conclusions" in {
    val text = render(evidence)

    headings(text) shouldBe Vector(
      "## The versions scanned",
      "## Context: the census",
      "## Summary by range",
      "## Request layer",
      "## Response layer",
      "## Details per version",
      "## Rules",
      "## Conclusions"
    )
    text.stripTrailing should endWith("## Conclusions")
  }

  it should "render the same text for the same evidence, whatever the order the files were read" in {
    // The records of each file in the other order, and the lists the writers sort; a request's
    // parameters keep theirs, which is the order they were sent in.
    val sets = Set("added", "removed", "labels", "states", "stateGaps")
    def reversed(value: ujson.Value): ujson.Value = value match
      case ujson.Obj(fields) =>
        ujson.Obj.from(fields.toVector.reverse.map { (key, v) =>
          key -> (v match
            case ujson.Arr(items) if sets(key) => ujson.Arr.from(items.reverse)
            case other                         => reversed(other))
        })
      case ujson.Arr(items) if items.forall(_.objOpt.isDefined) =>
        ujson.Arr.from(items.reverse.map(reversed))
      case other => other
    def shuffled(e: VersionEvidence): VersionEvidence =
      e.copy(
        setup = e.setup.reverse,
        diff = e.diff.map(reversed),
        probe = e.probe.map(reversed),
        response = e.response.map(reversed)
      )

    val shuffledText = render(evidence.reverse.map(shuffled))

    shuffledText shouldBe render(evidence)
    shuffledText should include("request action=edit&title=Oracle {run}/Ordinary")
  }

  it should "include the census verbatim" in {
    render(evidence) should include("## Context: the census\n\n" + census)
  }

  it should "rate the control ok in every cell" in {
    val text = render(evidence)
    val requestRows = section(text, "## Request layer").filter(_.startsWith("| `"))

    requestRows should not be empty
    // the columns of 1.27, 1.30 and 1.47 among the 22; 1.47 is ok for each binding
    val header = section(text, "## Request layer").find(_.startsWith("| Binding")).get
    val column = header.split('|').map(_.trim).indexOf("1.47")
    requestRows.foreach(row => row.split('|').map(_.trim).apply(column) shouldBe "ok")

    val responseHeader = section(text, "## Response layer").find(_.startsWith("| Binding")).get
    val responseColumn = responseHeader.split('|').map(_.trim).indexOf("1.47")
    section(text, "## Response layer")
      .filter(_.startsWith("| `"))
      .foreach(row => row.split('|').map(_.trim).apply(responseColumn) shouldBe "ok")
  }

  it should "rate 1.43 against the control 1.47, as an ordinary response version" in {
    ScanReport.ResponseVersions should contain allOf ("1.43", "1.47")
    val weird = result("query+users", "row", "refused", codes = Vector("weird"))
    val v143 = VersionEvidence(
      version = "1.43",
      image = Some("image=mediawiki:1.43\nid=sha256:43\n"),
      setup = Vector.empty,
      upFailed = false,
      diff = Some(diffJson("1.43")),
      probe = Some(
        probeJson(
          "1.43",
          result("compare", "body", "accepted"),
          result("query+info", "row", "accepted"),
          weird
        )
      ),
      response = None
    )
    // the control refused the unit alike: 1.43's refusal is its outcome, and works
    val refusing = control.copy(probe =
      Some(
        probeJson(
          "1.47",
          result("compare", "body", "refused", codes = Vector("nosuchrevid")),
          result("query+info", "row", "accepted"),
          weird
        )
      )
    )
    def usersCell(versions: Vector[VersionEvidence]): String =
      val rows = section(render(versions), "## Request layer")
      val header = rows.find(_.startsWith("| Binding")).get.split('|').map(_.trim)
      rows
        .find(_.startsWith("| `query+users`"))
        .get
        .split('|')
        .map(_.trim)
        .apply(header.indexOf("1.43"))

    render(Vector(v143, refusing)) should include("1.47 is the control")
    usersCell(Vector(v143, refusing)) shouldBe "ok"
    // the control answered it: the same refusal is no longer 1.47's outcome
    usersCell(Vector(v143, control)) should not be "ok"
  }

  it should "mark an old version's cells with their tiers and the undetermined" in {
    val text = render(evidence)
    val rows = section(text, "## Request layer")
    val header = rows.find(_.startsWith("| Binding")).get.split('|').map(_.trim)
    def cell(binding: String, version: String): String =
      rows
        .find(_.startsWith(s"| `$binding`"))
        .get
        .split('|')
        .map(_.trim)
        .apply(header.indexOf(version))

    cell("compare", "1.27") shouldBe "R"
    cell("query+info", "1.27") shouldBe "PS"
    cell("query+users", "1.27") shouldBe "R"
    cell("edit", "1.27") shouldBe "R"
    cell("compare", "1.30") shouldBe "?1"
    cell("compare", "1.31") shouldBe "-"
  }

  it should "list the details with their evidence and never an answer's body" in {
    val text = render(evidence)

    text should include("grant-missing")
    text should include("not installed")
    text should include("inferred")
    text should include("Setup artefacts")
    text should include("- `query+allusers` values-added `group`: oracle")
    text should include("- `query+allusers` values-removed `excludegroup`: oracle")
    val allusers = text.linesIterator.filter(_.startsWith("- `query+allusers`:")).toVector
    allusers should have size 1
    allusers.head should include("values-removed `excludegroup`: interface-admin")
    allusers.head should not include "oracle"
    text should include("Entry(a)")
    text should include("no kept row of 'ordinary page'")
    text should not include "secret-body"
  }

  it should "copy the layers' JSON and never paraminfo or response-oracle" in {
    val root = temp.create("scan-report")
    val version = root.resolve("target/version-scan/1.47")
    Files.createDirectories(version.resolve("paraminfo/modules"))
    Files.createDirectories(version.resolve("response-oracle"))
    Files.writeString(version.resolve("paraminfo/scan.json"), "{}")
    Files.writeString(version.resolve("response-oracle/summary.md"), "summary")
    Files.writeString(version.resolve("image.txt"), "image=mediawiki:1.47\n")
    Files.writeString(version.resolve("up-failed.txt"), "a stderr line")
    Files.writeString(version.resolve("setup-findings.tsv"), "")
    Files.writeString(version.resolve("request-diff.json"), ujson.write(control.diff.get))
    Files.writeString(version.resolve("request-probe.json"), ujson.write(control.probe.get))
    Files.writeString(version.resolve("response.json"), ujson.write(control.response.get))
    Files.writeString(
      root.resolve("target/version-scan/binding-requests.json"),
      ujson.write(
        ujson.Obj(
          "requests" -> ujson.Arr(
            ujson.Obj(
              "module" -> "query+info",
              "label" -> "row",
              "form" -> "main",
              "pairs" -> ujson.Arr(ujson.Arr("action", "query"))
            )
          ),
          "writes" -> ujson.Arr("edit")
        )
      )
    )
    Files.createDirectories(root.resolve("docs/version-scan"))
    Files.writeString(root.resolve("docs/version-scan/census.md"), census)

    val report = ScanReport.write(root, date)

    report shouldBe root.resolve("docs/version-scan/2026-12-18-report.md")
    Files.readString(report, StandardCharsets.UTF_8) should include(census)
    files(root.resolve("docs/version-scan/2026-12-18")) shouldBe Vector(
      "1.47/request-diff.json",
      "1.47/request-probe.json",
      "1.47/response.json",
      "1.47/setup-findings.tsv"
    )
  }

  it should "refuse to write a report without the control's request layer" in {
    val root = temp.create("scan-report-control")
    Files.createDirectories(root.resolve("target/version-scan/1.27"))
    Files.writeString(
      root.resolve("target/version-scan/binding-requests.json"),
      """{"requests":[],"writes":[]}"""
    )
    Files.createDirectories(root.resolve("docs/version-scan"))
    Files.writeString(root.resolve("docs/version-scan/census.md"), census)

    val error = intercept[CrawlError](ScanReport.write(root, date))

    error.getMessage should include("1.47")
    Files.exists(root.resolve("docs/version-scan/2026-12-18-report.md")) shouldBe false
  }

  it should "count the version's pipeline and session changes into every binding's tier" in {
    val range = section(render(evidence), "### 1.27 to 1.48").takeWhile(!_.startsWith("- **"))
    def row(tier: String) = range.find(_.startsWith(s"| $tier |")).getOrElse("")

    range.mkString("\n") should include(
      "Bindings whose highest tier this is (the version's pipeline and session changes included)"
    )
    range.mkString("\n") should include("A binding appears only under its highest tier.")
    row("works") should not include "`edit`"
    row("pipeline or session") should include("`edit`")
    row("pipeline or session") should include("`query+users`")
  }

  it should "be Main's scan-report, which refuses a date it cannot read" in {
    val root = temp.create("scan-report-main")
    val out = ByteArrayOutputStream()
    val err = PrintStream(out, true, StandardCharsets.UTF_8)

    Main.execute(List("scan-report", "18.12.2026"), root, err) shouldBe 1
    Main.execute(List("scan-report", "2026-12-18", "more"), root, err) shouldBe 2
    out.toString(StandardCharsets.UTF_8) should include("scan-report [{date}]")
  }

  private def section(text: String, heading: String): Vector[String] =
    text.linesIterator.toVector
      .dropWhile(_ != heading)
      .drop(1)
      .takeWhile(!_.startsWith("## "))

  private def files(directory: Path): Vector[String] =
    Using.resource(Files.walk(directory))(
      _.iterator().asScala
        .filter(Files.isRegularFile(_))
        .map(directory.relativize(_).toString)
        .toVector
        .sorted
    )
