package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import java.util.Locale

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ScriptPage, TimeFault, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LanguageNaming
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, LuaTable, Meter}

import LanguageFunctions.*

/** What `mw.language` asks of the host (`LanguageLibrary.php`). Numbers, words and dates are
  * written in the languages of the expansion only; names and codes are known of all.
  */
private[lua] final class LanguageFunctions(
    page: ScriptPage,
    exchange: Exchange,
    naming: LanguageNaming
):

  import exchange.{fail, failType, machine, text}

  private val asked = mutable.Set(page.site.general.lang)

  def functions: Vector[(String, Arguments => Array[Value])] = Vector(
    "getContLangCode" -> (_ => Array(text(page.site.general.lang))),
    "isSupportedLanguage" -> ofCode("isSupportedLanguage")(code =>
      Bool(LanguageTable.of(code).exists(_.hasTexts))
    ),
    "isKnownLanguageTag" -> ofCode("isKnownLanguageTag")(code => Bool(isKnown(code))),
    "isValidCode" -> ofCode("isValidCode")(code => Bool(LanguageTable.isValid(code))),
    "isValidBuiltInCode" -> ofCode("isValidBuiltInCode")(code =>
      Bool(LanguageTable.isBuiltIn(code))
    ),
    "fetchLanguageName" -> languageName,
    "fetchLanguageNames" -> languageNames,
    "getFallbacksFor" -> fallbacks,
    "toBcp47Code" -> ofCode("toBcp47Code")(code => text(LanguageTable.standard(code))),
    "isRTL" -> method("isRTL")((code, _) => Bool(isRtl(code))),
    "lcfirst" -> ofText("lcfirst")(page.uncapitalised),
    "ucfirst" -> ofText("ucfirst")(page.capitalised),
    "lc" -> changed("lc")(_.toLowerCase(Locale.ROOT)),
    "uc" -> changed("uc")(_.toUpperCase(Locale.ROOT)),
    "caseFold" -> changed("caseFold")(_.toUpperCase(Locale.ROOT)),
    "formatNum" -> method("formatNum")(number),
    "formatDate" -> method("formatDate")(date),
    "formatDuration" -> notHere("mw.language:formatDuration"),
    "getDurationIntervals" -> method("getDurationIntervals")((_, call) => intervals(call)),
    "parseFormattedNumber" -> method("parseFormattedNumber")(numberIn),
    "convertPlural" -> method("convertPlural")(plural),
    "convertGrammar" -> method("convertGrammar"): (code, call) =>
      val word = string("convertGrammar", call, 1)
      val name = string("convertGrammar", call, Second)
      text(page.language(code).inCase(word, name))
    ,
    "gender" -> method("gender")((_, call) => text(gender(call)))
  )

  def options: LuaTable = exchange.table(
    "constants" -> exchange.table(
      "FALLBACK_MESSAGES" -> Num(ForMessages),
      "FALLBACK_STRICT" -> Num(Strict)
    )
  )

  private def notHere(name: String)(call: Arguments): Array[Value] =
    throw Unsupported(Kind.NoLuaFunction(name))

  private def read(text: LuaString): String =
    exchange.parsing(text)
    Utf8.repaired(text)

  private def string(name: String, call: Arguments, number: Int): String =
    read(exchange.string(name, call, number))

  private def optional(name: String, call: Arguments, number: Int): Option[String] =
    Option.when(call(number) ne Nil)(string(name, call, number))

  // Codes and names

  private def ofCode(name: String)(answer: String => Value)(call: Arguments): Array[Value] =
    Array(answer(string(name, call, 1)))

  private def isKnown(code: String): Boolean =
    LanguageTable.isBuiltIn(code) &&
      LanguageTable.of(LanguageTable.codeOf(code)).orElse(LanguageTable.of(code)).exists(_.isKnown)

  private def isRtl(code: String): Boolean = LanguageTable.of(code).exists(_.isRtl)

  private def languageName(call: Arguments): Array[Value] =
    val code = string("fetchLanguageName", call, 1)
    val name = optional("fetchLanguageName", call, Second) match
      case None           => naming.own(code)
      case Some(language) => naming.in(code, language)
    machine.meter.steps(Meter.StepsOfWords)
    Array(text(name.getOrElse("")))

  private def languageNames(call: Arguments): Array[Value] =
    val language = optional("fetchLanguageNames", call, 1)
    def isOf(code: String)(is: LanguageTable.Entry => Boolean) = LanguageTable.of(code).exists(is)
    val isAsked: String => Boolean =
      optional("fetchLanguageNames", call, Second) match
        case Some("all")    => _ => true
        case Some("mwfile") => isOf(_)(entry => entry.isOwn && entry.hasTexts)
        case _              => isOf(_)(_.isOwn)
    machine.meter.steps(LanguageTable.all.size.toLong * Meter.StepsOfTable)
    val found = naming.all(language).filter((code, _) => isAsked(code))
    val made = LuaTable(machine.meter, 0, found.size)
    machine.hold(made)
    found.foreach((code, name) => exchange.set(made, code, text(name)))
    machine.release()
    Array(made)

  private def fallbacks(call: Arguments): Array[Value] =
    val code = string("getFallbacksFor", call, 1)
    val isStrict = call(Second) match
      case Nil                                        => false
      case number: Num if number.value == ForMessages => false
      case number: Num if number.value == Strict      => true
      case other                                      =>
        failType(
          "getFallbacksFor",
          Second,
          "one of mw.language.FALLBACK_MESSAGES or mw.language.FALLBACK_STRICT",
          other
        )
    val codes = LanguageTable.fallbacks(code, isStrict)
    Array(
      exchange.toLua(
        Php.Entries(codes.zipWithIndex.map((code, n) => (n + 1L) -> Php.Text(LuaString.of(code))))
      )
    )

  // What a language object does

  /** A function whose first argument is the code of the language; `body` has the others. */
  private def method(name: String)(
      body: (String, Arguments) => Value
  )(call: Arguments): Array[Value] =
    val code = call(1) match
      case code: LuaString => read(code)
      case _               => fail(s"invalid code property of language object when calling $name")
    if !asked(code) then
      if asked.size > MostLanguages then fail("too many language codes requested")
      if !LanguageTable.isValid(code) then fail(s"language code '$code' is invalid")
      asked += code
    Array(body(LanguageTable.of(code).flatMap(_.now).getOrElse(code), call.after(1)))

  private def ofText(name: String)(
      change: (String, String) => String
  ): Arguments => Array[Value] =
    method(name)((code, call) => text(change(string(name, call, 1), code)))

  /** All of a text, in which bytes that are no UTF-8 become `?`. */
  private def changed(name: String)(change: String => String): Arguments => Array[Value] =
    method(name): (_, call) =>
      val source = exchange.string(name, call, 1)
      machine.meter.steps(source.length.toLong)
      text(change(Utf8.questioned(source)))

  private def number(code: String, call: Arguments): Value =
    val number = exchange
      .number("formatNum", call, 1)
      .getOrElse(failType("formatNum", 1, "number", call(1)))
    if number.isInfinite then fail("formatNum", 1, "infinite")
    if number.isNaN then fail("formatNum", 1, "NaN")
    val isGrouped = call(Second) match
      case Nil             => true
      case table: LuaTable =>
        exchange.toPhp(table) match
          case Php.Entries(all) =>
            !all.exists((key, value) => Exchange.keyText(key) == "noCommafy" && !isEmpty(value))
          case _ => true
      case other => failType("formatNum", Second, "table", other)
    machine.meter.steps(Meter.StepsOfWords)
    text(page.language(code).number(Exchange.written(number), isGrouped))

  /** What PHP takes for nothing. */
  private def isEmpty(value: Php): Boolean = value match
    case Php.Null | Php.Truth(false) | Php.Whole(0) => true
    case Php.Real(number)                           => number == 0
    case Php.Text(text)                             => text.length == 0 || text.raw == "0"
    case Php.Entries(all)                           => all.isEmpty
    case _                                          => false

  private def numberIn(code: String, call: Arguments): Value =
    machine.meter.steps(Meter.StepsOfWords)
    call(1) match
      case number: Num     => text(page.language(code).read(Exchange.written(number.value)))
      case text: LuaString => exchange.text(page.language(code).read(read(text)))
      case _               => Nil

  private def plural(code: String, call: Arguments): Value =
    val number = exchange
      .number("convertPlural", call, 1)
      .getOrElse(failType("convertPlural", 1, "number", call(1)))
    machine.meter.steps(Meter.StepsOfWords)
    val isWhole = Php.number(number) match
      case Php.Whole(_) => true
      case _            => false
    text(page.language(code).plural(Exchange.written(number), isWhole, forms(call)))

  /** How many of each unit of time a number of seconds has. */
  private def intervals(call: Arguments): Value =
    val seconds = exchange
      .number("getDurationIntervals", call, 1)
      .getOrElse(failType("getDurationIntervals", 1, "number", call(1)))
    val chosen = call(Second) match
      case Nil             => Set.empty
      case table: LuaTable =>
        exchange.toPhp(table) match
          case Php.Entries(all) => all.map((_, value) => read(Uri.written(value))).toSet
          case _                => Set.empty
      case other => failType("getDurationIntervals", Second, "table", other)
    val isAsked: String => Boolean = if chosen.isEmpty then _ != NoUsualUnit else chosen
    val units = Units.filter((name, _) => isAsked(name))
    val (_, found) = units.foldLeft((seconds, Vector.empty[(String, Double)])):
      case ((left, found), (name, length)) =>
        val many = (left / length).toLong
        val isLast = units.lastOption.exists((last, _) => last == name)
        if many > 0 || isLast && found.isEmpty then
          (left - many * length, found :+ (name -> many.toDouble))
        else (left, found)
    exchange.table(found.map((name, many) => name -> Num(many))*)

  /** The forms of a word: the arguments from the second on, or the entries of a table there. */
  private def forms(call: Arguments): Vector[String] =
    val all = call(Second) match
      case table: LuaTable =>
        exchange.toPhp(table) match
          case Php.Entries(all) => all.map((_, value) => value)
          case _                => Vector.empty
      case _ => call.values.toVector.drop(1).map(exchange.toPhp)
    all.map(value => read(Uri.written(value)))

  private def gender(call: Arguments): String =
    val name = string("gender", call, 1).trim
    val all = forms(call)
    name match
      case "male"   => all.headOption.getOrElse("")
      case "female" => all.lift(1).orElse(all.headOption).getOrElse("")
      case _        => page.formOf(name, all)

  private def date(code: String, call: Arguments): Value =
    val format = string("formatDate", call, 1)
    val date = optional("formatDate", call, Second).getOrElse("")
    val isLocal = call(Third) match
      case Nil         => false
      case truth: Bool => truth eq Bool.True
      case other       => failType("formatDate", Third, "boolean", other)
    machine.meter.steps(Meter.StepsOfWords)
    page.language(code).time(format, date, isLocal) match
      case Right(written)           => text(written)
      case Left(TimeFault.TooSmall) => fail("mw.language:formatDate() only supports years from 0")
      case Left(TimeFault.TooBig) => fail("mw.language:formatDate() only supports years up to 9999")
      case Left(TimeFault.NoTime) =>
        val asked = if Year.matches(date) then s"00:00 $date" else date
        fail(s"bad argument #2 to 'formatDate': invalid timestamp '$asked'")

private[lua] object LanguageFunctions:

  /** The numbers of arguments, without the language. */
  private val Second = 2
  private val Third = 3

  /** The ways to choose [[LanguageTable.fallbacks]]. */
  private val ForMessages = 0
  private val Strict = 1

  /** The units of time and their seconds (`Language::DURATION_INTERVALS`): a year is one of average
    * length, and a month its twelfth part, which is told of only where it is asked for.
    */
  private val Units: Vector[(String, Double)] =
    val day = 86400.0
    val year = 31556952.0
    Vector(
      "millennia" -> 1000 * year,
      "centuries" -> 100 * year,
      "decades" -> 10 * year,
      "years" -> year,
      "months" -> year / 12,
      "days" -> day,
      "hours" -> 3600.0,
      "minutes" -> 60.0,
      "seconds" -> 1.0
    )
  private val NoUsualUnit = "months"

  /** How many languages a page may ask for (`maxLangCacheSize`). */
  private val MostLanguages = 30

  private val Year = "[0-9]{4}".r
