package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Answers
import ua.org.wikimedia.mediawiki4s.wikitext.{Document, ListKind, WikiList, Wikitext}

import Outline.Block

/** A list as far as the parser and MediaWiki's HTML both tell it: the name of its element and its
  * items, each by whether it is a term, by its own words and by the lists under it.
  */
final case class ListShape(kind: String, items: Vector[ListShape.Item]):

  import ListShape.Item

  /** The same without the words. */
  lazy val bare: String =
    items.map(item => item.mark + item.lists.map(_.bare).mkString).mkString(s"$kind(", " ", ")")

  /** The same with the characters of the words alone, without apostrophes, of which a bold text may
    * keep some.
    */
  def letters: ListShape =
    ListShape(
      kind,
      items.map(item =>
        Item(item.isTerm, item.words.filterNot(" '".contains(_)).sorted, item.lists.map(_.letters))
      )
    )

  /** The same without the items that have nothing in them, but for terms: in a `<dl>` MediaWiki
    * hides an empty `<li>` and no empty `<dd>`.
    */
  def filled: ListShape =
    val inside = items.map(item => item.copy(lists = item.lists.map(_.filled)))
    ListShape(
      kind,
      inside.filter(item => item.isTerm || item.words.nonEmpty || item.lists.nonEmpty)
    )

object ListShape:

  final case class Item(isTerm: Boolean, words: String, lists: Vector[ListShape]):
    def mark: String = if isTerm then "t" else "i"

  private val Kinds = Set("ul", "ol", "dl")
  private val Items = Set("li", "dt", "dd")

  /** The outermost lists of `page`. */
  def of(page: Document): Vector[ListShape] = page.lists.map(ofList)

  private def ofList(list: WikiList): ListShape =
    val kind = list.kind match
      case ListKind.Bullets     => "ul"
      case ListKind.Numbers     => "ol"
      case ListKind.Definitions => "dl"
    ListShape(
      kind,
      list.items
        .map(item => Item(item.isTerm, sorted(item.words), item.lists.map(ofList)))
        .filterNot(item => isDropped(kind, item.words, item.lists))
    )

  /** Whether an item has nothing in it, so that MediaWiki does not show it. */
  private def isDropped(kind: String, words: String, inside: Vector[?]): Boolean =
    kind != "dl" && words.isEmpty && inside.isEmpty

  /** The lists of `html` that stand in no item of another one, also those in tables and footnotes.
    */
  def ofHtml(html: String): Vector[ListShape] = Lists(isList).outermost(html)

  /** The same with those that hold a table and nothing else. */
  def ofWholeHtml(html: String): Vector[ListShape] =
    Lists(block => Kinds(block.kind)).outermost(html)

  /** Every list of `html`, one before those in it. */
  def allOfHtml(html: String): Vector[ListShape] =
    Outline.ofHtml(html).flatMap(_.all).filter(isList).map(Lists(isList).ofBlock)

  private def isList(block: Block): Boolean = Kinds(block.kind) && !isBeforeTable(block)

  /** Whether a `:` before a table made it, which the parser gives as a table alone. */
  private def isBeforeTable(block: Block): Boolean =
    block.kind == "dl" && block.children.size == 1 && block.children.forall: item =>
      item.kind == "dd" && item.words.isEmpty && item.children.size == 1 &&
        item.children.forall(one => one.kind == "table" || isBeforeTable(one))

  /** Reads the blocks that are lists by `isList`. */
  final private class Lists(isList: Block => Boolean):

    def outermost(html: String): Vector[ListShape] = Outline.ofHtml(html).flatMap(outermost)

    private def outermost(block: Block): Vector[ListShape] =
      if isList(block) then ofBlock(block) +: rightIn(block)
      else block.children.flatMap(outermost)

    /** The lists that stand in `list` but in no item of it, also deeper in it. */
    private def rightIn(list: Block): Vector[ListShape] = list.children.flatMap: one =>
      if Items(one.kind) then under(one).flatMap(rightIn) else outermost(one)

    /** The lists under an item, also those in its tables. */
    private def under(item: Block): Vector[Block] =
      item.children.flatMap(one => if isList(one) then Vector(one) else under(one))

    def ofBlock(list: Block): ListShape =
      ListShape(
        list.kind,
        list
          .of("li", "dt", "dd")
          .map(item => Item(item.kind == "dt", sorted(wordsOf(item)), under(item).map(ofBlock)))
          .filterNot(item => isDropped(list.kind, item.words, item.lists))
      )

  /** The words of an item with those of the items right in it, which are in no list. */
  private def wordsOf(item: Block): String =
    (item.words +: item.children.filter(one => Items(one.kind)).map(wordsOf)).mkString(" ").trim

  /** A [[Block]] does not tell where in its words its children stand. */
  private def sorted(words: String): String = words.split(' ').sorted.mkString(" ")

/** `CompareLists {pages} {differences}`: compares the lists of texts whose templates are expanded
  * with those of their HTML, as [[CompareTables]] does it with tables. Each list of ours has to be
  * one of MediaWiki's, in their order.
  */
object CompareLists:

  def main(args: Array[String]): Unit =
    val lines = Files.readAllLines(Path.of(args(0))).asScala
    val syntax = Answers.read(Iterator(lines.head)).site.syntax
    val compared = lines.tail
      .map(ujson.read(_))
      .map: page =>
        val document = Wikitext.parse(page("text").str, syntax)
        ComparedLists(
          page("id").str,
          document,
          ListShape.of(document),
          ListShape.allOfHtml(page("html").str)
        )
      .toVector
    Files.writeString(Path.of(args(1)), compared.flatMap(_.told).mkString("\n")): Unit
    println(ComparedLists.summary(compared)) // scalafix:ok DisableSyntax.println

private final class ComparedLists(
    id: String,
    page: Document,
    ours: Vector[ListShape],
    theirs: Vector[ListShape]
):

  private val written = "(?i)<[uod]l\\b".r.findAllMatchIn(page.source).size

  /** Ours with the one of MediaWiki's that each is: as many of the same form as can be in order,
    * and of those choices the one with the most of the same words.
    */
  private val same: Vector[(Int, Int)] =
    val (mine, others) = (ours.map(_.bare), theirs.map(_.bare))
    val most = Array.ofDim[Int](ours.size + 1, theirs.size + 1)
    for one <- ours.indices.reverse; other <- theirs.indices.reverse do
      val both =
        if mine(one) != others(other) then 0
        else if ours(one) == theirs(other) then ours.size + 2
        else ours.size + 1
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

  def told: Vector[String] = faults.map(fault => s"$id\tfault\t$fault") ++ apart

  private def apart: Vector[String] =
    val lost = ours.indices.toSet -- same.map((one, _) => one)
    val forms = lost.toVector.sorted.map: at =>
      val source = page.lists(at).span.in(page.source).take(300).replace("\n", "⏎")
      s"$id\tform\tlist ${at + 1}\t${ours(at).bare.take(100)}\t$source"
    val words = same.collect:
      case (one, other) if ours(one) != theirs(other) =>
        val apart = textsOf(ours(one)).zip(textsOf(theirs(other))).filter(_ != _)
        s"$id\twords\tlist ${one + 1}\t${apart.size}\t" +
          apart.take(3).map((a, b) => s"«$a» «$b»").mkString(" ; ")
    forms ++ words

  private def textsOf(list: ListShape): Vector[String] =
    list.items.flatMap(item => item.words +: item.lists.flatMap(textsOf))

  private val (faults, compared) =
    val places = ListFaults(page)
    (places.found, places.compared)

  private def sizeOf(list: ListShape): Int = 1 + list.items.flatMap(_.lists).map(sizeOf).sum

  /** Pages, lists, those of the same form and with the same words, items, texts alike, the lists at
    * any depth, ours and MediaWiki's, those written as HTML, and the [[ListFaults]].
    */
  def counts: Vector[Int] =
    val alike = same.flatMap((one, other) => textsOf(ours(one)).zip(textsOf(theirs(other))))
    Vector(
      1,
      ours.size,
      same.size,
      same.count((one, other) => ours(one) == theirs(other)),
      ours.flatMap(textsOf).size,
      alike.count(_ == _),
      ours.map(sizeOf).sum,
      theirs.size,
      written,
      faults.size,
      compared
    )

private object ComparedLists:

  private val Names = Vector(
    "pages",
    "lists",
    "of the same form",
    "with the same words",
    "items",
    "texts alike",
    "at any depth",
    "lists of MediaWiki",
    "written as HTML",
    "faults of texts and places",
    "items whose text was compared with their words"
  )

  def summary(all: Vector[ComparedLists]): String =
    all.map(_.counts).transpose.map(_.sum).zip(Names).map((n, name) => s"$n $name").mkString(", ")
