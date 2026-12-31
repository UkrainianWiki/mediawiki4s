package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.nio.file.{Files, Path}

import scala.io.Source
import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.Quotes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Answers
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.FilterCase

/** A text and what one step of MediaWiki's parser makes of it, as `scripts/wikitext-truth.sh
  * passes` writes it.
  */
final case class PassCase(id: String, pass: String, text: String, result: String):

  def difference: Option[String] =
    val ours = PassCase.Passes(pass)(text)
    Option.when(ours != result)(
      s"$id: ${PassCase.shown(text)}\n  MediaWiki ${PassCase.shown(result)}\n  ours      ${PassCase.shown(ours)}"
    )

object PassCase:

  private val syntax = Answers.saved.site.syntax
  private val tables = TableMarkup(FilterCase.Filter.attributes, identity)
  private val switches = Switches(syntax.words)

  private val Passes: Map[String, String => String] = Map(
    "tables" -> tables.read,
    "rules" -> Rules.read,
    "switches" -> (switches.read(_).text),
    "quotes" -> (_.split("\n", -1).map(Quotes.html).mkString("\n")),
    "headings" -> Headings.read,
    "blocks" -> Blocks.read
  )

  private def shown(text: String): String = text.replace("\n", "⏎")

  def read(lines: Iterator[String]): Vector[PassCase] =
    lines
      .map(ujson.read(_))
      .map(line => PassCase(line("id").str, line("pass").str, line("text").str, line("given").str))
      .toVector

  def saved: Vector[PassCase] =
    Using.resource(Source.fromResource("html/passes.jsonl")(using "UTF-8")): in =>
      read(in.getLines())

/** `WritePasses {seed} {count} {file}`: writes random texts for `scripts/wikitext-truth.sh passes`.
  */
object WritePasses:

  def main(args: Array[String]): Unit =
    val lines = RandomMarkup
      .texts(args(0).toLong, args(1).toInt)
      .zipWithIndex
      .map:
        case ((pass, text), at) =>
          ujson.write(ujson.Obj("id" -> s"random-${at + 1}", "pass" -> pass, "text" -> text))
    Files.write(Path.of(args(2)), lines.asJava): Unit

/** `ComparePasses {answers} {differences}`: compares ours with MediaWiki's answers. */
object ComparePasses:

  def main(args: Array[String]): Unit =
    val cases = PassCase.read(Files.readAllLines(Path.of(args(0))).asScala.iterator)
    val wrong = cases.flatMap(one => one.difference.map(one.pass -> _))
    Files.writeString(Path.of(args(1)), wrong.map(_(1)).mkString("\n\n"))
    val counts = wrong.groupMapReduce(_(0))(_ => 1)(_ + _).mkString(", ")
    println(
      s"${cases.size} compared, ${wrong.size} differ $counts"
    ) // scalafix:ok DisableSyntax.println
