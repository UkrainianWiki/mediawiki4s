package ua.org.wikimedia.mediawiki4s.wikitext.expand

import Shape.*

/** The forms in which PHP reads dates, after the grammar of its library timelib
  * (https://github.com/php/php-src/blob/php-8.3.0/ext/date/lib/parse_date.re), whose names they
  * have.
  */
private[expand] object DateForms:

  /** @param read
    *   what is done with a text of this `shape`
    */
  final case class Form(shape: Shape, read: DateReading => Unit)

  // The numbers of digits and letters are part of the grammar.
  // scalafix:off NoMagicNumber

  private val digit = between('0', '9')
  private val letter = between('a', 'z') | between('A', 'Z')
  private val sign = oneOf("+-")
  private val point = exactly(".")
  private val dash = exactly("-")
  private val slash = exactly("/")
  private val colon = exactly(":")

  private val narrowBlank = exactly("\u202f")
  private val fixedBlank = exactly("\u00a0")
  private val space = oneOf(" \t").some | fixedBlank.some | narrowBlank.some
  private val mayBeSpace = space.maybe

  // Times.
  private val hour24 = oneOf("01").maybe ~ digit | exactly("2") ~ between('0', '4')
  private val hour24lz = oneOf("01") ~ digit | exactly("2") ~ between('0', '4')
  private val hour12 = exactly("0").maybe ~ between('1', '9') | exactly("1") ~ between('0', '2')
  private val minute = between('0', '5').maybe ~ digit
  private val minutelz = between('0', '5') ~ digit
  private val second = minute | exactly("60")
  private val secondlz = minutelz | exactly("60")
  private val frac = point ~ digit.some
  private val divider = oneOf(":.")
  private val t = word("t").maybe
  private val meridian =
    oneOf("AaPp") ~ point.maybe ~ oneOf("Mm") ~ point.maybe ~ oneOf(s"$End\t ")

  // Zones.
  private val tz =
    exactly("(").maybe ~ letter.times(1, 6) ~ exactly(")").maybe |
      between('A', 'Z') ~ between('a', 'z').some ~ (oneOf("_/-") ~ letter.some).some
  private val tzcorrection =
    exactly("GMT").maybe ~ sign ~
      (hour24 ~ (colon.maybe ~ minute).maybe |
        hour24lz ~ minutelz ~ secondlz |
        hour24lz ~ colon ~ minutelz ~ colon ~ secondlz)

  // Dates.
  private val month = exactly("0").maybe ~ digit | exactly("1") ~ between('0', '2')
  private val monthlz = exactly("0") ~ digit | exactly("1") ~ between('0', '2')
  private val daysuf = Vector("st", "nd", "rd", "th").map(exactly).reduce(_ | _)
  private val day =
    (between('0', '2').maybe ~ digit | exactly("3") ~ oneOf("01")) ~ daysuf.maybe
  private val daylz = between('0', '2') ~ digit | exactly("3") ~ oneOf("01")
  private val year = digit.times(1, 4)
  private val year2 = digit.times(2, 2)
  private val year4 = digit.times(4, 4)
  private val yearx = sign ~ digit.times(5, 19)
  private val dayofyear =
    exactly("00") ~ between('1', '9') | exactly("0") ~ between('1', '9') ~ digit |
      oneOf("12") ~ digit ~ digit | exactly("3") ~ between('0', '5') ~ digit |
      exactly("36") ~ between('0', '6')
  private val weekofyear =
    exactly("0") ~ between('1', '9') | between('1', '4') ~ digit | exactly("5") ~ between('0', '3')

  private val monthabbr = words(DateWords.ShortMonths*)
  private val monthfull = words(DateWords.Months*)
  private val monthtext =
    monthfull | monthabbr | DateWords.RomanMonths.map(exactly).reduce(_ | _)

  private val dayname = words(DateWords.Days.flatMap(name => Vector(name, s"${name}s"))*) |
    words(DateWords.ShortDays*)
  private val daytext = dayname | words("weekday", "weekdays")

  private val gap = oneOf(" .\t-").many
  private val datenoyear =
    monthtext ~ gap ~ day ~ (oneOf(",.stndrh\t ").some | exactly(End.toString))

  private val timeshort12 = hour12 ~ divider ~ minutelz ~ mayBeSpace ~ meridian
  private val timelong12 =
    hour12 ~ divider ~ minute ~ divider ~ secondlz ~ mayBeSpace ~ meridian
  private val timeshort24 = t ~ hour24 ~ divider ~ minute
  private val timelong24 = timeshort24 ~ divider ~ second
  private val iso8601normtz =
    timeshort24 ~ divider ~ secondlz ~ mayBeSpace ~ (tzcorrection | tz)

  // Relative times.
  private val reltextnumber = words("eight" +: DateWords.Counting*)
  private val reltexttext = words("next", "last", "previous", "this")
  private val reltextunit =
    DateWords.UnitNames.flatMap((_, names) => names).map(word).reduce(_ | _) | daytext
  private val relnumber = sign.many ~ oneOf(" \t").many ~ digit.times(1, 13)

  private val relative = relnumber ~ mayBeSpace ~ (reltextunit | word("week"))

  private val soap = year4 ~ dash ~ monthlz ~ dash ~ daylz ~ exactly("T") ~ hour24lz ~ colon ~
    minutelz ~ colon ~ secondlz ~ frac ~ tzcorrection.maybe
  private val xmlrpc = year4 ~ monthlz ~ daylz ~ exactly("T") ~ hour24 ~ colon ~ minutelz ~
    colon ~ secondlz
  private val xmlrpcnocolon = year4 ~ monthlz ~ daylz ~ word("t") ~ hour24 ~ minutelz ~ secondlz
  private val wddx =
    year4 ~ dash ~ month ~ dash ~ day ~ exactly("T") ~ hour24 ~ colon ~ minute ~ colon ~ second
  private val exif = year4 ~ colon ~ monthlz ~ colon ~ daylz ~ exactly(" ") ~ hour24lz ~ colon ~
    minutelz ~ colon ~ secondlz

  /** The forms with what each does with its text. When several take the same text, it is the first
    * of them.
    */
  val All: Vector[Form] = Vector(
    Form(word("yesterday"), _.midnightOf(-1)),
    Form(word("now"), _ => ()),
    Form(word("noon"), _.noon()),
    Form(words("midnight", "today"), _.forgetTime()),
    Form(word("tomorrow"), _.midnightOf(1)),
    Form(exactly("@") ~ dash.maybe ~ digit.some, _.timestamp(withFraction = false)),
    Form(
      exactly("@") ~ dash.maybe ~ digit.some ~ point ~ digit.times(0, 6),
      _.timestamp(withFraction = true)
    ),
    Form(words("first day of", "last day of"), _.edgeOfMonth()),
    Form(words("back of ", "front of ") ~ hour24 ~ (mayBeSpace ~ meridian).maybe, _.aroundHour()),
    Form((reltextnumber | reltexttext) ~ space ~ dayname ~ space ~ word("of"), _.weekdayOfMonth()),
    Form(hour12 ~ mayBeSpace ~ meridian | timeshort12 | timelong12, _.timeOfHalfDay()),
    Form(
      hour12 ~ colon ~ minutelz ~ colon ~ secondlz ~ divider ~ digit.some ~ meridian,
      _.timeOfHalfDay()
    ),
    Form(word("t") ~ hour24 | timeshort24 | timelong24 | timelong24 ~ frac, _.time()),
    Form(t ~ hour24lz ~ minutelz, _.timeOrYear()),
    Form(t ~ hour24lz ~ minutelz ~ secondlz, _.timeWithoutColons()),
    Form(month ~ slash ~ day | month ~ slash ~ day ~ slash ~ year, _.american()),
    Form(
      sign.maybe ~ year4 ~ dash ~ monthlz ~ dash ~ daylz |
        year4 ~ slash ~ monthlz ~ slash ~ daylz ~ slash.maybe |
        year4 ~ slash ~ month ~ slash ~ day,
      _.signedYearMonthDay(4)
    ),
    Form(year2 ~ dash ~ monthlz ~ dash ~ daylz, _.yearMonthDay()),
    Form(yearx ~ dash ~ monthlz ~ dash ~ daylz, _.signedYearMonthDay(19)),
    Form(year4 ~ dash ~ month, _.yearMonth()),
    Form(year ~ dash ~ month ~ dash ~ day, _.yearMonthDay()),
    Form(day ~ gap ~ monthtext ~ gap ~ year, _.dayNameYear()),
    Form(day ~ oneOf(".\t-") ~ month ~ oneOf(".-") ~ year4, _.dayMonthYear(4)),
    Form(day ~ oneOf(".\t") ~ month ~ point ~ year2, _.dayMonthYear(2)),
    Form(monthtext ~ gap ~ year4, _.nameYear()),
    Form(year4 ~ gap ~ monthtext, _.yearName()),
    Form(monthtext ~ gap ~ day ~ oneOf(",.stndrh\t ").some ~ year | datenoyear, _.nameDayYear()),
    Form(day ~ gap ~ monthtext, _.dayName()),
    Form(year4 ~ monthlz ~ daylz, _.fullYearMonthDay()),
    Form(xmlrpc | xmlrpcnocolon | soap | wddx | exif, _.dateAndTime()),
    Form(year4 ~ oneOf(".-").maybe ~ dayofyear, _.dayOfYear()),
    Form(
      year4 ~ dash.maybe ~ exactly("W") ~ weekofyear ~ dash.maybe ~ between('0', '7'),
      _.dayOfWeekOfYear()
    ),
    Form(year4 ~ dash.maybe ~ exactly("W") ~ weekofyear, _.weekOfYear()),
    Form(monthabbr ~ dash ~ daylz ~ dash ~ year, _.nameDayYear()),
    Form(year ~ dash ~ monthabbr ~ dash ~ daylz, _.yearNameDay()),
    Form(
      day ~ slash ~ monthabbr ~ slash ~ year4 ~ colon ~ hour24lz ~ colon ~ minutelz ~ colon ~
        secondlz ~ space ~ tzcorrection,
      _.logged()
    ),
    Form(year4, _.yearAlone()),
    Form(word("ago"), _.ago()),
    Form(daytext, _.nextWeekday()),
    Form(reltexttext ~ space ~ word("week"), _.relativeWeek()),
    Form((reltextnumber | reltexttext) ~ space ~ reltextunit, _.relativeByWord()),
    Form(monthfull | monthabbr, _.monthAlone()),
    Form(tzcorrection | tz, _.zone()),
    Form(datenoyear ~ (timeshort12 | timelong12), _.dayAndTimeOfHalfDay()),
    Form(datenoyear ~ (timeshort24 | timelong24 | iso8601normtz), _.dayAndTime()),
    Form(relative, _.relative()),
    Form(oneOf(".,") | space | oneOf(s"$End\n"), _ => ())
  )
