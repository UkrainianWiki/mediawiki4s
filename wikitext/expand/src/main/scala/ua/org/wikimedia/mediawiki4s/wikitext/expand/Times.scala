package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.format.DateTimeFormatter
import java.time.{Instant, LocalDateTime, ZoneId, ZoneOffset, ZonedDateTime}
import java.util.Locale

import scala.collection.mutable

import Problem.Kind
import Result.Text

/** The times that one page writes by its `#time` and its kin. MediaWiki bounds how long all their
  * formats may be, and does not count what a page has asked for before.
  */
private[expand] final class Times(run: Run):

  import Times.*

  /** The seconds of what was written before. Its text is made anew, so that a message that is
    * missing is told for each call.
    */
  private val known = mutable.HashMap.empty[Request, Long]
  private var bytes = 0L // scalafix:ok DisableSyntax.var

  private def now: Instant = if Clock.hasFourDigits(run.now) then run.now else throw NotHere

  /** What `request` asks for, or the notice why it cannot be had. */
  def written(request: Request): String =
    val asked =
      if request.date.isEmpty then request.copy(date = now.atZone(Utc).format(Stamp)) else request
    known.get(asked) match
      case Some(found) => inZone(request, found).fold(told, identity)
      case None        => writtenFirst(request, asked)

  private def writtenFirst(request: Request, asked: Request): String =
    seconds(request.date) match
      case None        => told(TimeFault.NoTime)
      case Some(found) =>
        bytes += Escaping.bytes(request.format)
        if bytes > MostBytes then error("pfunc_time_too_long")
        else
          val text = inZone(request, found)
          if text.isRight && isKept(asked) then known(asked) = found
          text.fold(told, identity)

  /** What a module's `request` asks for: MediaWiki does not bound those. */
  def forModule(request: Request): Either[TimeFault, String] =
    seconds(request.date).toRight(TimeFault.NoTime).flatMap(inZone(request, _))

  private def told(fault: TimeFault): String = error(fault match
    case TimeFault.NoTime   => "pfunc_time_error"
    case TimeFault.TooSmall => "pfunc_time_too_small"
    case TimeFault.TooBig   => "pfunc_time_too_big")

  /** The seconds since 1970 of `date`. */
  private def seconds(date: String): Option[Long] =
    if date.isEmpty then Some(now.getEpochSecond)
    // PHP takes four digits for hours and minutes.
    else PhpDate.read(if Year.matches(date) then s"00:00 $date" else date, now)

  private def inZone(request: Request, seconds: Long): Either[TimeFault, String] =
    val zone = if request.isLocal then run.site.zone else Utc
    val local = Civil.of(seconds + DateZone.Region(zone.getRules).offsetAt(seconds))
    if local.year < 0 then Left(TimeFault.TooSmall)
    else if local.year > LastYear then Left(TimeFault.TooBig)
    else
      val rules = rulesOf(request.language)
      Right(written(request.format, shown(local, zone), rules))

  /** The time at which the clocks of `zone` show `local`. Of an hour that they show twice it may be
    * another than was read: MediaWiki reads what the clocks show once more.
    */
  private def shown(local: Civil, zone: ZoneId): ZonedDateTime =
    val asUtc = local.seconds
    val rules = DateZone.Region(zone.getRules)
    val offset = rules.offsetAt(asUtc - rules.offsetAt(asUtc))
    val time = LocalDateTime.ofEpochSecond(asUtc, 0, ZoneOffset.UTC)
    ZonedDateTime.ofInstant(time, ZoneOffset.ofTotalSeconds(offset.toInt), zone)

  /** The rules of the language that a call names, or of the page's when it names none. */
  def rulesOf(language: String): LanguageRules =
    if !LanguageCode.matches(language) then run.language
    else run.rulesOf(language)

  /** `time` by `format` in the language of `rules`. */
  def written(format: String, time: ZonedDateTime, rules: LanguageRules): String =
    DateFormat.written(format, time, names(rules), run.numbersOf(rules).ungrouped)

  /** The names in the language of `rules`, those that the wiki gives them when it is its own. */
  private def names(rules: LanguageRules): TimeNames =
    val isOwn = rules.code == run.site.general.lang
    def name(keys: Vector[String], names: Vector[String], index: Int) =
      if isOwn then run.word(keys(index), names(index)) else names(index)
    new TimeNames:
      def month(number: Int): String = name(MonthKeys, rules.time.months, number - 1)
      def monthOf(number: Int): String = name(MonthOfKeys, rules.time.monthsOf, number - 1)
      def monthShort(number: Int): String = name(ShortMonthKeys, rules.time.shortMonths, number - 1)
      def day(number: Int): String = name(DateWords.Days, rules.time.days, number)
      def dayShort(number: Int): String = name(DateWords.ShortDays, rules.time.shortDays, number)

  private def error(key: String): String =
    Marks.errorStrong(Escaping.htmlWithApostrophe(run.notice(key)))

  /** `{{#timef:date|form|language}}`. */
  private def formed(call: FunctionCall, isLocal: Boolean): String =
    val date = call.first
    val form = call(1)
    val chosen =
      if form.isEmpty then Some("both")
      else LanguageRules.Formats.find(name => run.site.syntax.isWord(s"timef-$name", form))
    chosen.fold(error("pfunc_timef_bad_format")): name =>
      val rules = rulesOf(call(LanguageAt))
      written(Request(rules.time.formats(name), date, rules.code, isLocal))

private[expand] object Times:

  /** @param language
    *   the code of a language, as the call has it
    * @param isLocal
    *   whether the time is written in the wiki's zone
    */
  final case class Request(format: String, date: String, language: String, isLocal: Boolean)

  /** A part of a time that is not here: one in another calendar, a zone whose name is not known, or
    * a time of the expansion beyond the years 1 to 9999.
    */
  def NotHere: Unsupported = Unsupported(Kind.NoFunction("time"))

  private val MostBytes = 6000
  private val LastYear = 9999L
  private val Year = "[0-9]{4}".r
  private val LanguageCode = "[a-z0-9-]{2,128}".r
  private val Utc = ZoneId.of("UTC")

  /** Whether a time is worth keeping: long dates would fill the memory, and a call without a format
    * counts for nothing.
    */
  private def isKept(request: Request): Boolean =
    request.format.nonEmpty && request.date.length <= LongestKept

  private val LongestKept = 1000

  private val Stamp = DateTimeFormatter.ofPattern("uuuuMMddHHmmss", Locale.ROOT)

  // Where the arguments stand.
  private val LanguageAt = 2
  private val ZoneOfTime = 3

  val ById: Map[String, FunctionCall => Result] = Map(
    "time" -> (call =>
      val asked = Request(call.first, call(1), call(LanguageAt), isLocal = false)
      Text(call.run.times.written(asked.copy(isLocal = isTrue(call(ZoneOfTime)))))
    ),
    "timel" -> (call =>
      Text(call.run.times.written(Request(call.first, call(1), call(LanguageAt), isLocal = true)))
    ),
    "timef" -> (call => Text(call.run.times.formed(call, isLocal = false))),
    "timefl" -> (call => Text(call.run.times.formed(call, isLocal = true)))
  )

  private def isTrue(text: String): Boolean = text.nonEmpty && text != "0"

  // The messages with the names of the months.
  private val MonthKeys = DateWords.Months.map(name => if name == "may" then "may_long" else name)
  private val MonthOfKeys = DateWords.Months.map(name => s"$name-gen")
  private val ShortMonthKeys = DateWords.ShortMonths.filterNot(_ == "sept")

  /** The messages with the names of months and days. */
  def Keys: Vector[String] =
    MonthKeys ++ MonthOfKeys ++ ShortMonthKeys ++ DateWords.Days ++ DateWords.ShortDays

  /** The variables with the names of the month and the day. */
  val Variables: Map[String, Run => String] =
    val forms: Map[String, String] =
      Map("monthname" -> "F", "monthnamegen" -> "xg", "monthabbrev" -> "M", "dayname" -> "l")
    forms.flatMap: (id, format) =>
      def text(name: String, zone: Run => ZoneId)(run: Run) =
        if !Clock.hasFourDigits(run.now) then throw Unsupported(Kind.NoVariable(name))
        run.times.written(format, run.now.atZone(zone(run)), run.language)
      Map(
        s"current$id" -> text(s"current$id", _ => Utc),
        s"local$id" -> text(s"local$id", _.site.zone)
      )
