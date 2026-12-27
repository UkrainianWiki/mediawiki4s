package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.Instant

import scala.annotation.tailrec

/** Dates as PHP's `DateTime` reads them: `2020-1-31`, `1 May 2020`, `now - 9 days`, `last monday of
  * next month`. A text is taken apart into the [[DateForms]], at each place the longest that is
  * there.
  */
private[expand] object PhpDate:

  private lazy val forms = LongestMatch(DateForms.All.map(_.shape))

  /** The seconds since 1970 of the date `text`, in UTC unless it names a zone, `None` for one that
    * PHP does not read. What it leaves open is as at `now`.
    */
  def read(text: String, now: => Instant): Option[Long] =
    val trimmed = text.dropWhile(isBlank).reverse.dropWhile(isBlank).reverse
    val reading = DateReading()
    @tailrec
    def from(place: Int): Boolean =
      if place >= trimmed.length then true
      else
        forms.at(trimmed, place) match
          case None        => false
          case Some(found) =>
            reading.read(trimmed.slice(place, found.end), DateForms.All(found.shape).read)
            from(found.end)
    try Option.when(from(0))(reading.seconds(micros(now)))
    catch case _: (DateWords.NoDate.type | ArithmeticException) => None

  private def micros(now: Instant): Long =
    now.getEpochSecond * MicrosOfSecond + now.getNano / NanosOfMicro

  private val MicrosOfSecond = 1_000_000L
  private val NanosOfMicro = 1000L

  private def isBlank(char: Char): Boolean = " \t\n\r\u000b\f".contains(char)
