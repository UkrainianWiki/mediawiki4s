package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.util.Random

/** Random texts for a date, made of pieces of the forms that PHP reads. */
private[expand] final class RandomDates(random: Random):

  private def oneOf(from: String*): String = from(random.nextInt(from.size))

  private def number(most: Int): String =
    val value = random.nextInt(most + 1).toString
    if random.nextInt(3) == 0 then s"0$value" else value

  private def two(most: Int): String = "%02d".format(random.nextInt(most + 1))

  private def year: String = random.nextInt(6) match
    case 0 => two(99)
    case 1 => number(999)
    case 2 => "%04d".format(random.nextInt(10000))
    case _ => (1900 + random.nextInt(200)).toString

  private def capitals(word: String): String = random.nextInt(6) match
    case 0 => word.toUpperCase
    case 1 => word
    case _ => word.capitalize

  private def month: String =
    capitals(
      oneOf(DateWords.Months ++ DateWords.ShortMonths ++ DateWords.RomanMonths*)
    )

  private def weekday: String =
    capitals(oneOf(DateWords.Days ++ DateWords.ShortDays ++ Vector("sundays", "weekday")*))

  private def gap: String = oneOf(" ", " ", " ", "", "-", ".", "/", ", ", "\t", "  ", "\u00a0")
  private def suffix: String = oneOf("", "", "", "", "st", "nd", "rd", "th")

  /** A date alone, most often one that is there. */
  def date: String = random.nextInt(16) match
    case 0 | 1 | 2 => s"$year-${two(12)}-${two(31)}"
    case 3         => s"$year-${number(13)}-${number(32)}"
    case 4         => s"${number(32)}.${number(13)}.$year"
    case 5         => s"${number(13)}/${number(32)}${oneOf("", s"/$year")}"
    case 6 | 7     => s"${number(31)}$suffix$gap$month$gap$year"
    case 8 | 9     => s"$month$gap${number(31)}$suffix${oneOf("", s"$gap$year")}"
    case 10        => s"$month$gap$year"
    case 11        => s"$year$gap$month"
    case 12        => s"$year${oneOf("", "-")}W${two(54)}${oneOf("", s"-${number(8)}")}"
    case 13        => s"$year${oneOf("", ".", "-")}${"%03d".format(random.nextInt(370))}"
    case 14        => s"$year/${two(12)}/${two(31)}"
    case _         => s"${oneOf("", "+", "-")}$year${two(12)}${two(31)}"

  private def zone: String = oneOf(
    "UTC",
    "Z",
    "GMT",
    "EST",
    "eest",
    "CET",
    "MSK",
    "Europe/Kiev",
    "europe/kyiv",
    "Asia/Tokyo",
    "America/New_York",
    "(UTC)",
    "(PDT",
    "GMT+3",
    "gmt-3",
    "Foo",
    "K",
    "abcdef",
    "Europe/Foo",
    "Etc/UTC",
    "UCT",
    s"${oneOf("+", "-")}${number(25)}",
    s"${oneOf("+", "-")}${two(14)}${oneOf("", ":")}${two(61)}",
    s"${oneOf("+", "-")}${two(14)}:${two(59)}:${two(59)}",
    s"+${number(9)}:${number(9)}"
  )

  private def meridian: String = oneOf("am", "pm", "AM", "P.M.", "a.m.", "p.m", "a", " pm", " a.m.")

  private def time: String = random.nextInt(9) match
    case 0 | 1 => s"${two(24)}:${two(60)}"
    case 2 | 3 => s"${two(24)}:${two(60)}:${two(61)}"
    case 4     => s"${number(25)}${oneOf(":", ".")}${number(60)}${oneOf("", s":${number(60)}")}"
    case 5     => s"${number(13)}${oneOf("", s":${two(60)}", s".${two(60)}:${two(60)}")}$meridian"
    case 6     => s"${two(24)}:${two(59)}:${two(59)}.${number(9999999)}"
    case 7     => s"${oneOf("", "t", "T")}${two(25)}${two(60)}${oneOf("", two(60))}"
    case _     => s"${number(12)}:${two(59)}:${two(59)}:${number(999)}$meridian"

  private def unit: String =
    if random.nextInt(5) == 0 then weekday
    else
      val names = DateWords.UnitNames.flatMap((_, names) => names) :+ "week"
      oneOf(Vector("day", "days", "month", "year", "hours") ++ names*)

  private def relative: String = random.nextInt(14) match
    case 0 | 1 | 2 | 3 =>
      s"${oneOf("+", "-", "-", "", "--", "+ ", "- ", "+-")}${number(400)}${oneOf(" ", " ", "")}$unit"
    case 4     => s"${oneOf("+", "-")}${number(2000000)}000 $unit"
    case 5 | 6 =>
      s"${capitals(oneOf("next", "last", "previous", "this", "first", "eight", "twelfth"))} $unit"
    case 7  => s"${oneOf("next", "last", "previous", "this", "third")} week"
    case 8  => s"${capitals(oneOf("first", "last"))} day of${oneOf("", " next month", s" $month")}"
    case 9  => s"${oneOf("first", "second", "fifth", "last", "this", "next")} $weekday of"
    case 10 => s"${capitals(oneOf("back", "front"))} of ${number(24)}${oneOf("", "pm", " am")}"
    case 11 => weekday
    case _  => oneOf("now", "today", "midnight", "noon", "tomorrow", "yesterday", "ago", "Now")

  private def odd: String = oneOf(
    "січня",
    "foo",
    "?",
    ",",
    ".",
    "-",
    "(",
    "ago",
    "of",
    "th",
    "@0",
    s"@${number(99999999)}",
    s"@-${number(99999)}.${number(999999)}",
    "\n",
    "\u202f",
    "2020",
    year,
    number(99999999),
    month,
    "10/Oct/2000:13:55:36 -0700",
    "2020-01-02T03:04:05.67+02:00",
    "20200102T10:20:30",
    "99999999999999999999 days",
    "@99999999999999999999",
    "2020:01:02 03:04:05",
    "20200102t102030",
    "Jan-05-2020",
    "2020-Feb-05"
  )

  private def piece: String = random.nextInt(20) match
    case 0 | 1 | 2 | 3 | 4 | 5 | 6 | 7 => date
    case 8 | 9 | 10 | 11               => time
    case 12 | 13 | 14 | 15 | 16        => relative
    case 17                            => zone
    case _                             => odd

  def next(): String =
    val more = random.nextInt(4)
    (0 to more).foldLeft("")((text, n) => if n == 0 then piece else s"$text$gap$piece").trim
