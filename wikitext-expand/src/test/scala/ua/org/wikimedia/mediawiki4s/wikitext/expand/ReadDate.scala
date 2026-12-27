package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.nio.file.{Files, Path}
import java.time.Instant

import scala.io.{Codec, Source}
import scala.jdk.CollectionConverters.*

/** What PHP reads in `text`, at the time of `scripts/php-dates.sh`.
  *
  * @param seconds
  *   the seconds since 1970, `None` when it is no date
  */
final case class ReadDate(text: String, seconds: Option[Long]):

  /** How our reading differs from PHP's. */
  def difference: Option[String] =
    val ours = PhpDate.read(text, ReadDate.Now)
    Option.when(ours != seconds)(s"${ujson.write(text)}: ours $ours, theirs $seconds")

object ReadDate:

  val Now: Instant = Instant.parse("2026-01-02T03:04:05Z")

  def of(line: String): ReadDate =
    val json = ujson.read(line)
    // A number of JSON goes through a Double, which has no room for the largest.
    val seconds = line.substring(line.lastIndexOf(':') + 1).stripSuffix("}").toLongOption
    ReadDate(json("text").str, seconds)

  /** The random dates among the saved ones. */
  val Random = 2000

  /** The dates that were chosen by hand, which are saved first. */
  def cases: Vector[String] = lines("cases.jsonl").map(ujson.read(_).str)

  def saved: Vector[ReadDate] = lines("php-8.3.jsonl").map(of)

  private def lines(file: String): Vector[String] =
    Source.fromResource(s"dates/$file")(using Codec.UTF8).getLines().toVector

/** `CompareDates {read.jsonl} {differences}`: compares our reading of dates with PHP's, which
  * `scripts/php-dates.sh read` wrote.
  */
object CompareDates:

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(read, differences) =>
      val dates = Files.readAllLines(Path.of(read)).asScala.map(ReadDate.of)
      val different = dates.flatMap(_.difference)
      Files.write(Path.of(differences), different.asJava): Unit
      val known = dates.count(_.seconds.isDefined)
      val counts = s"${dates.size} compared, $known of them dates, ${different.size} differ"
      println(counts) // scalafix:ok DisableSyntax.println
    case _ => sys.error("usage: CompareDates {read.jsonl} {differences}")
