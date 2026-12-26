package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.zip.{ZipEntry, ZipOutputStream}

/** The parts of a made-up `.xlsx` file by their names, as a spreadsheet program writes them. */
final case class TestWorkbook(parts: Vector[(String, String)]):

  def bytes: Array[Byte] = TestWorkbook.zip(parts.map((name, text) => name -> text.getBytes(UTF_8)))

  /** With this part in place of the one of that name, or as a new one. */
  def having(name: String, text: String): TestWorkbook =
    TestWorkbook(parts.filterNot((other, _) => other == name) :+ (name -> text))

  def without(name: String): TestWorkbook =
    TestWorkbook(parts.filterNot((other, _) => other == name))

object TestWorkbook:

  val WorkbookPart = "xl/workbook.xml"
  val WorkbookLinks = "xl/_rels/workbook.xml.rels"
  val SheetPart = "xl/worksheets/sheet1.xml"
  val SheetLinks = "xl/worksheets/_rels/sheet1.xml.rels"
  val StringsPart = "xl/sharedStrings.xml"

  private val Office = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
  private val Main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"

  private val Threads = "http://schemas.microsoft.com/office/spreadsheetml/2018/threadedcomments"

  /** One sheet "Example results" with these rows and shared strings. */
  def apply(rows: String, strings: String*): TestWorkbook =
    TestWorkbook(
      Vector(
        "_rels/.rels" -> links(link("rId1", "officeDocument", "xl/workbook.xml")),
        WorkbookPart -> workbook("""<sheet name="Example results" sheetId="7" r:id="rId3"/>"""),
        WorkbookLinks -> links(
          link("rId3", "worksheet", "worksheets/sheet1.xml"),
          link("rId4", "sharedStrings", "sharedStrings.xml")
        ),
        SheetPart -> sheet(rows),
        StringsPart -> s"""<sst xmlns="$Main">${strings.map(s => s"<si>$s</si>").mkString}</sst>"""
      )
    )

  def workbook(sheets: String): String =
    s"""<workbook xmlns="$Main" xmlns:r="$Office"><sheets>$sheets</sheets></workbook>"""

  def sheet(rows: String): String =
    s"""<?xml version="1.0" encoding="UTF-8"?>
       |<worksheet xmlns="$Main"><cols><col min="1" max="2"/></cols>
       |<sheetData>$rows</sheetData><pageMargins left="0.7"/></worksheet>""".stripMargin

  def links(all: String*): String =
    all.mkString(
      """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""",
      "",
      "</Relationships>"
    )

  def link(id: String, kind: String, target: String): String =
    s"""<Relationship Id="$id" Type="$Office/$kind" Target="$target"/>"""

  /** A part of notes, `list` its `comment` elements. */
  def comments(authors: Vector[String], list: String): String =
    s"""<comments xmlns="$Main"><authors>${authors
        .map(name => s"<author>$name</author>")
        .mkString}</authors><commentList>$list</commentList></comments>"""

  /** A part of the persons who wrote threads, `{1}` the id of the first. */
  def persons(names: String*): String =
    names.zipWithIndex
      .map((name, before) =>
        s"""<person displayName="$name" id="{${(before + 1).toString}}" userId="x" providerId="None"/>"""
      )
      .mkString(s"""<personList xmlns="$Threads">""", "", "</personList>")

  /** A part of threads, `list` its `threadedComment` elements. */
  def threads(list: String): String =
    s"""<x:ThreadedComments xmlns:x="$Threads">$list</x:ThreadedComments>"""

  def thread(at: String, text: String, mentions: String = ""): String =
    s"""<x:threadedComment ref="$at" personId="{1}" id="{9}"><x:text>$text</x:text>
       |<x:mentions>$mentions</x:mentions></x:threadedComment>""".stripMargin

  def zip(parts: Vector[(String, Array[Byte])]): Array[Byte] =
    val out = ByteArrayOutputStream()
    val zip = ZipOutputStream(out)
    parts.foreach { (name, content) =>
      zip.putNextEntry(ZipEntry(name))
      zip.write(content)
      zip.closeEntry()
    }
    zip.close()
    out.toByteArray
