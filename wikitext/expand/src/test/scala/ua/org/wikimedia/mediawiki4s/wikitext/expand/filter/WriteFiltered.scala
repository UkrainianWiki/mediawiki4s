package ua.org.wikimedia.mediawiki4s.wikitext.expand.filter

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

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
