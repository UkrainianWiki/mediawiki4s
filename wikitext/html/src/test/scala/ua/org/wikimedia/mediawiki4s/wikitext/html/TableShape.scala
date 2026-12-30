package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Answers
import ua.org.wikimedia.mediawiki4s.wikitext.{Document, Span, Table, TableCell, TableGrid, Wikitext}

import Outline.Block

/** A table as far as the parser and MediaWiki's HTML both tell it: its first caption and its rows
  * with a cell, each cell by whether it is a header and by its words, those of its lists last.
  */
final case class TableShape(caption: Option[String], rows: Vector[Vector[TableShape.Cell]]):

  /** The same without the words. */
  def bare: Vector[Vector[Boolean]] = rows.map(_.map(_.isHeader))

object TableShape:

  final case class Cell(isHeader: Boolean, words: String)

  /** The tables of `page`, `words` telling those of a cell. */
  def of(page: Document, words: TableCell => String): Vector[TableShape] =
    page.tables.map: table =>
      made(
        table.caption.map(words),
        table.rows.map(_.cells.map(cell => Cell(cell.isHeader, words(cell))))
      )

  def of(page: Document): Vector[TableShape] = of(page, _.words)

  /** The tables of `html` in the order in which they begin. */
  def ofHtml(html: String): Vector[TableShape] =
    Outline.ofHtml(html).flatMap(_.all).filter(_.kind == "table").map(ofBlock)

  /** A caption ends a row, as the repair of a page's tags has it too. */
  private def ofBlock(table: Block): TableShape =
    val captions =
      table.children.flatMap(one => if one.kind == "tr" then one.children else Vector(one))
    made(
      captions.find(_.kind == "caption").map(wordsIn),
      table.of("tr").flatMap(row => parted(row.children).map(_.map(ofCell)))
    )

  private def parted(cells: Vector[Block]): Vector[Vector[Block]] =
    cells.indexWhere(_.kind == "caption") match
      case -1 => Vector(cells)
      case at => cells.take(at) +: parted(cells.drop(at + 1))

  private def ofCell(cell: Block): Cell = Cell(cell.kind == "th", wordsIn(cell))

  /** The words of `block` and of the lists in it, but not those of tables. */
  private def wordsIn(block: Block): String =
    val inside = block.children.filterNot(_.kind == "table").map(wordsIn)
    (block.words +: inside).filter(_.nonEmpty).mkString(" ")

  /** MediaWiki gives a table without a row one with an empty cell. The words are sorted, since a
    * [[Block]] does not tell where in its words its children stand.
    */
  private def made(caption: Option[String], rows: Vector[Vector[Cell]]): TableShape =
    val filled = rows.filter(_.nonEmpty)
    val shown =
      if filled == Vector(Vector(Cell(isHeader = false, ""))) then Vector.empty else filled
    TableShape(caption.map(sorted), shown.map(_.map(cell => cell.copy(words = sorted(cell.words)))))

  private def sorted(words: String): String = words.split(' ').sorted.mkString(" ")

  /** How much the cells of `html` cover, in the order in which they begin. */
  def coveredIn(html: String): Vector[(Int, Int)] =
    CellTag
      .findAllMatchIn(html)
      .map: cell =>
        def number(name: String) =
          s""" $name="\\s*\\+?([0-9]+)""".r
            .findFirstMatchIn(Option(cell.group(1)).getOrElse(""))
            .map(_.group(1).toInt)
        number("rowspan") -> number("colspan")
      .map((rows, columns) => rows.getOrElse(1) -> columns.getOrElse(1))
      .toVector

  private val CellTag = "<t[dh]( [^>]*)?>".r

  /** The source of `cell` without the tables in it and the `:` before them. */
  def sourceOf(page: Document, cell: TableCell): String =
    val inside = cell.tables.map(_.withIndent)
    val starts = cell.content.start +: inside.map(_.end)
    val ends = inside.map(_.start) :+ cell.content.end
    starts.zip(ends).map((from, until) => page.text(Span(from, until))).mkString(" ")

/** `CompareTables {pages} {differences}`: compares the tables of texts whose templates are expanded
  * with those of their HTML. The first line of the pages tells of the wiki, the others are
  * `{"id","text","html"}`. The tables that a text writes as HTML stand among MediaWiki's, so each
  * of ours has to be one of MediaWiki's, in their order, and as many as the text has `<table>`s may
  * be over.
  */
object CompareTables:

  def main(args: Array[String]): Unit =
    val lines = Files.readAllLines(Path.of(args(0))).asScala
    val syntax = Answers.read(Iterator(lines.head)).site.syntax
    val compared = lines.tail
      .map(ujson.read(_))
      .map: page =>
        val document = Wikitext.parse(page("text").str, syntax)
        ComparedPage(page("id").str, document, TableShape.ofHtml(page("html").str))
      .toVector
    Files.writeString(Path.of(args(1)), compared.flatMap(_.told).mkString("\n")): Unit
    println(ComparedPage.summary(compared)) // scalafix:ok DisableSyntax.println

private final class ComparedPage(id: String, page: Document, theirs: Vector[TableShape]):

  private val tables = page.tables
  private val ours = TableShape.of(page)

  private val written = "(?i)<table\\b".r.findAllMatchIn(page.source).size

  /** Ours with the one of MediaWiki's that each is: as many with the same cells as can be in order,
    * and of those choices the one with the most of the same words.
    */
  private val sameCells: Vector[(Int, Int)] =
    def worth(one: Int, other: Int) =
      if ours(one) == theirs(other) then ours.size + 2
      else if ours(one).bare == theirs(other).bare then ours.size + 1
      else 0
    val most = Array.ofDim[Int](ours.size + 1, theirs.size + 1)
    for one <- ours.indices.reverse; other <- theirs.indices.reverse do
      val both = worth(one, other)
      val paired = if both > 0 then both + most(one + 1)(other + 1) else 0
      most(one)(other) = paired.max(most(one + 1)(other)).max(most(one)(other + 1))
    Iterator
      .iterate((0, 0)): (one, other) =>
        if most(one + 1)(other) == most(one)(other) then (one + 1, other)
        else if most(one)(other + 1) == most(one)(other) then (one, other + 1)
        else (one + 1, other + 1)
      .takeWhile((one, other) => one < ours.size && other < theirs.size)
      .filter: (one, other) =>
        most(one + 1)(other) != most(one)(other) && most(one)(other + 1) != most(one)(other)
      .toVector

  private val sameWords = sameCells.count((one, other) => ours(one) == theirs(other))

  def told: Vector[String] =
    val lost = ours.indices.toSet -- sameCells.map((one, _) => one)
    val over = Option.when(theirs.size - ours.size != written)(
      s"$id\ttables\t${ours.size} ours\t${theirs.size} MediaWiki's\t$written of HTML"
    )
    val cells =
      lost.toVector.sorted.map(at => s"$id\tcells\ttable ${at + 1}\t${ours(at).rows.map(_.size)}")
    val words = sameCells.collect:
      case (one, other) if ours(one) != theirs(other) =>
        val apart = textsOf(ours(one)).zip(textsOf(theirs(other))).filter(_ != _)
        s"$id\twords\ttable ${one + 1}\t${apart.size}\t" +
          apart.take(3).map((a, b) => s"«$a» «$b»").mkString(" ; ")
    over.toVector ++ cells ++ words

  private def textsOf(shape: TableShape) = shape.caption.toVector ++ shape.rows.flatten.map(_.words)

  /** Pages, tables, those with the same cells and with the same words, rows, cells, texts alike; of
    * those with other cells the ones whose grid is not whole, the ones that only have loose text
    * and the ones of which nothing is told; of those with the same cells the ones whose grid is not
    * whole or too large, and the ones with loose text alone; the tables of MediaWiki, and those
    * written as HTML.
    */
  def counts: Vector[Int] =
    val matched = sameCells.map((one, other) => textsOf(ours(one)).zip(textsOf(theirs(other))))
    val same = sameCells.map((one, _) => one).toSet
    val (right, wrong) = tables.zipWithIndex.partition((_, at) => same(at))
    def notWhole(some: Vector[(Table, Int)]) = some.count((table, _) => !table.grid.isWhole)
    def loose(some: Vector[(Table, Int)]) =
      some.count((table, _) => table.grid.isWhole && table.loose.nonEmpty)
    Vector(
      1,
      ours.size,
      sameCells.size,
      sameWords,
      ours.map(_.rows.size).sum,
      ours.flatMap(_.rows).map(_.size).sum,
      matched.flatten.count(_ == _),
      notWhole(wrong),
      loose(wrong),
      wrong.size - notWhole(wrong) - loose(wrong),
      notWhole(right),
      right.count((table, _) => table.grid.lack.contains(TableGrid.Lack.TooLarge)),
      loose(right),
      theirs.size,
      written
    )

private object ComparedPage:

  private val Names = Vector(
    "pages",
    "tables",
    "with the same cells",
    "with the same words",
    "rows",
    "cells",
    "texts alike",
    "wrong and not whole",
    "wrong with loose text alone",
    "wrong and not told",
    "right but not whole",
    "right but too large",
    "right with loose text alone",
    "tables of MediaWiki",
    "written as HTML"
  )

  def summary(all: Vector[ComparedPage]): String =
    all.map(_.counts).transpose.map(_.sum).zip(Names).map((n, name) => s"$n $name").mkString(", ")
