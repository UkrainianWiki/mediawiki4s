package ua.org.wikimedia.mediawiki4s.replicas

import java.time.format.{DateTimeFormatter, ResolverStyle}
import java.time.temporal.ChronoUnit
import java.time.{Instant, ZoneOffset}

/** The times of MediaWiki's tables: 14 digits, `yyyyMMddHHmmss`, in UTC. */
private[replicas] object Times:

  private val Digits =
    DateTimeFormatter
      .ofPattern("uuuuMMddHHmmss")
      .withZone(ZoneOffset.UTC)
      .withResolverStyle(ResolverStyle.STRICT)

  private val First = Instant.parse("0000-01-01T00:00:00Z")
  private val End = Instant.parse("+10000-01-01T00:00:00Z")

  /** The time that `text` tells.
    *
    * @throws java.time.DateTimeException
    *   when it tells none; the message holds the text
    */
  def read(text: String): Instant = Instant.from(Digits.parse(text))

  /** `at` as the tables write it, a fraction of a second left out.
    *
    * @throws IllegalArgumentException
    *   for a year that four digits do not hold
    */
  def write(at: Instant): String =
    require(!at.isBefore(First) && at.isBefore(End), "a time's year takes four digits")
    Digits.format(at)

  /** `at` as the tables write it, a fraction of a second rounded up to the next one: the first time
    * of a table that is not before `at`.
    *
    * @throws IllegalArgumentException
    *   as [[write]]
    */
  def writeUp(at: Instant): String =
    val whole = write(at)
    if at.getNano == 0 then whole else write(at.truncatedTo(ChronoUnit.SECONDS).plusSeconds(1))
