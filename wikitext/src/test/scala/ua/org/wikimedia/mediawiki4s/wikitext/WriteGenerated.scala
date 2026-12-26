package ua.org.wikimedia.mediawiki4s.wikitext

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

/** `WriteGenerated {seed} {count} {file}`: writes the texts of [[Generated]] as lines
  * `{"id","text"}`, which `scripts/wikitext-truth.sh` reads.
  */
object WriteGenerated:

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(seed, count, file) =>
      val lines = Generated
        .texts(seed.toLong, count.toInt)
        .zipWithIndex
        .map((text, n) => ujson.write(ujson.Obj("id" -> s"gen-$seed-$n", "text" -> text)))
      Files.write(Path.of(file), lines.asJava)
      ()
    case _ => sys.error("usage: WriteGenerated {seed} {count} {file}")
