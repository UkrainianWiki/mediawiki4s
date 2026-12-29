package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import ua.org.wikimedia.mediawiki4s.wikitext.expand.PhpNumber

/** Writes a date as `MwTimeIsoFormatter.php` does: as far as it is known, without its calendar. */
private[wikidata] object TimeText:

  /** What the language of the wiki has for dates. */
  trait Words:

    /** The message `wikibase-time-precision-{key}` for `year`. */
    def message(key: String, year: String): String

    /** The name of a month, from 1. */
    def month(number: Int): String

    /** A day with the name of its month. */
    def day(number: Int, month: Int): String

  /** `time` is as Wikibase keeps it, `+2001-02-03T00:00:00Z`. */
  def of(time: String, precision: Int, words: Words): String = time match
    case Kept(sign, year, month, day) =>
      val localYear = yearText(sign == "-", year, precision, words)
      if precision <= OfYear then localYear
      else if precision == OfMonth && month.toInt > 0 then s"${words.month(month.toInt)} $localYear"
      else if precision == OfDay && month.toInt > 0 && day.toInt > 0 then
        s"${words.day(day.toInt, month.toInt)} $localYear"
      else time
    case _ => time

  private def yearText(isBefore: Boolean, year: String, precision: Int, words: Words): String =
    val era = if isBefore then "BCE-" else ""
    val large = Units
      .get(precision)
      .flatMap: unit =>
        val shown = unit.round(year.toDouble / unit.years) * unit.shown
        Option.when(shown != 0)(
          words.message(s"$era${unit.key}", BigDecimal(shown).toBigInt.toString)
        )
    large.getOrElse:
      val short = year.dropWhile(_ == '0')
      val shown = if short.isEmpty then "0" else short
      if isBefore then words.message("BCE", shown)
      else if shown.length <= ShortYear then words.message("CE", shown)
      else shown

  /** What a date is counted in that is not known to the year.
    *
    * @param years
    *   how many years one is
    * @param shown
    *   what the message counts one as
    */
  private final case class Unit(key: String, years: Double, shown: Double, round: Double => Double)

  private val nearest: Double => Double = PhpNumber.rounded(_, 0)

  private val Units: Map[Int, Unit] = Vector(
    Unit("Gannum", 1e9, 1, nearest),
    Unit("Mannum", 1e8, 1e2, nearest),
    Unit("Mannum", 1e7, 1e1, nearest),
    Unit("Mannum", 1e6, 1, nearest),
    Unit("annum", 1e5, 1e5, nearest),
    Unit("annum", 1e4, 1e4, nearest),
    Unit("millennium", 1e3, 1, math.ceil),
    Unit("century", 1e2, 1, math.ceil),
    Unit("10annum", 1e1, 1e1, math.floor)
  ).zipWithIndex.map((unit, precision) => precision -> unit).toMap

  private val OfYear = 9
  private val OfMonth = 10
  private val OfDay = 11

  /** A year of so many digits is told apart from a day by its era. */
  private val ShortYear = 2

  private val Kept = """([-+])(\d+)-(\d\d)-(\d\d)T.*""".r
