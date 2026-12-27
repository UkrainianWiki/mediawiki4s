package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

/** `WritePages {seed} {count} {file} [expr]`: writes the random pages of [[Pages]], with `expr`
  * those of nothing but `#expr`, which `scripts/wikitext-truth.sh expand` reads.
  */
object WritePages:

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(seed, count, file)         => write(file, Pages.random(seed.toLong, count.toInt))
    case Vector(seed, count, file, "expr") =>
      write(file, Pages.expressions(seed.toLong, count.toInt))
    case _ => sys.error("usage: WritePages {seed} {count} {file} [expr]")

  private def write(file: String, cases: Vector[PageCase]): Unit =
    Files.write(Path.of(file), cases.map(page => ujson.write(page.toJson)).asJava)
    ()
