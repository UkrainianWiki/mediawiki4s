package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Random

/** `WriteDates {seed} {count} {file}`: writes random texts for dates, which `scripts/php-dates.sh
  * read` reads.
  */
object WriteDates:

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(seed, count, file) =>
      val dates = RandomDates(Random(seed.toLong))
      val lines = Vector.fill(count.toInt)(ujson.write(dates.next()))
      Files.write(Path.of(file), lines.asJava): Unit
    case _ => sys.error("usage: WriteDates {seed} {count} {file}")
