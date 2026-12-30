package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.math.BigDecimal
import java.util.Locale

import scala.annotation.tailrec
import scala.util.matching.Regex

/** `{{#coordinates:}}` as MediaWiki's extension GeoData reads it (`CoordinatesParserFunction`): a
  * latitude and a longitude, each of one to three numbers and maybe a letter, and what is there, by
  * names or in one text of the form `type:city_region:UA`.
  */
private[expand] object CoordinatesFunction:

  val ById: Map[String, FunctionCall => Result] = Map("coordinates" -> result)

  private def result(call: FunctionCall): Result =
    val run = call.run
    val written = Written.of(call)
    val made = for
      place <- Reading(run, written).place
      places <- added(place, run)
    yield places
    made match
      case Right(places) =>
        run.facts = run.facts.copy(places = places)
        Result.Text("")
      case Left(message) =>
        Result.Wikitext(message.fold("")(text => s"<span class=\"error\">$text</span>"))

  /** The places of the page with `place`, or the message for why it cannot be one of them; that
    * there are too many is told once.
    */
  private def added(place: Coordinates, run: Run): Either[Option[String], Places] =
    val places = run.facts.places
    if places.size >= run.limits.coordinates then Left(Option.unless(places.isOver)(tooMany(run)))
    else if place.isPrimary && places.primary.isDefined then
      Left(Some(run.message("geodata-multiple-primary")))
    else
      run.holdBeside(place.length)
      Right(places.and(place))

  private def tooMany(run: Run): String =
    run.note(Problem.Kind.OverLimit("coordinates"))
    run.facts = run.facts.copy(places = run.facts.places.copy(isOver = true))
    val limit = numbersOf(run).written(run.limits.coordinates.toString)
    run.message("geodata-limit-exceeded", limit)

  /** The numbers of the wiki's own language, whatever the page's is. */
  private def numbersOf(run: Run): Numbers =
    val code = run.site.general.lang
    run.numbersOf(
      LanguageRules.of(code).getOrElse(throw Unsupported(Problem.Kind.NoLanguage(code)))
    )

  /** The arguments of a call: the numbers and letters of the coordinates, and the others by their
    * names. Those that one text gives together count less than one that has its own.
    */
  private final case class Written(parts: Vector[String], named: Map[String, String]):

    def and(value: String, primary: Set[String]): Written =
      if primary.exists(word => contains(value, word)) then
        copy(named = named.updated(Primary, value))
      else if isTogether(value) then copy(named = named.updated(Together, value))
      else if value.isEmpty then this
      else copy(parts = parts :+ value)

    def whole: Written = named.get(Together).fold(this)(text => copy(named = taken(text) ++ named))

  private object Written:

    def of(call: FunctionCall): Written =
      val primary = wordsOfPrimary(call.run)
      val first = Written(Vector.empty, Map.empty).and(call.first, primary)
      (1 until call.size)
        .foldLeft(first): (written, n) =>
          val argument = call.named(n)
          val value = argument.value
          argument.name match
            case Some(name) => written.copy(named = written.named.updated(name, value))
            case None       => written.and(value, primary)
        .whole

  private val Primary = "primary"
  private val Together = "geohack"

  /** An argument is primary when it has one of these anywhere in it. */
  private def wordsOfPrimary(run: Run): Set[String] =
    run.site.syntax.words.others.get(Primary).fold(Set(Primary))(_.map(_.text))

  private def contains(text: String, word: String): Boolean =
    text.indices.exists(text.regionMatches(true, _, word, 0, word.length))

  /** Whether `text` has a colon that is not after a blank. */
  private def isTogether(text: String): Boolean =
    text.indices.drop(1).exists(n => text(n) == ':' && !Blank.contains(text(n - 1)))

  private val Blank = " \t\n\r\u000b\f"

  /** What a text of the form `type:city_region:UA` says, by its names. */
  private def taken(text: String): Map[String, String] =
    text
      .replace('_', ' ')
      .split(' ')
      .toVector
      .collect { case s"$name:$value" => name -> value }
      .toMap

  /** What PHP takes for false. */
  private def isNothing(text: String): Boolean = text.isEmpty || text == "0"

  /** Reads what is `written` in a call. */
  private final class Reading(run: Run, written: Written):

    private def named(name: String): Option[String] = written.named.get(name)

    private val globe: Globe =
      named("globe")
        .filterNot(isNothing)
        .fold(Globe.Earth)(name => Globe.named(name.toLowerCase(Locale.ROOT)))

    /** The place, or the message for what is wrong. */
    def place: Either[Option[String], Coordinates] =
      val (north, east) = written.parts.splitAt(written.parts.size / Axes)
      for
        _ <- known(Option.when(isWhole)(()), "geodata-bad-input")
        latitude <- known(
          degrees(north, -MostLatitude, MostLatitude, Map("N" -> 1, "S" -> -1)),
          "geodata-bad-latitude"
        )
        longitude <- known(
          degrees(east, globe.least, globe.most, Map("E" -> globe.east, "W" -> -globe.east)),
          "geodata-bad-longitude"
        )
      yield described(latitude, longitude)

    private def known[A](value: Option[A], message: String): Either[Option[String], A] =
      value.toRight(Some(run.message(message)))

    private def isWhole: Boolean =
      val size = written.parts.size
      size > 0 && size <= MostParts && size % Axes == 0

    private def described(latitude: Double, longitude: Double): Coordinates =
      val kind = named("type").map(text => withoutNote(text).toLowerCase(Locale.ROOT))
      val (country, region) = named("region").map(inCapitals) match
        case Some(Region(country, region)) => (Some(country), Option(region))
        case _                             => (None, None)
      Coordinates(
        latitude,
        longitude,
        globe.name,
        named(Primary).isDefined,
        named("dim")
          .flatMap(metres)
          .orElse(named("scale").flatMap(byScale))
          .orElse(kind.flatMap(Sizes.get))
          .getOrElse(UsualSize),
        kind,
        named("name"),
        country,
        region
      )

    /** The degrees that `parts` make: degrees, minutes and seconds, and maybe a letter, which
      * `signs` has. Only the last number may have a fraction, but for zeros after it.
      */
    private def degrees(
        parts: Vector[String],
        least: Double,
        most: Double,
        signs: Map[String, Int]
    ): Option[Double] =
      val sign = Option.when(parts.size > 1)(parts.last).flatMap(signOf(_, signs))
      val numbers = if sign.isDefined then parts.init else parts
      for
        _ <- Option.when(numbers.size <= MostNumbers)(())
        sum <- summed(numbers, least, most)
        _ <- Option.unless(sign.isDefined && sum < 0)(())
        signed = sum * sign.getOrElse(1)
        value = if least == 0 && signed < 0 then signed + most else signed
        _ <- Option.when(value >= least && value <= most)(())
      // Not a zero with a minus
      yield value + 0.0

    private def signOf(text: String, signs: Map[String, Int]): Option[Int] =
      signs.get(Php.trimmed(text).toUpperCase(Locale.ROOT))

    private def summed(parts: Vector[String], least: Double, most: Double): Option[Double] =
      @tailrec def rest(n: Int, sum: Double, share: Double, isBroken: Boolean): Option[Double] =
        if n == parts.size then Some(sum)
        else
          val (from, to) = if n == 0 then (least, most) else (0.0, MostSixtieths)
          val number = Option
            .unless(isBroken && !isNothing(parts(n)))(parts(n))
            .flatMap(numberOf)
            .filter(number => number >= from && number <= to)
          number match
            case None        => None
            case Some(value) =>
              val sign = if sum < 0 then -1 else 1
              rest(n + 1, sum + value * share * sign, share / Sixty, value != value.toLong)
      rest(0, 0.0, 1.0, isBroken = false)

    private def numberOf(text: String): Option[Double] =
      val number = if PhpNumber.isNumeric(text) then text else numbersOf(run).read(text)
      Option.when(PhpNumber.isNumeric(number))(PhpNumber.number(number))

  private val MostLatitude = 90.0

  /** A latitude and a longitude have the same number of parts. */
  private val Axes = 2

  /** How many texts make a latitude and a longitude at most, and how many of one are numbers. */
  private val MostParts = 8
  private val MostNumbers = 3

  private val Sixty = 60.0

  /** The most minutes or seconds. */
  private val MostSixtieths = 59.99999999

  /** `text` without a note in brackets in its last line and what follows that. */
  private def withoutNote(text: String): String =
    val end = if text.endsWith("\n") then text.length - 1 else text.length
    val line = text.lastIndexOf('\n', end - 1) + 1
    val open = text.indexOf('(', line)
    val close = if open < 0 then -1 else text.indexOf(')', open)
    if close < 0 then text else text.substring(0, open) + text.substring(end)

  private val Region: Regex = "([A-Z]{2})(?:-([A-Z0-9]{1,3}))?\n?".r

  /** PHP's `strtoupper`, which leaves all but ASCII. */
  private def inCapitals(text: String): String =
    text.map(char => if char >= 'a' && char <= 'z' then char.toUpper else char)

  private val Metres: Regex = "([0-9]+)([kK]?)[mM]\n?".r

  /** How many metres `text`, `300`, `300m` or `5km`, is; none for less than one. */
  private def metres(text: String): Option[Long] = text match
    case Metres(digits, kilo) =>
      val number = PhpNumber.whole(digits)
      Option.when(number > 0)(if kilo.isEmpty then number else thousands(number))
    case _ => positive(text)

  private def positive(text: String): Option[Long] =
    Option.when(PhpNumber.isNumeric(text) && PhpNumber.number(text) > 0)(PhpNumber.whole(text))

  private val Kilo = 1000L

  /** `number` times a thousand; past the end of the whole numbers what is left of it in 64 bits, as
    * PHP has it.
    */
  private def thousands(number: Long): Long =
    if number <= Long.MaxValue / Kilo then number * Kilo
    else BigDecimal(number.toDouble * Kilo).toBigInteger.longValue

  /** A map of the scale 1 to `text` shows about a tenth of that in metres. */
  private def byScale(text: String): Option[Long] =
    positive(text).map: scale =>
      if scale % Tenth == 0 then scale / Tenth else (scale.toDouble / Tenth).toLong

  private val Tenth = 10

  /** How large what is there is when the page does not say, in metres. */
  private val UsualSize = 1_000L

  /** The same by its kind, as Wikimedia's wikis have it. */
  private val Sizes: Map[String, Long] = Map(
    "country" -> 1_000_000L,
    "satellite" -> 1_000_000L,
    "state" -> 300_000L,
    "adm1st" -> 100_000L,
    "adm2nd" -> 30_000L,
    "adm3rd" -> 10_000L,
    "city" -> 10_000L,
    "isle" -> 10_000L,
    "mountain" -> 10_000L,
    "river" -> 10_000L,
    "waterbody" -> 10_000L,
    "event" -> 5_000L,
    "forest" -> 5_000L,
    "glacier" -> 5_000L,
    "airport" -> 3_000L,
    "railwaystation" -> UsualSize,
    "edu" -> UsualSize,
    "pass" -> UsualSize,
    "camera" -> UsualSize,
    "landmark" -> UsualSize
  )
