package ua.org.wikimedia.mediawiki4s.wikitext

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

/** `WriteGenerated {seed} {count} {file} [marked]`: writes the texts of [[Generated]], with
  * `marked` those of [[Generated.marked]], as lines `{"id","text"}`, which
  * `scripts/wikitext-truth.sh` reads.
  */
object WriteGenerated:

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(seed, count, file) =>
      write(file, s"gen-$seed", Generated.texts(seed.toLong, count.toInt))
    case Vector(seed, count, file, "marked") =>
      write(file, s"marked-$seed", Generated.marked(seed.toLong, count.toInt))
    case _ => sys.error("usage: WriteGenerated {seed} {count} {file} [marked]")

  private def write(file: String, id: String, texts: Vector[String]): Unit =
    val lines = texts.zipWithIndex
      .map((text, n) => ujson.write(ujson.Obj("id" -> s"$id-$n", "text" -> text)))
    Files.write(Path.of(file), lines.asJava)
    ()
