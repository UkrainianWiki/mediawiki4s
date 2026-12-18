package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.file.Path

import org.scalatest.BeforeAndAfterAll
import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ScanShapes.{Cell, Facts, NewerValueIn, Row, VersionCell, VersionInput}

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
    basic.map(_.version) shouldBe Vector("1.35", "1.43", "1.47")
    basic.map(_.mediawiki) shouldBe Vector(Some("1.35.14"), Some("1.43.6"), Some("1.47.1"))
    basic.map(_.blocked) shouldBe Vector(None, None, None)
    basic.map(_.gaps) shouldBe Vector(0, 0, 1)
  }

  it should "read the prop values without the internal ones, and the newer values" in {
    val latest = basic.find(_.version == "1.47").getOrElse(fail("no 1.47"))
    latest.propValues shouldBe Some(
      Map("parse" -> Set("text", "tocdata", "jsconfigvars", "parsoidhtml"))
    )
    latest.newer shouldBe Map(
      "parse" -> Vector(
        NewerValueIn("parsoidhtml", Map("Anonymous" -> "permissiondenied"), Vector.empty)
      )
    )
    basic.filter(_.version != "1.47").map(_.newer) shouldBe Vector(Map.empty, Map.empty)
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
    title("1.43") shouldBe Cell.Present(facts("string")("text", "tocdata"))
    cells(basicRows, "parse", "parse.headhtml")("1.43") shouldBe Cell.Present(
      Facts(Vector("string"), Vector.empty, false, false, true)
    )
  }

  it should "give every key path of every module, sorted by module then path" in {
    basicRows.map(r => s"${r.module} ${r.path}") shouldBe Vector(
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
    basicRows.foreach(_.cells.map(_.version) shouldBe Vector("1.35", "1.43", "1.47"))
  }

  it should "read a key whose bringing props the version lacks as UnknownProp" in {
    cells(basicRows, "parse", "parse.tocdata") shouldBe Map(
      "1.35" -> Cell.UnknownProp,
      "1.43" -> Cell.Present(facts("object")("tocdata")),
      "1.47" -> Cell.Present(facts("object")("tocdata"))
    )
  }

  it should "read a fixed row's or an empty-presentWith key as Absent, never UnknownProp" in {
    cells(basicRows, "query+siteinfo", "query.general.wikiid")("1.35") shouldBe Cell.Absent(false)
    cells(basicRows, "parse", "parse.headhtml")("1.35") shouldBe Cell.Absent(false)
    // a bringing prop that no version's prop parameter lists
    cells(basicRows, "parse", "parse.subtitle")("1.35") shouldBe Cell.Absent(false)
  }

  it should "take the newer versions' presentWith as the bringing props of a key 1.43 lacks" in {
    cells(basicRows, "parse", "parse.jsconfigvars.wgParsoidHtmlVersion") shouldBe Map(
      "1.35" -> Cell.UnknownProp,
      "1.43" -> Cell.Absent(false),
      "1.47" -> Cell.Present(facts("string")("jsconfigvars"))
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
      VersionCell("1.43", Cell.Present(facts("number")(""))),
      VersionCell("1.47", Cell.NotObserved)
    )
    ScanShapes.shown(lastrevid) shouldBe true
  }

  it should "mark absences on a version with a seeding gap" in {
    cells(basicRows, "query+siteinfo", "query.general.fallback8bitEncoding")("1.47") shouldBe
      Cell.Absent(true)
  }

  "shown" should "hide a row equal on every observed version" in {
    ScanShapes.shown(row(basicRows, "parse", "parse.text")) shouldBe false
    ScanShapes.shown(row(basicRows, "query+info", "query.pages[].touched")) shouldBe false
    ScanShapes.shown(row(basicRows, "parse", "parse.title")) shouldBe true
    ScanShapes.shown(
      Row(
        "parse",
        "parse.tocdata",
        Vector(
          VersionCell("1.35", Cell.Absent(false)),
          VersionCell("1.43", Cell.NotObserved),
          VersionCell("1.47", Cell.Absent(true))
        )
      )
    ) shouldBe false
    ScanShapes.shown(
      Row(
        "parse",
        "parse.tocdata",
        Vector(VersionCell("1.35", Cell.UnknownProp), VersionCell("1.43", Cell.Absent(false)))
      )
    ) shouldBe true
    ScanShapes.shown(
      Row("parse", "parse.tocdata", Vector(VersionCell("1.35", Cell.NotObserved)))
    ) shouldBe false
  }

  "read" should "fail naming the folder without any response output, and naming 1.43 without it" in {
    val empty = temp.create("scan-shapes")
    ScanShapes.read(empty, core).left.value should include(empty.getFileName.toString)
    ScanShapes.read(fixture("no-reference"), core).left.value should include("1.43")
  }

  it should "stand snapshots/core in for 1.43's prop values without its paraminfo" in {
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
