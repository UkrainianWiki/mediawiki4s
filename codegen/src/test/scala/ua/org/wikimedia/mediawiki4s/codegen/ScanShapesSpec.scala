package ua.org.wikimedia.mediawiki4s.codegen

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.nio.file.attribute.{PosixFileAttributeView, PosixFilePermission}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.BeforeAndAfterAll
import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ScanShapes.{Cell, Facts, NewerValueIn, Row, Summary, VersionCell, VersionInput}

class ScanShapesSpec extends AnyFlatSpec with Matchers with EitherValues with BeforeAndAfterAll:

  private val temp = TempDirs()

  override protected def afterAll(): Unit = temp.deleteAll()

  /** The fixture folder of a case, `scan-shapes/{case}/`, standing for `target/version-scan/`. */
  private def fixture(name: String): Path =
    Path.of(getClass.getResource(s"/scan-shapes/$name").toURI)

  /** The stand-in for `snapshots/core/`. */
  private val core = fixture("stand-in").resolve("core")

  private def inputs(name: String): Vector[VersionInput] =
    ScanShapes.read(fixture(name), core).value

  private def row(rows: Vector[Row], module: String, path: String): Row =
    rows.find(r => r.module == module && r.path == path).getOrElse(fail(s"no row $module $path"))

  private def cells(rows: Vector[Row], module: String, path: String): Map[String, Cell] =
    row(rows, module, path).cells.map(c => c.version -> c.cell).toMap

  private lazy val basic = inputs("basic")
  private lazy val basicRows = ScanShapes.rows(basic)

  private def facts(types: String*)(presentWith: String*): Facts =
    Facts(types.toVector, presentWith.toVector, false, false, false)

  "read" should "give the versions with a response output in version order, with their facts" in {
    basic.map(_.version) shouldBe Vector("1.35", "1.47", "1.48")
    basic.map(_.mediawiki) shouldBe Vector(Some("1.35.14"), Some("1.47.1"), Some("1.48.0-alpha"))
    basic.map(_.blocked) shouldBe Vector(None, None, None)
    basic.map(_.gaps) shouldBe Vector(
      Vector.empty,
      Vector.empty,
      Vector("await comment hidden", "no kept row of 'comment hidden'")
    )
  }

  it should "read the prop values without the internal ones, and the newer values" in {
    val latest = basic.find(_.version == "1.48").getOrElse(fail("no 1.48"))
    latest.propValues shouldBe Some(
      Map("parse" -> Set("text", "tocdata", "jsconfigvars", "parsoidhtml", "displaytitle"))
    )
    latest.newer shouldBe Map(
      "parse" -> Vector(
        NewerValueIn("displaytitle", Map.empty, Vector("parse.displaytitle", "parse.title")),
        NewerValueIn("parsoidhtml", Map("Anonymous" -> "permissiondenied"), Vector.empty)
      )
    )
    basic.filter(_.version != "1.48").map(_.newer) shouldBe Vector(Map.empty, Map.empty)
  }

  it should "leave a module out that response.json marks not observed" in {
    basic.map(_.modules.keySet) shouldBe Vector(
      Set("parse", "query+info", "query+siteinfo"),
      Set("parse", "query+info", "query+siteinfo"),
      Set("parse", "query+siteinfo")
    )
  }

  "rows" should "mark a key the version sends as Present with its facts" in {
    val title = cells(basicRows, "parse", "parse.title")
    title("1.35") shouldBe Cell.Present(
      Facts(Vector("string"), Vector("text", "tocdata"), true, true, false)
    )
    title("1.47") shouldBe Cell.Present(facts("string")("text", "tocdata"))
    cells(basicRows, "parse", "parse.headhtml")("1.47") shouldBe Cell.Present(
      Facts(Vector("string"), Vector.empty, false, false, true)
    )
  }

  it should "give every key path of every module, sorted by module then path" in {
    basicRows.map(r => s"${r.module} ${r.path}") shouldBe Vector(
      "parse parse.displaytitle",
      "parse parse.headhtml",
      "parse parse.jsconfigvars.wgParsoidHtmlVersion",
      "parse parse.subtitle",
      "parse parse.text",
      "parse parse.title",
      "parse parse.tocdata",
      "query+info query.pages[].lastrevid",
      "query+info query.pages[].touched",
      "query+siteinfo query.general.fallback8bitEncoding",
      "query+siteinfo query.general.sitename",
      "query+siteinfo query.general.wikiid"
    )
    basicRows.foreach(_.cells.map(_.version) shouldBe Vector("1.35", "1.47", "1.48"))
  }

  it should "read a key whose bringing props the version lacks as UnknownProp" in {
    cells(basicRows, "parse", "parse.tocdata") shouldBe Map(
      "1.35" -> Cell.UnknownProp,
      "1.47" -> Cell.Present(facts("object")("tocdata")),
      "1.48" -> Cell.Present(facts("object")("parsoidhtml", "tocdata"))
    )
    cells(basicRows, "parse", "parse.displaytitle") shouldBe Map(
      "1.35" -> Cell.UnknownProp,
      "1.47" -> Cell.UnknownProp,
      "1.48" -> Cell.Present(facts("string")("displaytitle"))
    )
  }

  it should "read a fixed row's or an empty-presentWith key as Absent, never UnknownProp" in {
    cells(basicRows, "query+siteinfo", "query.general.wikiid")("1.35") shouldBe Cell.Absent(false)
    cells(basicRows, "parse", "parse.headhtml")("1.35") shouldBe Cell.Absent(false)
    // a bringing prop that no version's prop parameter lists
    cells(basicRows, "parse", "parse.subtitle")("1.35") shouldBe Cell.Absent(false)
  }

  it should "take the newer versions' presentWith as the bringing props of a key 1.47 lacks" in {
    cells(basicRows, "parse", "parse.jsconfigvars.wgParsoidHtmlVersion") shouldBe Map(
      "1.35" -> Cell.UnknownProp,
      "1.47" -> Cell.Absent(false),
      "1.48" -> Cell.Present(facts("string")("jsconfigvars"))
    )
  }

  it should "read every cell of a blocked version as NotObserved" in {
    val read = inputs("blocked")
    read.map(_.blocked) shouldBe Vector(Some("login"), None)
    val rows = ScanShapes.rows(read)
    rows.map(_.path) shouldBe Vector("query.general.sitename")
    rows.flatMap(_.cells).filter(_.version == "1.35").map(_.cell) shouldBe
      Vector(Cell.NotObserved)
  }

  it should "read a module without its file on a version as NotObserved" in {
    val lastrevid = row(basicRows, "query+info", "query.pages[].lastrevid")
    lastrevid.cells shouldBe Vector(
      VersionCell("1.35", Cell.Present(facts("string")(""))),
      VersionCell("1.47", Cell.Present(facts("number")(""))),
      VersionCell("1.48", Cell.NotObserved)
    )
    ScanShapes.shown(basic, lastrevid) shouldBe true
  }

  it should "mark absences on a version with a seeding gap" in {
    cells(basicRows, "query+siteinfo", "query.general.fallback8bitEncoding")("1.48") shouldBe
      Cell.Absent(true)
  }

  "shown" should "hide a row equal on every observed version" in {
    ScanShapes.shown(basic, row(basicRows, "parse", "parse.text")) shouldBe false
    ScanShapes.shown(basic, row(basicRows, "query+info", "query.pages[].touched")) shouldBe false
    ScanShapes.shown(basic, row(basicRows, "parse", "parse.title")) shouldBe true
    ScanShapes.shown(
      basic,
      Row(
        "parse",
        "parse.tocdata",
        Vector(
          VersionCell("1.35", Cell.Absent(false)),
          VersionCell("1.47", Cell.NotObserved),
          VersionCell("1.48", Cell.Absent(true))
        )
      )
    ) shouldBe false
    ScanShapes.shown(
      basic,
      Row(
        "parse",
        "parse.tocdata",
        Vector(VersionCell("1.35", Cell.UnknownProp), VersionCell("1.47", Cell.Absent(false)))
      )
    ) shouldBe true
    ScanShapes.shown(
      basic,
      Row("parse", "parse.tocdata", Vector(VersionCell("1.35", Cell.NotObserved)))
    ) shouldBe false
  }

  "read" should "fail naming the folder without any response output, and naming 1.47 without it" in {
    val empty = temp.create("scan-shapes")
    ScanShapes.read(empty, core).left.value should include(empty.getFileName.toString)
    ScanShapes.read(fixture("no-reference"), core).left.value should include("1.47")
  }

  it should "fail naming 1.47 when its run was blocked" in {
    val message = ScanShapes.read(fixture("blocked-reference"), core).left.value
    message should include("1.47")
    message should include("blocked")
  }

  it should "fail naming the folder when the folder cannot be listed" in {
    val unreadable = temp.create("scan-shapes-unreadable")
    val view = Option(Files.getFileAttributeView(unreadable, classOf[PosixFileAttributeView]))
      .getOrElse(cancel("no POSIX permissions on this file system"))
    val kept = view.readAttributes().permissions()
    view.setPermissions(Set.empty[PosixFilePermission].asJava)
    try
      assume(!Files.isReadable(unreadable), "the user reads a folder of mode 000 (root)")
      val message = ScanShapes.read(unreadable, core).left.value
      message should include(unreadable.getFileName.toString)
      message should include("cannot be read")
    finally view.setPermissions(kept)
  }

  it should "stand snapshots/core in for 1.47's prop values without its paraminfo" in {
    val standIn = inputs("stand-in")
    standIn.map(_.propValues) shouldBe Vector(
      Some(Map("parse" -> Set("text"))),
      Some(Map("parse" -> Set("text", "tocdata")))
    )
    cells(ScanShapes.rows(standIn), "parse", "parse.tocdata")("1.35") shouldBe Cell.UnknownProp

    val without = ScanShapes.read(fixture("stand-in"), temp.create("no-core")).value
    without.map(_.propValues) shouldBe Vector(Some(Map("parse" -> Set("text"))), None)
    cells(ScanShapes.rows(without), "parse", "parse.tocdata")("1.35") shouldBe Cell.Absent(false)
  }

  it should "list a value the 1.47 stand-in lacks as the newer value of the version that knows it" in {
    // 1.43 knows removedprop, which 1.47 (snapshots/core/, standing in without a crawl) lacks
    val older = inputs("older-value")
    older.map(_.version) shouldBe Vector("1.43", "1.47")
    older.map(_.propValues) shouldBe Vector(
      Some(Map("parse" -> Set("text", "tocdata", "removedprop"))),
      Some(Map("parse" -> Set("text", "tocdata")))
    )
    older.map(_.newer) shouldBe Vector(
      Map("parse" -> Vector(NewerValueIn("removedprop", Map.empty, Vector("parse.removedkey")))),
      Map.empty
    )

    val rows = ScanShapes.rows(older)
    cells(rows, "parse", "parse.removedkey") shouldBe Map(
      "1.43" -> Cell.Present(facts("string")("removedprop")),
      "1.47" -> Cell.UnknownProp
    )
    ScanShapes.summaries(older, rows) shouldBe Vector(Summary("1.43", 1, 1, 0, 0, 0, 0, 1, 0))

    val lines = ScanShapes.markdown(older, rows).linesIterator.toVector
    val newer = lines.dropWhile(_ != "## Newer prop values").drop(1).takeWhile(!_.startsWith("## "))
    newer.filter(_.startsWith("| `")) shouldBe Vector(
      "| `parse` | `removedprop` | 1.43 | — | `parse.removedkey` |"
    )
  }

  it should "compare the gates of two present cells over the prop values both versions know" in {
    def tocdata(on48: Facts) = Row(
      "parse",
      "parse.tocdata",
      Vector(
        VersionCell("1.47", Cell.Present(facts("object")("tocdata"))),
        VersionCell("1.48", Cell.Present(on48))
      )
    )
    // parsoidhtml is a value 1.47 does not know: not a change
    ScanShapes.shown(basic, tocdata(facts("object")("parsoidhtml", "tocdata"))) shouldBe false
    // text is a value both know
    ScanShapes.shown(basic, tocdata(facts("object")("text", "tocdata"))) shouldBe true
    // without either version's values, the raw sets
    val unknown = basic.map(_.copy(propValues = None))
    ScanShapes.shown(unknown, tocdata(facts("object")("parsoidhtml", "tocdata"))) shouldBe true
  }

  // summaries

  private val Module = "query+example"
  private val Other = "query+other"

  private def optionalFacts(types: String*)(presentWith: String*): Facts =
    facts(types*)(presentWith*).copy(optional = true)

  /** One key per counter of the summary, and keys that must count nothing. */
  private val counted = Vector(
    VersionInput(
      version = "1.47",
      mediawiki = Some("1.47.1"),
      blocked = None,
      gaps = Vector.empty,
      propValues = Some(Map(Module -> Set("a", "b"))),
      modules = Map(
        Module -> Map(
          "dropped" -> facts("string")("a"),
          "optional" -> facts("string")("a"),
          "required" -> optionalFacts("string")("a"),
          "typed" -> facts("string")("a"),
          "gated" -> facts("string")("a"),
          // the version lacks b: no gate change
          "older" -> facts("string")("a", "b"),
          // the version adds c: no gate change
          "newer" -> facts("string")("a"),
          // the version lacks b: n/a, not dropped
          "unknown" -> facts("string")("b")
        ),
        // the version did not observe the module: nothing counted
        Other -> Map("lost" -> facts("string")(""))
      ),
      newer = Map.empty
    ),
    VersionInput(
      version = "1.48",
      mediawiki = Some("1.48.0-alpha"),
      blocked = None,
      gaps = Vector.empty,
      propValues = Some(Map(Module -> Set("a", "c"))),
      modules = Map(
        Module -> Map(
          "added" -> facts("string")("c"),
          "optional" -> optionalFacts("string")("a"),
          "required" -> facts("string")("a"),
          "typed" -> facts("number")("a"),
          "gated" -> facts("string")(),
          "older" -> facts("string")("a"),
          "newer" -> facts("string")("a", "c")
        )
      ),
      newer = Map(
        Module -> Vector(
          NewerValueIn("c", Map.empty, Vector("added", "newer")),
          NewerValueIn(
            "d",
            Map("Anonymous" -> "permissiondenied", "Sysop" -> "badvalue"),
            Vector()
          ),
          NewerValueIn("e", Map("Anonymous" -> "permissiondenied"), Vector("e"))
        )
      )
    )
  )

  "summaries" should "count each change against 1.47" in {
    ScanShapes.summaries(counted, ScanShapes.rows(counted)) shouldBe Vector(
      Summary("1.48", 1, 1, 1, 1, 1, 1, 3, 2)
    )
    ScanShapes.summaries(basic, basicRows) shouldBe Vector(
      Summary("1.35", 0, 3, 1, 0, 1, 0, 0, 0),
      Summary("1.48", 2, 1, 0, 0, 0, 1, 2, 1)
    )
  }

  it should "count nothing for a blocked version" in {
    val read = inputs("blocked")
    ScanShapes.summaries(read, ScanShapes.rows(read)) shouldBe Vector(
      Summary("1.35", 0, 0, 0, 0, 0, 0, 0, 0)
    )
  }

  // markdown

  private def golden: String =
    Files.readString(fixture("golden").resolve("shapes.md"), StandardCharsets.UTF_8)

  private lazy val basicMarkdown = ScanShapes.markdown(basic, basicRows)

  "markdown" should "render the sections in order" in {
    val headings = basicMarkdown.linesIterator.filter(_.startsWith("#")).toVector
    headings shouldBe Vector(
      "# Response shapes of the scanned versions",
      "## Against 1.47",
      "## Newer prop values",
      "## By module",
      "### `parse`",
      "### `query+info`",
      "### `query+siteinfo`",
      "## Legend"
    )
    basicMarkdown shouldBe golden
  }

  it should "mark a present cell and write the other cells' states" in {
    val lines = basicMarkdown.linesIterator.toVector
    lines should contain("| `parse.title` | ✓ opt 0 | ✓ | ✓ g:displaytitle,text |")
    lines should contain("| `parse.displaytitle` | n/a | n/a | ✓ t:string g:displaytitle |")
    lines should contain("| `parse.headhtml` | — | ✓ ex | ✓ ex |")
    lines should contain("| `parse.tocdata` | n/a | ✓ | ✓ |")
    lines should contain("| `query.pages[].lastrevid` | ✓ t:string | ✓ | ? |")
    lines should contain("| `query.general.fallback8bitEncoding` | ✓ | ✓ | —* |")
    lines should contain("| `parse` | `parsoidhtml` | 1.48 | Anonymous: `permissiondenied` | — |")
    lines should contain("| `parse` | `displaytitle` | 1.48 | — | `parse.displaytitle` |")
    lines.exists(_.startsWith("| `parse.text` |")) shouldBe false
  }

  it should "name the versions in the header, the blocked ones and those without paraminfo" in {
    basicMarkdown should include("- 1.35 (MediaWiki 1.35.14)\n")
    basicMarkdown should include("- 1.47 (MediaWiki 1.47.1), the reference\n")
    basicMarkdown should include(
      "- 1.48 (MediaWiki 1.48.0-alpha), 2 seeding gaps (await comment hidden; " +
        "no kept row of 'comment hidden'), so its absent cells read `—*`\n"
    )
    basicMarkdown should not include "Example gap page"
    val read = inputs("blocked")
    val text = ScanShapes.markdown(read, ScanShapes.rows(read))
    text should include("- 1.35 (MediaWiki 1.35.14), blocked at `login`")
    text should include("without `paraminfo`")
    text should include("| 1.35 | ? | ? | ? | ? | ? | ? | ? | ? |")
  }

  it should "render identical bytes twice" in {
    val again = inputs("basic")
    ScanShapes.markdown(again, ScanShapes.rows(again)) shouldBe basicMarkdown
  }

  // json

  "json" should "keep every row, shown or not, with each version's facts" in {
    val json = ScanShapes.json(basic, basicRows)
    json("reference").str shouldBe "1.47"
    json("versions").arr.map(_("version").str) shouldBe Seq("1.35", "1.47", "1.48")
    json("versions").arr.map(_("gaps").arr.map(_.str).toVector) shouldBe Seq(
      Vector.empty,
      Vector.empty,
      Vector("await comment hidden", "no kept row of 'comment hidden'")
    )
    val rows = json("rows").arr
    rows.size shouldBe basicRows.size
    val text = rows.find(_("path").str == "parse.text").getOrElse(fail("no parse.text"))
    text("shown").bool shouldBe false
    text("cells").arr.map(_("version").str) shouldBe Seq("1.35", "1.47", "1.48")
    val title = rows.find(_("path").str == "parse.title").getOrElse(fail("no parse.title"))
    val latest = title("cells").arr.last
    latest("state").str shouldBe "present"
    latest("presentWith").arr.map(_.str) shouldBe Seq("displaytitle", "text")
    latest("types").arr.map(_.str) shouldBe Seq("string")
    json("newerValues").arr.map(_("keys").arr.map(_.str).toVector) shouldBe Seq(
      Vector("parse.displaytitle", "parse.title"),
      Vector.empty
    )
    json("summaries").arr.map(_("version").str) shouldBe Seq("1.35", "1.48")
  }

  // run

  private def copyOf(name: String): Path =
    val from = fixture(name)
    val to = temp.create(s"scan-shapes-$name")
    Using.resource(Files.walk(from))(_.iterator().asScala.toVector).foreach { path =>
      val target = to.resolve(from.relativize(path).toString)
      if Files.isDirectory(path) then Files.createDirectories(target): Unit
      else Files.copy(path, target): Unit
    }
    to

  "run" should "write both files and give the summary line" in {
    val scanRoot = copyOf("basic")
    ScanShapes.run(scanRoot, core).value shouldBe
      "target/version-scan/shapes.md: 3 modules, 9 rows shown, 2 newer values"
    val markdown = scanRoot.resolve(ScanPaths.Shapes)
    val json = scanRoot.resolve(ScanPaths.ShapesJson)
    Files.readString(markdown, StandardCharsets.UTF_8) shouldBe golden
    val first = Files.readAllBytes(json)
    ujson.read(first)("rows").arr.size shouldBe basicRows.size
    ScanShapes.run(scanRoot, core).value should startWith("target/version-scan/shapes.md")
    Files.readString(markdown, StandardCharsets.UTF_8) shouldBe golden
    Files.readAllBytes(json) shouldBe first
  }

  it should "give the reading's failure and write nothing" in {
    val scanRoot = copyOf("no-reference")
    ScanShapes.run(scanRoot, core).left.value should include("1.47")
    Files.exists(scanRoot.resolve(ScanPaths.Shapes)) shouldBe false
  }

  "scan-shapes" should "fail with the reading's message, and refuse an argument" in {
    val root = temp.create("scan-shapes-root")
    val out = ByteArrayOutputStream()
    val err = PrintStream(out, true, StandardCharsets.UTF_8)
    Main.execute(List("scan-shapes"), root, err) shouldBe 1
    out.toString(StandardCharsets.UTF_8) should include("no response output")
    Main.execute(List("scan-shapes", "1.47"), root, err) shouldBe 2
  }
