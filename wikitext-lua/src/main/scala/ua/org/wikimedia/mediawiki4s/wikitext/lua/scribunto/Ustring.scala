package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import java.lang.StringBuilder as JStringBuilder
import java.text.Normalizer
import java.util.{LinkedHashMap, Locale, Map as JavaMap}

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.expand.PhpNumber
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{Bool, LuaString, Nil, Num, Value}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.*

import Ustring.*

/** The functions of `mw.ustring`, which know characters and not only bytes (`UstringLibrary.php`).
  */
private[lua] final class Ustring(exchange: Exchange):
  // The numbers of arguments
  // scalafix:off NoMagicNumber

  import exchange.{callBack, fail, failType, machine, text}

  private val meter = machine.meter

  def functions: Vector[(String, Arguments => Array[Value])] = Vector(
    "isutf8" -> (call => Array(Bool(Utf8.isValid(string("isutf8", call))))),
    "byteoffset" -> byteOffset,
    "codepoint" -> (call => codePoints(call).map(code => Num(code): Value)),
    "gcodepoint_init" -> (call => Array(tableOf(codePoints(call).map(code => Num(code))))),
    "toNFC" -> normal("toNFC", Normalizer.Form.NFC),
    "toNFD" -> normal("toNFD", Normalizer.Form.NFD),
    "toNFKC" -> normal("toNFKC", Normalizer.Form.NFKC),
    "toNFKD" -> normal("toNFKD", Normalizer.Form.NFKD),
    "char" -> char,
    "len" -> length,
    "sub" -> sub,
    "upper" -> changed("uc", _.toUpperCase(Locale.ROOT)),
    "lower" -> changed("lc", _.toLowerCase(Locale.ROOT)),
    "find" -> find,
    "match" -> matched,
    "gmatch_init" -> beginMatches,
    "gmatch_callback" -> nextMatch,
    "gsub" -> replace
  )

  def options: LuaTable = exchange.table(
    "stringLengthLimit" -> Num(MostBytes),
    "patternLengthLimit" -> Num(MostOfPattern)
  )

  // Arguments

  /** The text of the function `name`, UTF-8 or not. */
  private def string(name: String, call: Arguments): LuaString = call(1) match
    case number: Num     => text(Exchange.written(number.value))
    case text: LuaString =>
      if text.length > MostBytes then tooLong(name)
      looking(text)
      text
    case other => failType(name, 1, "string", other)

  /** Counts the work of reading the characters of `text`. */
  private def looking(text: LuaString): Unit = meter.steps(text.length / Meter.BytesEach)

  private def tooLong(name: String): Nothing =
    fail(name, 1, s"string is longer than $MostBytes bytes")

  // scalafix:off DisableSyntax.var
  /** The text that was asked for last, since a module mostly goes through one. */
  private var last: Option[CharacterText] = None
  // scalafix:on DisableSyntax.var

  private def characters(name: String, call: Arguments): CharacterText =
    val value = call(1)
    last.filter(_.text eq value) match
      case Some(known) => known
      case None        =>
        value match
          case text: LuaString =>
            looking(text)
            if !Utf8.isValid(text) then fail(name, 1, "string is not UTF-8")
          case _ => ()
        val found = CharacterText(string(name, call), meter)
        last = Some(found)
        found

  /** What is kept here for later calls. */
  def addTo(live: Live): Unit =
    last.foreach(known => live.add(known.text))
    patterns.keySet.forEach: (written, _) =>
      live.add(written)
      live.add(written.length * BytesOfPattern)

  private def number(name: String, call: Arguments, number: Int, otherwise: Double): Double =
    exchange.number(name, call, number).getOrElse(otherwise)

  /** `value` counted from the end when it is below 0. */
  private def fromEnd(value: Double, length: Int): Double =
    if value < 0 then length + value + 1 else value

  /** The characters from `from` until `until`. */
  private def cut(text: CharacterText, from: Int, until: Int): LuaString =
    val start = text.placeAt(from)
    machine.cut(text.bytes, start, text.placeAt(until))

  private def tableOf(values: Array[? <: Value]): LuaTable =
    val table = LuaTable(meter, values.length, 0)
    values.iterator.zipWithIndex.foreach((value, index) => table.set(index + 1, value))
    table

  // Characters

  private def byteOffset(call: Arguments): Array[Value] =
    val text = characters("byteoffset", call)
    val count = number("byteoffset", call, 2, 1)
    val from = fromEnd(number("byteoffset", call, 3, 1), text.bytes.length)
    // Not a number is no place
    if !(from >= 1 && from <= text.bytes.length) then Array(Nil)
    else
      val place = (from - 1).toInt
      @tailrec def startOf(at: Int): Int =
        if CharacterText.isTail(text.bytes(at)) then startOf(at - 1) else at
      val start = startOf(place)
      val wanted = text.countAt(start) + (if count > 0 && start == place then count - 1 else count)
      if wanted < 0 || wanted >= text.length then Array(Nil)
      else Array(Num(text.placeAt(wanted.toInt) + 1))

  private def codePoints(call: Arguments): Array[Int] =
    val text = characters("codepoint", call)
    val first = number("codepoint", call, 2, 1)
    val from = fromEnd(first, text.length)
    val until = fromEnd(number("codepoint", call, 3, first), text.length)
    if until < from then Array.empty
    else
      val most = text.length + 1.0
      val start = from.min(most).max(1)
      val count = (until.min(most).max(1) - start + 1).toInt
      val begin = (start - 1).toInt
      val end = (begin + count).min(text.length)
      meter.steps(end - begin)
      codesOf(text.bytes, text.placeAt(begin), text.placeAt(end))

  private def codesOf(bytes: Array[Byte], from: Int, until: Int): Array[Int] =
    Iterator
      .iterate(from)(at => at + CharacterText.lengthAt(bytes, at))
      .takeWhile(_ < until)
      .map(CharacterText.codeAt(bytes, _))
      .toArray

  private def normal(name: String, form: Normalizer.Form)(call: Arguments): Array[Value] =
    val value = string(name, call)
    changing(value)
    Array(Utf8.valid(value).fold(Nil)(valid => text(Normalizer.normalize(valid, form))))

  /** `mw.ustring.upper` and `lower` are the functions `uc` and `lc` of the wiki's language. */
  private def changed(name: String, change: String => String)(call: Arguments): Array[Value] =
    val source = exchange.string(name, call, 1)
    changing(source)
    Array(text(change(Utf8.questioned(source))))

  /** Counts the work of making other characters of those of `text`. */
  private def changing(text: LuaString): Unit = meter.steps(text.length.toLong)

  private def char(call: Arguments): Array[Value] =
    if call.length > MostBytes then fail("too many arguments to 'char'")
    val made = JStringBuilder()
    call.values.indices.foreach: index =>
      val code = codeOf(call, index + 1)
      if code < 0 || code > Character.MAX_CODE_POINT then
        fail("char", index + 1, "value out of range")
      made.appendCodePoint(if isSurrogate(code.toInt) then '?' else code.toInt)
    val result = text(made.toString)
    if result.length > MostBytes then fail("result to long for 'char'")
    Array(result)

  private def isSurrogate(code: Int): Boolean =
    code >= Character.MIN_SURROGATE && code <= Character.MAX_SURROGATE

  private def codeOf(call: Arguments, number: Int): Long =
    val value = call(number) match
      case number: Num                                       => number.value
      case text: LuaString if PhpNumber.isNumeric(text.utf8) => PhpNumber.number(text.utf8)
      case other => failType("char", number, "number", other)
    if value.isInfinite then 0 else math.floor(value).toLong

  private def length(call: Arguments): Array[Value] =
    val isKnown = last.exists(_.text eq call(1))
    if isKnown || Utf8.isValid(string("len", call)) then Array(Num(characters("len", call).length))
    else Array(Nil)

  private def sub(call: Arguments): Array[Value] =
    val text = characters("sub", call)
    val from = fromEnd(number("sub", call, 2, 1), text.length)
    val until = fromEnd(number("sub", call, 3, -1), text.length)
    if until < from then Array(LuaString.Empty)
    else
      val most = text.length + 1
      val start = from.min(most).toInt.max(1)
      val end = until.min(most).toInt.max(1).min(text.length)
      Array(cut(text, start - 1, end.max(start - 1)))

  // Patterns

  private val patterns = new LinkedHashMap[(LuaString, Boolean), UstringPattern]:
    override def removeEldestEntry(
        eldest: JavaMap.Entry[(LuaString, Boolean), UstringPattern]
    ): Boolean = size > MostPatterns

  private def pattern(name: String, value: Value, hasStart: Boolean = true): UstringPattern =
    val written = patternText(name, value)
    Option(patterns.get((written, hasStart))).getOrElse:
      val read = Utf8
        .valid(written)
        .getOrElse(fail(name, 2, "string is not UTF-8"))
      if written.length > MostOfPattern then
        fail(name, 2, s"pattern is longer than $MostOfPattern bytes")
      meter.steps(written.length.toLong * Meter.StepsOfReading)
      val made =
        try UstringPattern.read(read, hasStart)
        catch case malformed: UstringPattern.Malformed => fail(malformed.getMessage)
      patterns.put((written, hasStart), made)
      made

  private def patternText(name: String, value: Value): LuaString = value match
    case number: Num     => text(Exchange.written(number.value))
    case text: LuaString =>
      looking(text)
      text
    case other => failType(name, 2, "string", other)

  /** The captures of a match, or the whole of it when `orWhole` and there are none. */
  private def captures(
      pattern: UstringPattern,
      text: CharacterText,
      found: UstringMatcher,
      orWhole: Boolean
  ): Array[Value] =
    if pattern.isPlace.isEmpty then
      if orWhole then Array(machine.cut(text.bytes, found.start, found.end)) else Array.empty
    else
      val all = new Array[Value](pattern.isPlace.size)
      // Each may be as long as the text
      machine.hold(all)
      pattern.isPlace.iterator.zipWithIndex.foreach: (isPlace, index) =>
        val start = found.captureStart(index)
        all(index) =
          if isPlace then Num(text.countAt(start) + 1)
          else machine.cut(text.bytes, start, found.captureEnd(index))
      machine.release()
      all

  /** How many characters to leave out for the argument `init`. */
  private def leftOut(name: String, call: Arguments, text: CharacterText): Double =
    val init = fromEnd(number(name, call, 3, 1), text.length)
    init.min(text.length + 1.0).max(1) - 1

  private def find(call: Arguments): Array[Value] =
    val text = characters("find", call)
    val before = leftOut("find", call, text)
    val isPlain = call(4) match
      case Nil         => false
      case truth: Bool => truth eq Bool.True
      case other       => failType("find", 4, "boolean", other)
    if isPlain then plain(text, call(2), before)
    else
      val wanted = pattern("find", call(2))
      search(text, wanted, before) match
        case None        => Array(Nil)
        case Some(found) =>
          val start = text.countAt(found.start)
          val end = text.countAt(found.end)
          Array[Value](Num(start + 1), Num(end)) ++ captures(wanted, text, found, orWhole = false)

  private def search(
      text: CharacterText,
      pattern: UstringPattern,
      before: Double
  ): Option[UstringMatcher] =
    val from = text.placeAt(before.toInt)
    val matcher = UstringMatcher(pattern, text.bytes, from, meter)
    Option.when(matcher.search(from))(matcher)

  private def plain(text: CharacterText, wanted: Value, before: Double): Array[Value] =
    val written = patternText("find", wanted)
    if !Utf8.isValid(written) then fail("find", 2, "string is not UTF-8")
    if written.length > MostOfPattern then
      fail("find", 2, s"pattern is longer than $MostOfPattern bytes")
    if written.length == 0 then Array(Num(before + 1), Num(before))
    else
      val place = indexOf(text.bytes, written.bytes, text.placeAt(before.toInt))
      if place < 0 then Array(Nil)
      else
        val start = text.countAt(place)
        Array(Num(start + 1), Num(text.countAt(place + written.length)))

  /** Where `wanted` is first in `bytes` from `from` on, or -1. */
  private def indexOf(bytes: Array[Byte], wanted: Array[Byte], from: Int): Int =
    @tailrec def alike(place: Int, index: Int): Int =
      if index == wanted.length || bytes(place + index) != wanted(index) then index
      else alike(place, index + 1)
    def isAt(place: Int): Boolean =
      val count = alike(place, 0)
      if count > Meter.BytesEach then meter.steps(count / Meter.BytesEach)
      count == wanted.length
    @tailrec def next(place: Int): Int =
      if place + wanted.length > bytes.length then -1
      else if isAt(place) then place
      else next(place + 1)
    val found = next(from)
    meter.steps((if found < 0 then bytes.length - from else found - from) / Meter.BytesSearched)
    found

  private def matched(call: Arguments): Array[Value] =
    val text = characters("match", call)
    val before = leftOut("match", call, text)
    val wanted = pattern("match", call(2))
    search(text, wanted, before)
      .fold(Array[Value](Nil))(found => captures(wanted, text, found, orWhole = true))

  // One match after another

  private def beginMatches(call: Arguments): Array[Value] =
    characters("gmatch", call): Unit
    pattern("gmatch", call(2), hasStart = false): Unit
    Array(call(2), Nil)

  /** The next match after a place in bytes, as `mw.ustring.lua` asks for it: the new place and the
    * captures.
    */
  private def nextMatch(call: Arguments): Array[Value] =
    val text = characters("gmatch", call)
    val wanted = pattern("gmatch", call(2), hasStart = false)
    val place = call.int(4)
    val found = UstringMatcher(wanted, text.bytes, 0, meter)
    val size = text.bytes.length
    // After an empty match the place may be within a character, where nothing is found
    val isPlace = place == size || place < size && !CharacterText.isTail(text.bytes(place))
    if !isPlace || !found.search(place) then Array(Num(place), LuaTable(meter, 0, 0))
    else
      val next =
        if found.end > found.start then found.end
        else if place >= size then found.start + 1
        else found.start + CharacterText.lengthAt(text.bytes, place)
      Array(Num(next), tableOf(captures(wanted, text, found, orWhole = true)))

  // Replacing

  private def replace(call: Arguments): Array[Value] =
    val text = characters("gsub", call)
    val most = exchange.number("gsub", call, 4)
    if most.exists(_ < 1) then Array(text.text, Num(0))
    else
      val wanted = pattern("gsub", call(2))
      val replacement = replacementOf(call(3), wanted, text)
      replaced(text, wanted, most.fold(Int.MaxValue)(_.toInt), replacement)

  /** Each match is replaced as `preg_replace_callback` does: after an empty one comes one at the
    * same place that is not empty, or else the next character.
    */
  // scalafix:off DisableSyntax.var
  private def replaced(
      text: CharacterText,
      pattern: UstringPattern,
      most: Int,
      replacement: UstringMatcher => LuaString
  ): Array[Value] =
    val bytes = text.bytes
    val matcher = UstringMatcher(pattern, bytes, 0, meter)
    val out = Buffer(machine)
    var count = 0
    var written = 0
    var at = 0
    var isAfterEmpty = false
    var goesOn = true
    while goesOn && count < most do
      val isFound = if isAfterEmpty then matcher.matches(at, isMore = true) else matcher.search(at)
      if isFound then
        val end = matcher.end
        isAfterEmpty = end == matcher.start
        out.write(bytes, written, matcher.start - written)
        out.write(replacement(matcher))
        count += 1
        written = end
        at = end
      else if isAfterEmpty && at < bytes.length then
        at += CharacterText.lengthAt(bytes, at)
        isAfterEmpty = false
      else goesOn = false
    if count == 0 then Array(text.text, Num(0))
    else
      out.write(bytes, written, bytes.length - written)
      Array(out.text, Num(count))
  // scalafix:on DisableSyntax.var

  private def replacementOf(
      value: Value,
      pattern: UstringPattern,
      text: CharacterText
  ): UstringMatcher => LuaString =
    def whole(found: UstringMatcher) = machine.cut(text.bytes, found.start, found.end)
    def first(found: UstringMatcher) = captures(pattern, text, found, orWhole = true)
    value match
      case number: Num         => filled(exchange.text(Exchange.written(number.value)), text, first)
      case template: LuaString => filled(template, text, first)
      case table: LuaTable     =>
        val values = exchange.toPhp(table) match
          case Php.Entries(all) => all.toMap
          case _                => Map.empty
        found =>
          values.get(keyOf(first(found)(0))) match
            case None | Some(Php.Null) => whole(found)
            case Some(value)           => replacing(value)
      case function: LuaFunction =>
        found =>
          callBack(function, first(found)).headOption match
            case None | Some(Nil) => whole(found)
            case Some(value)      => replacing(shallow(value))
      case other => failType("gsub", 3, "function or table or string", other)

  private def keyOf(value: Value): Php.Key = value match
    case text: LuaString => Php.keyOf(text)
    case number: Num     => number.value.toLong
    case other           => LuaString.of(other.kind)

  /** A table is refused whatever is in it. */
  private def shallow(value: Value): Php = value match
    case _: LuaTable => Php.Entries(Vector.empty)
    case other       => exchange.toPhp(other)

  private def replacing(value: Php): LuaString = value match
    case Php.Text(text)   => text
    case Php.Whole(value) => text(value.toString)
    case Php.Real(value)  => text(PhpNumber.text(value))
    case other            => fail(s"invalid replacement value (a ${other.kind})")

  /** `template` with the captures for `%1` and so on. */
  private def filled(
      template: LuaString,
      text: CharacterText,
      captures: UstringMatcher => Array[Value]
  )(found: UstringMatcher): LuaString =
    if template.indexOf('%') < 0 then template
    else
      val all = captures(found)
      machine.hold(all)
      val out = Buffer(machine)
      @tailrec def from(at: Int): Unit =
        if at < template.length then
          val byte = template.bytes(at)
          val sign = if byte == '%' && at + 1 < template.length then template.bytes(at + 1) else 0
          if sign == '%' then out.write('%')
          else if sign == '0' then out.write(text.bytes, found.start, found.end - found.start)
          else if sign > '0' && sign <= '9' then
            all.lift(sign - '1') match
              case Some(value) => out.write(written(value))
              case None        =>
                fail(s"invalid capture index %${sign - '0'} in replacement string")
          else out.write(byte)
          val isSign = sign == '%' || sign >= '0' && sign <= '9'
          from(if isSign then at + 2 else at + 1)
      from(0)
      val result = out.text
      machine.release()
      machine.release()
      result

  private def written(value: Value): LuaString = value match
    case number: Num     => text(Exchange.written(number.value))
    case text: LuaString => text
    case other           => LuaString.of(other.kind)

private object Ustring:

  /** The size of the longest page (`$wgMaxArticleSize`). */
  private val MostBytes = 2_097_152
  private val MostOfPattern = 10_000

  /** About what a pattern that was read takes, for each byte of its text. */
  private val BytesOfPattern = 32L
  private val MostPatterns = 100
