package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.nio.file.{Files, Path}

import scala.io.Source
import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Answers

/** Text and what MediaWiki lets through of it, as `scripts/wikitext-truth.sh filter` writes it. */
final case class FilterCase(id: String, text: String, filtered: String):

  def difference: Option[String] =
    val ours = FilterCase.Filter.filtered(text)
    Option.when(ours != filtered)(s"$id: $text\n  MediaWiki $filtered\n  ours      $ours")

object FilterCase:

  /** With the protocols of a wiki as MediaWiki is installed. */
  val Filter: TagFilter = TagFilter(Answers.saved.site.syntax.words.protocols)

  def read(lines: Iterator[String]): Vector[FilterCase] =
    lines
      .map(ujson.read(_))
      .map(line => FilterCase(line("id").str, line("text").str, line("filtered").str))
      .toVector

  def saved: Vector[FilterCase] =
    Using.resource(Source.fromResource("html/filter.jsonl")(using "UTF-8")): in =>
      read(in.getLines())

/** `WriteFiltered {seed} {count} {file}`: writes random texts for
  * `scripts/wikitext-truth.sh filter`.
  */
object WriteFiltered:

  def main(args: Array[String]): Unit =
    val lines = RandomTexts
      .tags(args(0).toLong, args(1).toInt)
      .zipWithIndex
      .map: (text, at) =>
        ujson.write(ujson.Obj("id" -> s"random-${at + 1}", "text" -> text))
    Files.write(Path.of(args(2)), lines.asJava): Unit

/** `CompareFiltered {answers} {differences}`: compares ours with MediaWiki's answers. */
object CompareFiltered:

  def main(args: Array[String]): Unit =
    val cases = FilterCase.read(Files.readAllLines(Path.of(args(0))).asScala.iterator)
    val differences = cases.flatMap(_.difference)
    Files.writeString(Path.of(args(1)), differences.mkString("\n\n"))
    println(
      s"${cases.size} compared, ${differences.size} differ"
    ) // scalafix:ok DisableSyntax.println
