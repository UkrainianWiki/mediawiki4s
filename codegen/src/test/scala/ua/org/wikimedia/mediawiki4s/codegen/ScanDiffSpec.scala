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

import TestModules.{action, param}

class ScanDiffSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val temp = TempDirs()

  override protected def afterAll(): Unit = temp.deleteAll()

  // the modules

  private def enumeration(index: Int, name: String, values: String*): SnapshotParam =
    param(index, name, "enum", values.toVector)

  private def selector(index: Int, name: String, values: String*): SnapshotParam =
    enumeration(index, name, values*).copy(multi = true, selectsSubmodules = true)

  private def submodule(group: String, name: String, prefix: String, params: SnapshotParam*) =
    action(s"query+$name", params*).copy(name = name, prefix = prefix, group = Some(group))

  private val main = action(
    "main",
    selector(1, "action", "query", "edit").copy(multi = false),
    selector(2, "format", "json", "jsonfm").copy(multi = false),
    enumeration(3, "errorformat", "bc", "plaintext", "wikitext"),
    enumeration(4, "assert", "anon", "bot", "user"),
    param(5, "assertuser", "user")
  )

  /** The format module, whose parameter `formatversion` is. */
  private val json = action("json", enumeration(1, "formatversion", "1", "2", "latest"))

  private val query = action(
    "query",
    selector(1, "prop", "revisions"),
    selector(2, "list", "categorymembers"),
    selector(3, "generator", "categorymembers", "revisions").copy(multi = false),
    param(4, "titles").copy(multi = true)
  )

  private val revisions = submodule(
    "prop",
    "revisions",
    "rv",
    enumeration(1, "prop", "ids", "slotsize", "user").copy(multi = true),
    param(2, "limit", "limit").copy(min = Some(1), max = Some(500), highMax = Some(5000))
  )

  private val categoryMembers = submodule(
    "list",
    "categorymembers",
    "cm",
    param(1, "title"),
    param(2, "limit", "limit").copy(min = Some(1), max = Some(500), highMax = Some(5000))
  ).copy(generator = true)

  private val edit = action(
    "edit",
    param(1, "title"),
    param(2, "text"),
    param(3, "token").copy(required = true, tokenType = Some("csrf"))
  ).copy(mustBePosted = true, writeRights = true)

  private val base = Vector(main, json, query, revisions, categoryMembers, edit)

  /** The version's modules, with `json` as the baseline has it unless one is given. */
  private def scan(modules: SnapshotModule*): ScanSet =
    val withFormat =
      if modules.exists(_.path == json.path) then modules.toVector else json +: modules.toVector
    ScanSet("1.35", Some("1.35.14"), withFormat, Vector.empty, Vector.empty, Vector.empty)

  private def without(module: SnapshotModule, names: String*): SnapshotModule =
    module.copy(parameters = module.parameters.filterNot(p => names.contains(p.name)))

  private def replaced(module: SnapshotModule, p: SnapshotParam): SnapshotModule =
    module.copy(parameters = module.parameters.map(q => if q.name == p.name then p else q))

  private def get(module: SnapshotModule, name: String): SnapshotParam =
    module.parameters.find(_.name == name).getOrElse(throw new NoSuchElementException(name))

  // the library

  private val Fixed =
    Vector("format" -> "json", "formatversion" -> "2", "errorformat" -> "plaintext")

  private def request(module: String, label: String, pairs: (String, String)*): BindingRequest =
    BindingRequest(module, label, "main", pairs.toVector ++ Fixed)

  private def library(requests: BindingRequest*): BindingRequests =
    BindingRequests(requests.toVector, Vector.empty)

  private val revisionsUnits = library(
    request(
      "query+revisions",
      "ids",
      "action" -> "query",
      "prop" -> "revisions",
      "titles" -> "Main Page",
      "rvprop" -> "ids"
    ),
    request(
      "query+revisions",
      "slotsize",
      "action" -> "query",
      "prop" -> "revisions",
      "titles" -> "Main Page",
      "rvprop" -> "ids|slotsize",
      "rvlimit" -> "max"
    )
  )

  // the modules' diff

  "ScanDiff" should "list modules added and removed" in {
    val added = action("clearhasmsg")
    val diff = ScanDiff(base, scan(main, query, revisions, categoryMembers, added), library())

    diff.added shouldBe Vector("clearhasmsg")
    diff.removed shouldBe Vector("edit")
    diff.changed shouldBe empty
  }

  it should "report a renamed parameter when exactly one pair matches" in {
    val before = action("compare", param(1, "rvold"), param(2, "kept", "integer"))
    val after = action("compare", param(1, "rvnew"), param(2, "kept", "integer"))

    ScanDiff(Vector(before), scan(after), library()).changed shouldBe Vector(
      ModuleDiff("compare", Vector(Change("parameter-renamed", None, Some("rvold"), Some("rvnew"))))
    )
  }

  it should "report removed and added, not renamed, when two pairs match" in {
    val before = action("compare", param(1, "rvold"))
    val after = action("compare", param(1, "rvnew"), param(2, "rvother"))

    ScanDiff(Vector(before), scan(after), library()).changed shouldBe Vector(
      ModuleDiff(
        "compare",
        Vector(
          Change("parameter-added", Some("rvnew"), None, None),
          Change("parameter-added", Some("rvother"), None, None),
          Change("parameter-removed", Some("rvold"), None, None)
        )
      )
    )
  }

  it should "report limit, type, multi, required and value changes" in {
    val changedRevisions = revisions.copy(parameters =
      Vector(
        enumeration(1, "prop", "comment", "ids", "user").copy(required = true),
        param(2, "limit", "integer").copy(min = Some(1), max = Some(50), highMax = Some(5000))
      )
    )
    val changedEdit = edit.copy(
      mustBePosted = false,
      parameters =
        edit.parameters.map(p => if p.name == "token" then p.copy(tokenType = Some("edit")) else p)
    )
    val diff = ScanDiff(
      base,
      scan(main, query, changedRevisions, categoryMembers, changedEdit),
      library()
    )

    diff.changed shouldBe Vector(
      ModuleDiff(
        "edit",
        Vector(
          Change("flag:mustbeposted", None, Some("true"), Some("false")),
          Change("tokentype", Some("token"), Some("csrf"), Some("edit"))
        )
      ),
      ModuleDiff(
        "query+revisions",
        Vector(
          Change("limit", Some("limit"), Some("max=500"), Some("max=50")),
          Change("multi", Some("prop"), Some("true"), Some("false")),
          Change("required", Some("prop"), Some("false"), Some("true")),
          Change("type", Some("limit"), Some("limit"), Some("integer")),
          Change("values-added", Some("prop"), None, Some("comment")),
          Change("values-removed", Some("prop"), Some("slotsize"), None)
        )
      )
    )
  }

  it should "report a changed prefix, which changes every wire name of the module" in {
    val diff = ScanDiff(base, scan(main, query, revisions.copy(prefix = "rev"), edit), library())

    diff.changed shouldBe Vector(
      ModuleDiff("query+revisions", Vector(Change("prefix", None, Some("rv"), Some("rev"))))
    )
  }

  // what the library sends

  it should "mark a value a binding sends that the version lacks, with the units that send it" in {
    // binding request rvprop=ids|slotsize; scanned query+revisions lacks slotsize
    val scanned = replaced(revisions, enumeration(1, "prop", "ids", "user").copy(multi = true))
    val diff = ScanDiff(base, scan(main, query, scanned, categoryMembers, edit), revisionsUnits)

    diff.library shouldBe Vector(
      LibraryMark(
        "value-missing",
        "query+revisions",
        Some("rvprop"),
        Some("slotsize"),
        Vector("slotsize"),
        "rvprop of the version has no value slotsize"
      )
    )
  }

  it should "split a multi-value that starts with U+001F on U+001F" in {
    val scanned = replaced(revisions, enumeration(1, "prop", "ids", "user").copy(multi = true))
    val units = library(
      request(
        "query+revisions",
        "separated",
        "action" -> "query",
        "prop" -> "revisions",
        "rvprop" -> "\u001fids\u001fslot|size"
      )
    )
    val diff = ScanDiff(base, scan(main, query, scanned, categoryMembers, edit), units)

    diff.library.map(_.value) shouldBe Vector(Some("slot|size"))
  }

  it should "mark a module, a parameter, a flag and a changed parameter the library sends" in {
    val scannedQuery = without(query, "titles")
    val scannedRevisions = replaced(revisions, get(revisions, "limit").copy(max = Some(50)))
      .copy(mustBePosted = true)
    val diff = ScanDiff(
      base,
      scan(main, scannedQuery, scannedRevisions, edit),
      library(
        revisionsUnits.requests :+ request(
          "query+categorymembers",
          "row",
          "action" -> "query",
          "list" -> "categorymembers",
          "cmtitle" -> "Category:Example"
        )*
      )
    )

    diff.library.map(m => (m.kind, m.module, m.parameter, m.labels)) shouldBe Vector(
      ("parameter-missing", "query", Some("titles"), Vector("ids", "slotsize")),
      ("module-missing", "query+categorymembers", None, Vector("row")),
      ("flag-changed", "query+revisions", None, Vector("ids", "slotsize")),
      ("parameter-changed", "query+revisions", Some("rvlimit"), Vector("slotsize"))
    )
    diff.library.map(_.detail) should contain allOf (
      "mustbeposted: false in the baseline, true here",
      "limit: max=500 in the baseline, max=50 here"
    )
  }

  it should "attribute a generator's parameter to its module" in {
    val scanned = without(categoryMembers, "title")
    val units = library(
      request(
        "query+revisions",
        "generated",
        "action" -> "query",
        "generator" -> "categorymembers",
        "gcmtitle" -> "Category:Example",
        "gcmlimit" -> "max",
        "prop" -> "revisions",
        "rvprop" -> "ids"
      )
    )
    val diff = ScanDiff(base, scan(main, query, revisions, scanned, edit), units)

    diff.library.map(m => (m.kind, m.module, m.parameter, m.labels)) shouldBe Vector(
      ("parameter-missing", "query+categorymembers", Some("gcmtitle"), Vector("generated"))
    )
  }

  it should "select main, the action, query's submodules and the generator" in {
    ScanDiff.selected(
      Vector(
        "action" -> "query",
        "prop" -> "revisions|info",
        "list" -> "\u001fallpages",
        "meta" -> "siteinfo",
        "generator" -> "categorymembers",
        "titles" -> "A|B"
      )
    ) shouldBe Vector(
      ScanDiff.Selected("main", generator = false),
      ScanDiff.Selected("query", generator = false),
      ScanDiff.Selected("query+revisions", generator = false),
      ScanDiff.Selected("query+info", generator = false),
      ScanDiff.Selected("query+allpages", generator = false),
      ScanDiff.Selected("query+siteinfo", generator = false),
      ScanDiff.Selected("query+categorymembers", generator = true)
    )
    ScanDiff.selected(Vector("action" -> "parse", "prop" -> "text")) shouldBe Vector(
      ScanDiff.Selected("main", generator = false),
      ScanDiff.Selected("parse", generator = false)
    )
  }

  it should "attribute a templated parameter by its pattern" in {
    val templated = param(3, "contentformat-{slot}")
    val withTemplate = revisions.copy(templated = Vector(templated))
    val units = library(
      request(
        "query+revisions",
        "slot",
        "action" -> "query",
        "prop" -> "revisions",
        "rvcontentformat-main" -> "text/x-wiki"
      )
    )
    val diff = ScanDiff(
      Vector(main, json, query, withTemplate, categoryMembers, edit),
      scan(main, query, revisions, categoryMembers, edit),
      units
    )

    diff.library.map(m => (m.kind, m.module, m.parameter)) shouldBe Vector(
      ("parameter-missing", "query+revisions", Some("rvcontentformat-main"))
    )
  }

  it should "mark errorformat absent from main as fixed-missing and assertuser as session-param-missing" in {
    val scannedMain = without(main, "errorformat", "assertuser")
    val scannedJson = json.copy(parameters = Vector(enumeration(1, "formatversion", "1", "latest")))
    val diff = ScanDiff(
      base,
      scan(scannedMain, scannedJson, query, revisions, categoryMembers, edit),
      revisionsUnits
    )

    diff.library.map(m => (m.kind, m.module, m.parameter, m.value, m.labels)) shouldBe Vector(
      ("fixed-missing", "json", Some("formatversion"), Some("2"), Vector("ids", "slotsize")),
      ("fixed-missing", "main", Some("errorformat"), None, Vector("ids", "slotsize")),
      ("session-param-missing", "main", Some("assertuser"), None, Vector.empty)
    )
  }

  it should "mark a typed write's parameter judged from the diff alone" in {
    val units = BindingRequests(Vector.empty, Vector("edit"))
    val diff =
      ScanDiff(base, scan(main, query, revisions, categoryMembers, without(edit, "text")), units)

    diff.library shouldBe Vector(
      LibraryMark(
        "write-parameter-missing",
        "edit",
        Some("text"),
        None,
        Vector.empty,
        "judged from the diff alone: the scan sends no write"
      )
    )
  }

  it should "mark a typed write that the version lacks, or whose token type changed" in {
    val units = BindingRequests(Vector.empty, Vector("edit"))
    val changedToken =
      replaced(edit, get(edit, "token").copy(tokenType = Some("edit")))

    ScanDiff(base, scan(main, query, revisions, categoryMembers), units).library
      .map(m => (m.kind, m.module)) shouldBe Vector(("module-missing", "edit"))
    ScanDiff(base, scan(main, query, revisions, categoryMembers, changedToken), units).library
      .map(m => (m.kind, m.module, m.parameter, m.detail)) shouldBe Vector(
      (
        "token-changed",
        "edit",
        Some("token"),
        "tokentype: csrf in the baseline, edit here; " +
          "judged from the diff alone: the scan sends no write"
      )
    )
  }

  it should "not mark a module whose paraminfo failed as missing" in {
    val failed = ScanSet(
      "1.35",
      Some("1.35.14"),
      Vector(main, json, query, categoryMembers),
      Vector(CrawlFailure("paraminfo of query+revisions", "HTTP 500")),
      Vector(CrawlFailure("modules/edit.json", "not valid JSON")),
      Vector.empty
    )
    val diff = ScanDiff(base, failed, revisionsUnits.copy(writes = Vector("edit")))

    diff.library shouldBe empty
    diff.removed shouldBe empty
    diff.failures shouldBe failed.failures
    diff.unreadable shouldBe failed.unreadable
  }

  it should "not mark a submodule whose parent's paraminfo failed, since the crawl never asked it" in {
    val parentFailed = ScanSet(
      "1.35",
      Some("1.35.14"),
      Vector(main, json, edit),
      Vector(CrawlFailure("paraminfo of query", "HTTP 500")),
      Vector.empty,
      Vector.empty
    )
    val units = library(
      revisionsUnits.requests :+ request(
        "query+categorymembers",
        "generated",
        "action" -> "query",
        "generator" -> "categorymembers",
        "gcmtitle" -> "Category:Example",
        "prop" -> "revisions"
      )*
    )
    val diff = ScanDiff(base, parentFailed, units)

    diff.library shouldBe empty
    diff.removed shouldBe empty
  }

  it should "still compare a submodule the version has under a failed parent" in {
    val scanned = replaced(revisions, enumeration(1, "prop", "ids", "user").copy(multi = true))
    val parentFailed = ScanSet(
      "1.35",
      Some("1.35.14"),
      Vector(main, json, scanned, categoryMembers, edit),
      Vector(CrawlFailure("paraminfo of query", "HTTP 500")),
      Vector.empty,
      Vector.empty
    )

    ScanDiff(base, parentFailed, revisionsUnits).library.map(m => (m.kind, m.value)) shouldBe
      Vector(("value-missing", Some("slotsize")))
  }

  it should "treat an unreadable parent's submodules as failed too" in {
    val parentUnreadable = ScanSet(
      "1.35",
      Some("1.35.14"),
      Vector(main, json, edit),
      Vector.empty,
      Vector(CrawlFailure("modules/query.json", "not valid JSON")),
      Vector.empty
    )
    val diff = ScanDiff(base, parentUnreadable, revisionsUnits)

    diff.library shouldBe empty
    diff.removed shouldBe empty
  }

  it should "still mark a module whose name only starts like a failed one" in {
    val unrelated = ScanSet(
      "1.35",
      Some("1.35.14"),
      Vector(main, json, query, categoryMembers, edit),
      Vector(CrawlFailure("paraminfo of query+rev", "HTTP 500")),
      Vector.empty,
      Vector.empty
    )

    ScanDiff(base, unrelated, revisionsUnits).removed shouldBe Vector("query+revisions")
  }

  it should "mark nothing when the whole crawl failed" in {
    val crawlFailed = ScanSet(
      "1.35",
      Some("1.35.14"),
      Vector.empty,
      Vector(CrawlFailure("paraminfo of main", "HTTP 500")),
      Vector.empty,
      Vector.empty
    )
    val siteInfoFailed = crawlFailed.copy(
      mediawiki = None,
      failures = Vector(CrawlFailure("siteinfo", "HTTP 500"))
    )

    Vector(crawlFailed, siteInfoFailed).foreach { failed =>
      val diff = ScanDiff(base, failed, revisionsUnits.copy(writes = Vector("edit")))
      diff.library shouldBe empty
      diff.removed shouldBe empty
      diff.added shouldBe empty
      diff.changed shouldBe empty
    }
  }

  it should "find nothing against the 1.43 snapshot itself" in {
    val core = Snapshot.read(Path.of("snapshots/core")).modules
    val library = BindingRequests.read(fixture)

    library.requests should not be empty
    library.writes should contain("edit")
    val diff = ScanDiff(
      core,
      ScanSet("1.43", Some("1.43.0"), core, Vector.empty, Vector.empty, Vector.empty),
      library
    )
    diff.library shouldBe empty
    diff.added shouldBe empty
    diff.removed shouldBe empty
    diff.changed shouldBe empty
  }

  it should "write the same JSON whatever the order of its input" in {
    val scannedRevisions =
      replaced(revisions, enumeration(1, "prop", "ids", "x").copy(multi = true))
    val scanned =
      scan(main, without(query, "titles"), scannedRevisions, action("clearhasmsg"), action("b"))
    val units = library(
      revisionsUnits.requests :+ request(
        "query+categorymembers",
        "row",
        "action" -> "query",
        "list" -> "categorymembers",
        "cmtitle" -> "Category:Example"
      )*
    ).copy(writes = Vector("edit", "move"))
    val one = ScanDiff(base, scanned, units)
    val other = ScanDiff(
      base.reverse,
      scanned.copy(modules = scanned.modules.reverse),
      units.copy(requests = units.requests.reverse, writes = units.writes.reverse)
    )

    one.library should not be empty
    one.changed should not be empty
    Snapshot.render(other.toJson) shouldBe Snapshot.render(one.toJson)
  }

  it should "write every field of the diff" in {
    val failed = ScanSet(
      "1.35",
      None,
      Vector.empty,
      Vector(CrawlFailure("siteinfo", "HTTP 500")),
      Vector.empty,
      Vector.empty
    )
    val diff = ScanDiff(base, failed, library())
      .copy(
        changed = Vector(ModuleDiff("edit", Vector(Change("flag:generator", None, None, None)))),
        library = Vector(LibraryMark("module-missing", "edit", None, None, Vector("row"), "x"))
      )

    diff.toJson shouldBe ujson.Obj(
      "version" -> "1.35",
      "mediawiki" -> ujson.Null,
      "failures" -> ujson.Arr(ujson.Obj("what" -> "siteinfo", "message" -> "HTTP 500")),
      "unreadable" -> ujson.Arr(),
      "added" -> ujson.Arr(),
      "removed" -> ujson.Arr(),
      "changed" -> ujson.Arr(
        ujson.Obj(
          "path" -> "edit",
          "changes" -> ujson.Arr(
            ujson.Obj(
              "kind" -> "flag:generator",
              "parameter" -> ujson.Null,
              "base" -> ujson.Null,
              "scanned" -> ujson.Null
            )
          )
        )
      ),
      "library" -> ujson.Arr(
        ujson.Obj(
          "kind" -> "module-missing",
          "module" -> "edit",
          "parameter" -> ujson.Null,
          "value" -> ujson.Null,
          "labels" -> ujson.Arr("row"),
          "detail" -> "x"
        )
      )
    )
  }

  // the export's file

  private def fixture: Path =
    Path.of(getClass.getResource("/version-scan/binding-requests.json").toURI)

  "BindingRequests" should "read the export's file" in {
    val read = BindingRequests.read(fixture)

    read.writes shouldBe read.writes.sorted
    read.requests.head.pairs.map((name, _) => name) should contain allOf (
      "action",
      "format",
      "formatversion",
      "errorformat"
    )
  }

  it should "refuse a file of another shape, naming it" in {
    val dir = temp.create("binding-requests")
    val file = dir.resolve(ScanPaths.BindingRequests)
    Seq(
      "not json",
      """{"requests":[]}""",
      """{"requests":[{"module":"m","label":"l","form":"f","pairs":[["a"]]}],"writes":[]}"""
    ).foreach { text =>
      Files.writeString(file, text, StandardCharsets.UTF_8)
      val error = intercept[IllegalArgumentException](BindingRequests.read(file))
      error.getMessage should include(ScanPaths.BindingRequests)
    }
  }

  // the command

  private def run(root: Path, args: String*): (Int, String) =
    val err = ByteArrayOutputStream()
    val status = Main.execute(args.toList, root, PrintStream(err, true, StandardCharsets.UTF_8))
    (status, err.toString(StandardCharsets.UTF_8))

  /** A repository root whose `snapshots/core` is the golden sample set and whose scan of 1.35 has
    * every module of it but `sampleedit`.
    */
  private def repository(): Path =
    val root = temp.create("scan-diff")
    val sample = Path.of(getClass.getResource("/golden/snapshots/sample/set.json").toURI).getParent
    val core = root.resolve("snapshots/core")
    Using.resource(Files.walk(sample))(_.iterator().asScala.toVector).foreach { source =>
      val copy = core.resolve(sample.relativize(source).toString)
      if Files.isDirectory(source) then Files.createDirectories(copy): Unit
      else Files.copy(source, copy): Unit
    }
    val modules = Using
      .resource(Files.list(sample.resolve("modules")))(_.iterator().asScala.toVector)
      .filterNot(_.getFileName.toString == "sampleedit.json")
      .map(f => ujson.read(Files.readString(f, StandardCharsets.UTF_8)))
    ScanSnapshot.write(
      ScanPaths.of(root, "1.35").resolve(ScanPaths.ParamInfo),
      "1.35",
      TolerantCrawl(Some("1.35.14"), modules, Vector.empty),
      LocalDate.parse("2026-12-18")
    )
    root

  "scan-diff" should "write request-diff.json of the version" in {
    val root = repository()
    Files.writeString(
      ScanPaths.root(root).resolve(ScanPaths.BindingRequests),
      """{"requests":[],"writes":["sampleedit"]}""",
      StandardCharsets.UTF_8
    )

    run(root, "scan-diff", "1.35") shouldBe ((0, ""))
    val file = ScanPaths.of(root, "1.35").resolve(ScanPaths.RequestDiff)
    val text = Files.readString(file, StandardCharsets.UTF_8)
    val written = ujson.read(text)
    written("removed") shouldBe ujson.Arr("sampleedit")
    written("library").arr.filter(_("module").str == "sampleedit").map(_("kind").str) shouldBe
      Seq("module-missing")
    text shouldBe Snapshot.render(written)
  }

  it should "ask for the export when its file is missing" in {
    val root = repository()

    run(root, "scan-diff", "1.35") shouldBe (
      (1, "run the export first: scripts/version-scan.sh request does\n")
    )
    Files.exists(ScanPaths.of(root, "1.35").resolve(ScanPaths.RequestDiff)) shouldBe false
  }

  it should "refuse a scan.json of another version, writing nothing" in {
    val root = repository()
    Files.writeString(
      ScanPaths.root(root).resolve(ScanPaths.BindingRequests),
      """{"requests":[],"writes":[]}""",
      StandardCharsets.UTF_8
    )
    val other = ScanPaths.of(root, "1.36")
    Files.createDirectories(other)
    Files.move(
      ScanPaths.of(root, "1.35").resolve(ScanPaths.ParamInfo),
      other.resolve(ScanPaths.ParamInfo)
    )

    run(root, "scan-diff", "1.36") shouldBe (
      (1, s"the scan in ${ScanPaths.ParamInfo} is of 1.35, not 1.36\n")
    )
    Files.exists(other.resolve(ScanPaths.RequestDiff)) shouldBe false
  }

  it should "refuse a version that is not one of the scan" in {
    val root = repository()
    val (status, err) = run(root, "scan-diff", "1.26")

    status shouldBe 1
    err should include("not a version of the scan")
  }

  it should "be in the usage" in {
    val (status, err) = run(temp.create("usage"), "help")

    status shouldBe 2
    err should include("scan-diff {version}")
  }
