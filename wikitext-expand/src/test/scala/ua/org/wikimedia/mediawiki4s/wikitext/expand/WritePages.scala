package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

/** `WritePages {seed} {count} {file} [expr|numbers|words|times]`: writes the random pages of
  * [[Pages]], with a kind those of nothing but `#expr`, `formatnum`, `plural` and `grammar` or
  * `#time`, which `scripts/wikitext-truth.sh expand` reads.
  */
object WritePages:

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(seed, count, file)         => write(file, Pages.random(seed.toLong, count.toInt))
    case Vector(seed, count, file, "expr") =>
      write(file, Pages.expressions(seed.toLong, count.toInt))
    case Vector(seed, count, file, "numbers") =>
      write(file, Pages.numbers(seed.toLong, count.toInt))
    case Vector(seed, count, file, "words") =>
      write(file, Pages.words(seed.toLong, count.toInt))
    case Vector(seed, count, file, "times") =>
      write(file, Pages.times(seed.toLong, count.toInt))
    case _ => sys.error("usage: WritePages {seed} {count} {file} [expr|numbers|words|times]")

  private def write(file: String, cases: Vector[PageCase]): Unit =
    Files.write(Path.of(file), cases.map(page => ujson.write(page.toJson)).asJava)
    ()
