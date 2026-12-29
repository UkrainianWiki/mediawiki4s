package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import java.nio.file.{Files, Path}

import scala.io.Source
import scala.jdk.CollectionConverters.*
import scala.util.Using

/** HTML and what MediaWiki makes of it, as `scripts/wikitext-truth.sh tidy` writes it. */
final case class TidyCase(id: String, html: String, tidied: String):

  def difference: Option[String] =
    val ours = Tidy.tidied(html)
    Option.when(ours != tidied)(s"$id: $html\n  MediaWiki $tidied\n  ours      $ours")

object TidyCase:

  def read(lines: Iterator[String]): Vector[TidyCase] =
    lines
      .map(ujson.read(_))
      .map(line => TidyCase(line("id").str, line("html").str, line("tidied").str))
      .toVector

  def saved: Vector[TidyCase] =
    Using.resource(Source.fromResource("tidy/tidy.jsonl")(using "UTF-8"))(in => read(in.getLines()))

/** `WriteTags {seed} {count} {file}`: writes random HTML for `scripts/wikitext-truth.sh tidy`. */
object WriteTags:

  def main(args: Array[String]): Unit =
    val texts = RandomTags.texts(args(0).toLong, args(1).toInt)
    val lines = texts.zipWithIndex.map: (text, at) =>
      ujson.write(ujson.Obj("id" -> s"random-${at + 1}", "html" -> text))
    Files.write(Path.of(args(2)), lines.asJava): Unit

/** `CompareTidy {answers} {differences}`: compares ours with MediaWiki's answers. */
object CompareTidy:

  def main(args: Array[String]): Unit =
    val cases = TidyCase.read(Files.readAllLines(Path.of(args(0))).asScala.iterator)
    val differences = cases.flatMap(_.difference)
    Files.writeString(Path.of(args(1)), differences.mkString("\n\n"))
    println(
      s"${cases.size} compared, ${differences.size} differ"
    ) // scalafix:ok DisableSyntax.println
