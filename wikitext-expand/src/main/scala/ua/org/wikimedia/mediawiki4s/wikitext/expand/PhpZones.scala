package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.format.DateTimeFormatter
import java.time.{ZoneId, ZonedDateTime}
import java.util.Locale

import scala.io.Source
import scala.jdk.CollectionConverters.*
import scala.util.Using

/** The zones that PHP knows by name. */
private[expand] object PhpZones:

  /** The short names, as `eest`, with the seconds that each is before UTC. The file is written by
    * `scripts/php-dates.sh zones`.
    */
  private lazy val short: Map[String, DateZone] =
    Using.resource(Source.fromInputStream(getClass.getResourceAsStream("zones.tsv"), "UTF-8")):
      _.getLines()
        .map(_.split('\t'))
        .collect { case Array(name, seconds) => name -> DateZone.Offset(seconds.toLong) }
        .toMap

  private lazy val regions: Map[String, String] =
    // Java lacks this old name of a zone.
    ZoneId.getAvailableZoneIds.asScala.map(id => lower(id) -> id).toMap + ("roc" -> "Asia/Taipei")

  /** The zone with this name, a short one or that of a region, in capitals or not. */
  def of(name: String): Option[DateZone] =
    val known = lower(name)
    short.get(known).orElse(regions.get(known).map(id => DateZone.Region(ZoneId.of(id).getRules)))

  /** The short name that a clock has at `time`, `EET`, or its distance from UTC, `+03`, where it
    * has none. What Java calls it counts only when PHP knows that name with the same distance.
    */
  def shortName(time: ZonedDateTime): String =
    val offset = time.getOffset.getTotalSeconds
    val name = time.format(InJava)
    if name == "UTC" then name
    else
      short.get(lower(name)) match
        case Some(DateZone.Offset(`offset`)) => name
        case Some(_)                         => throw Times.NotHere
        case None                            => time.format(InDigits)

  private val InJava = DateTimeFormatter.ofPattern("zzz", Locale.ENGLISH)
  private val InDigits = DateTimeFormatter.ofPattern("x", Locale.ENGLISH)

  private def lower(name: String): String = name.toLowerCase(Locale.ROOT)
