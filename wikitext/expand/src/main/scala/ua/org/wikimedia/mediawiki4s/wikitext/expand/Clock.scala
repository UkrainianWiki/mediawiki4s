package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.ZoneOffset.UTC
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import java.time.{Instant, ZonedDateTime}
import java.util.Locale

/** The variables of the time, for the languages that write it with the digits 0 to 9. */
private[expand] object Clock:

  /** What each gives, by its id without `current` or `local`. */
  private val Forms: Map[String, ZonedDateTime => String] =
    Map(
      "year" -> written("uuuu"),
      "month" -> written("MM"),
      "month1" -> written("M"),
      "day" -> written("d"),
      "day2" -> written("dd"),
      "hour" -> written("HH"),
      "time" -> written("HH:mm"),
      "timestamp" -> written("uuuuMMddHHmmss"),
      "dow" -> (time => (time.getDayOfWeek.getValue % DaysOfWeek).toString),
      "week" -> (time => time.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR).toString)
    )

  private val DaysOfWeek = 7

  private def written(form: String): ZonedDateTime => String =
    val formatter = DateTimeFormatter.ofPattern(form, Locale.ROOT)
    _.format(formatter)

  val Variables: Map[String, Run => String] =
    Forms.flatMap: (id, form) =>
      Map(
        s"current$id" -> variable(s"current$id", id, run => form(run.now.atZone(UTC))),
        s"local$id" -> variable(s"local$id", id, run => form(run.now.atZone(run.site.zone)))
      )

  private def variable(name: String, form: String, text: Run => String): Run => String =
    run =>
      if isOtherwise(form, run.site.general.lang) || !hasFourDigits(run.now) then
        throw Unsupported(Problem.Kind.NoVariable(name))
      else text(run)

  /** Whether the year of `time` is written with four digits, in any time zone. Of a time beyond
    * that nothing is written.
    */
  def hasFourDigits(time: Instant): Boolean = time.isAfter(First) && time.isBefore(Last)

  private val First = Instant.parse("0001-01-02T00:00:00Z")
  private val Last = Instant.parse("9999-12-31T00:00:00Z")

  /** Whether `language` writes `form` in its own way. */
  private def isOtherwise(form: String, language: String): Boolean =
    form match
      case "timestamp" => false
      case "time"      => OwnDigits(language) || OwnTime(language)
      case _           => OwnDigits(language)

  private def languages(codes: String): Set[String] = codes.stripMargin.split("\\s+").toSet

  /** Those with digits of their own in MediaWiki 1.47 (`Language::formatNum`). */
  private val OwnDigits: Set[String] = languages(
    """acm aeb-arab anp ar as awa azb bcc bgc bgn bh bho blk bn bo bpy bqi ccp ckb dty dz fa glk
      |gu hi hno kjp kk-arab kk-cn km kn ks ks-arab ks-deva ksw ku-arab lki lo lrc luz lzh mag
      |mai mni mnw mr my mzn ne new nod nqo or pi pnb ps rki sa sat sd sdh skr skr-arab
      |zh-classical"""
  )

  /** Those that write a time in another form than `03:04` (`Language::time`). */
  private val OwnTime: Set[String] = languages(
    """abs ace ban bbc-latn bew bjn btm bug bug-bugi fi fit frs fy gag gor id jv kge kiu krl ljp
      |ltg lv lzz mad map-bms min mui mwl nia oc olo pt pt-br sas se se-fi se-no se-se sma smn
      |sms su sv tet tok tr vmw vot"""
  )
