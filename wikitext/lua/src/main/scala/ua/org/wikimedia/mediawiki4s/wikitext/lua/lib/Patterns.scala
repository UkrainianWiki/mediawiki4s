package ua.org.wikimedia.mediawiki4s.wikitext.lua.lib

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Nil, Num, Value}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.*

/** The characters of a text or a pattern: bytes for `string`. */
private[lua] abstract class Characters:
  def length: Int

  /** The number of the character at `index`. */
  def apply(index: Int): Int

  /** What is from `from` until `until`, as a value for `machine`. */
  def part(from: Int, until: Int, machine: Machine): LuaString

  /** Whether `%` and `letter` match `character`: a capital is the opposite of its class, and a
    * letter without a class is itself.
    */
  def isIn(character: Int, letter: Int): Boolean

private[lua] final class ByteCharacters(bytes: Array[Byte]) extends Characters:
  import ByteCharacters.*

  def length: Int = bytes.length
  def apply(index: Int): Int = bytes(index) & ByteMask
  def part(from: Int, until: Int, machine: Machine): LuaString =
    machine.cut(bytes, from, until)
  def isIn(character: Int, letter: Int): Boolean =
    val isCapital = letter >= 'A' && letter <= 'Z'
    val mask = Masks(if isCapital then letter + Case else letter)
    if mask == 0 then letter == character else ((Kinds(character) & mask) != 0) != isCapital

private object ByteCharacters:
  private val ByteMask = 0xff
  private val Bytes = 256
  private val LastAscii = 0x7f
  private val Case = 'a' - 'A'

  /** The classes of `ctype.h`, which knows only ASCII. */
  private val Classes = Vector[(Char, Int => Boolean)](
    'a' -> isLetter,
    'c' -> (byte => byte < ' ' || byte == LastAscii),
    'd' -> isDigit,
    'l' -> (byte => byte >= 'a' && byte <= 'z'),
    'p' -> (byte => byte > ' ' && byte < LastAscii && !isLetter(byte) && !isDigit(byte)),
    's' -> (byte => byte == ' ' || byte >= '\t' && byte <= '\r'),
    'u' -> (byte => byte >= 'A' && byte <= 'Z'),
    'w' -> (byte => isLetter(byte) || isDigit(byte)),
    'x' -> (byte => isDigit(byte) || byte >= 'a' && byte <= 'f' || byte >= 'A' && byte <= 'F'),
    'z' -> (_ == 0)
  )

  private def isLetter(byte: Int): Boolean =
    byte >= 'a' && byte <= 'z' || byte >= 'A' && byte <= 'Z'
  private def isDigit(byte: Int): Boolean = byte >= '0' && byte <= '9'

  /** For each letter the bit of its class. */
  private val Masks: Array[Int] = Array.tabulate(Bytes): letter =>
    val index = Classes.indexWhere((name, _) => name == letter)
    if index < 0 then 0 else 1 << index

  /** For each byte the bits of its classes. */
  private val Kinds: Array[Int] = Array.tabulate(Bytes): byte =>
    Classes.zipWithIndex.collect { case ((_, holds), index) if holds(byte) => 1 << index }.sum

/** The functions of `string` that take a pattern. */
private[lua] object Patterns:
  // The numbers of arguments
  // scalafix:off NoMagicNumber

  private val Special = "^$*+?.([%-"

  /** For C a pattern ends at a zero byte. */
  private def patternOf(text: LuaString, machine: Machine): Array[Byte] =
    machine.meter.steps(text.length / Meter.BytesEach)
    text.untilZero.bytes

  def find(arguments: Arguments): Array[Value] = search(arguments, isFind = true)
  def matched(arguments: Arguments): Array[Value] = search(arguments, isFind = false)

  private def search(arguments: Arguments, isFind: Boolean): Array[Value] =
    val text = arguments.text(1)
    val wanted = arguments.text(2)
    val from =
      (StringLibrary.place(arguments.long(3, 1), text.length) - 1).max(0).min(text.length).toInt
    val pattern = patternOf(wanted, arguments.machine)
    if isFind && (arguments(4).isTrue || !pattern.exists(Special.indexOf(_) >= 0)) then
      plain(text.bytes, wanted.bytes, from, arguments.machine.meter)
    else
      val matcher = Matcher(ByteCharacters(text.bytes), ByteCharacters(pattern), arguments)
      matcher.search(from) match
        case None                         => Array(Nil)
        case Some((start, end)) if isFind =>
          Array(Num(start + 1), Num(end)) ++ matcher.captures
        case Some((start, end)) => matcher.capturesOr(start, end)

  // scalafix:off DisableSyntax.var
  private def plain(text: Array[Byte], wanted: Array[Byte], from: Int, meter: Meter): Array[Value] =
    val last = text.length - wanted.length
    var at = from
    while at <= last && !startsWith(text, wanted, at, meter) do at += 1
    meter.steps((at - from) / Meter.BytesSearched)
    if at > last then Array(Nil) else Array(Num(at + 1), Num(at + wanted.length))

  private def startsWith(text: Array[Byte], wanted: Array[Byte], at: Int, meter: Meter): Boolean =
    var index = 0
    while index < wanted.length && text(at + index) == wanted(index) do index += 1
    if index > Meter.BytesEach then meter.steps(index / Meter.BytesEach)
    index == wanted.length

  /** `gmatch`: a function that gives the next match at each call. */
  def walk(arguments: Arguments): Array[Value] =
    val text = arguments.text(1)
    val pattern = ByteCharacters(patternOf(arguments.text(2), arguments.machine))
    var from = 0
    Array(LuaFunction.holding(arguments.machine, Array(text, arguments(2))): asked =>
      val matcher = Matcher(ByteCharacters(text.bytes), pattern, asked, mayAnchor = false)
      matcher.search(from) match
        case None               => Libraries.None
        case Some((start, end)) =>
          from = if end == start then end + 1 else end
          matcher.capturesOr(start, end))

  /** `gsub`. */
  def replace(arguments: Arguments): Array[Value] =
    val text = arguments.text(1)
    val pattern = patternOf(arguments.text(2), arguments.machine)
    val most = arguments.int(4, text.length + 1)
    val matcher = Matcher(ByteCharacters(text.bytes), ByteCharacters(pattern), arguments)
    val replacement = replacementOf(arguments, matcher)
    val meter = arguments.machine.meter
    val result = Buffer(arguments.machine)
    var (at, count, isDone) = (0, 0, false)
    // What is before was written
    var kept = 0
    while count < most && !isDone do
      val end = matcher.matchAt(at)
      if end >= 0 then
        count += 1
        meter.steps(Meter.StepsOfMatch)
        if at > kept then result.write(text.bytes, kept, at - kept)
        result.write(replacement(at, end))
        kept = end
      if end > at then at = end
      else if at < text.length then at += 1
      else isDone = true
      if matcher.isAnchored then isDone = true
    result.write(text.bytes, kept, text.length - kept)
    Array(result.text, Num(count))
  // scalafix:on DisableSyntax.var

  /** What stands in the place of the match from its first number until its second. */
  private def replacementOf(arguments: Arguments, matcher: Matcher): (Int, Int) => LuaString =
    val machine = arguments.machine
    def orMatch(start: Int, end: Int, value: Value): LuaString =
      if !value.isTrue then matcher.part(start, end)
      else
        machine
          .text(value)
          .getOrElse(arguments.fail(s"invalid replacement value (a ${value.kind})"))
    arguments(3) match
      case _: (LuaString | Num) =>
        val template = arguments.text(3)
        machine.meter.steps(template.length / Meter.BytesEach)
        if template.indexOf('%') < 0 then (_, _) => template
        else (start, end) => filled(template.bytes, start, end, matcher, machine)
      case function: LuaFunction =>
        (start, end) =>
          val values = machine.invoke(function, matcher.capturesOr(start, end))
          orMatch(start, end, machine.first(values))
      case table: LuaTable =>
        (start, end) => orMatch(start, end, machine.index(table, matcher.capture(0, start, end)))
      case _ => arguments.fail(3, "string/function/table expected")

  // scalafix:off DisableSyntax.var
  /** `template` with the captures in the places of `%1`, and the match in that of `%0`. */
  private def filled(
      template: Array[Byte],
      start: Int,
      end: Int,
      matcher: Matcher,
      machine: Machine
  ): LuaString =
    val result = Buffer(machine)
    machine.meter.steps(template.length / Meter.BytesEach)
    var index = 0
    while index < template.length do
      if template(index) != '%' then result.write(template(index))
      else
        index += 1
        val letter = if index < template.length then template(index) else 0
        if letter < '0' || letter > '9' then result.write(letter)
        else
          val value =
            if letter == '0' then matcher.part(start, end)
            else matcher.capture(letter - '1', start, end)
          machine.text(value).foreach(result.write)
      index += 1
    machine.release()
    result.text
  // scalafix:on DisableSyntax.var

/** `match` of `lstrlib.c`: `pattern` in `text`. A failure is told of the function that `arguments`
  * are of.
  */
private[lua] final class Matcher(
    text: Characters,
    pattern: Characters,
    arguments: Arguments,
    mayAnchor: Boolean = true
):
  import Matcher.*

  /** Whether it is to be found only where the search begins. */
  val isAnchored: Boolean = mayAnchor && letter(0) == '^'

  private val first = if isAnchored then 1 else 0
  private val meter = arguments.machine.meter

  private val isBalance = letter(first) == '%' && letter(first + 1) == 'b'

  /** The character that every match begins with, or [[End]] when the first item does not tell one.
    */
  private val opening =
    if isBalance then if letter(first + Balance - 1) == End then End else letter(first + 1 + 1)
    else if Special(letter(first)) || Optional(letter(first + 1)) then End
    else letter(first)

  /** The work of [[matches]] where the text does not go on with `opening`. */
  private val stepsOfMiss = if isBalance then 1 + Balance / 2 else 1

  private val starts = new Array[Int](MostCaptures)
  private val lengths = new Array[Int](MostCaptures)
  // scalafix:off DisableSyntax.var
  private var level = 0
  private var depth = 0

  /** The first match from `from` on, by its ends. */
  def search(from: Int): Option[(Int, Int)] =
    var start = from
    var end = No
    var isDone = start > text.length
    while !isDone do
      start = nextOpening(start)
      end = matchAt(start)
      if end >= 0 || isAnchored || start == text.length then isDone = true else start += 1
    Option.when(end >= 0)((start, end))

  /** The first place from `from` on where a match can begin, or the end of the text. */
  private def nextOpening(from: Int): Int =
    if opening == End || isAnchored then from
    else
      var start = from
      while start < text.length && text(start) != opening do start += 1
      // As much work as trying each place
      meter.steps((start - from).toLong * stepsOfMiss)
      start

  /** The end of a match that begins at `start`, or -1. */
  def matchAt(start: Int): Int =
    level = 0
    matches(start, first)

  // Captures

  def part(start: Int, end: Int): LuaString =
    text.part(start, end, arguments.machine)

  def captures: Array[Value] = captured(level, 0, 0)

  /** The captures, or the whole match when the pattern has none. */
  def capturesOr(start: Int, end: Int): Array[Value] =
    captured(level.max(1), start, end)

  private def captured(count: Int, start: Int, end: Int): Array[Value] =
    val all = new Array[Value](count)
    // Each may be as long as the text
    arguments.machine.hold(all)
    all.indices.foreach(index => all(index) = capture(index, start, end))
    arguments.machine.release()
    all

  def capture(index: Int, start: Int, end: Int): Value =
    if index >= level then
      if index == 0 then part(start, end) else arguments.fail("invalid capture index")
    else
      lengths(index) match
        case Unfinished => arguments.fail("unfinished capture")
        case Position   => Num(starts(index) + 1)
        case length     => part(starts(index), starts(index) + length)

  // Matching

  private def letter(at: Int): Int = if at < pattern.length then pattern(at) else End

  /** The end of what the pattern from `at` on matches from `from` on, or -1. */
  private def matches(from: Int, at: Int): Int =
    depth += 1
    if depth > MostDepth then arguments.fail("recursion depth limit exceeded")
    meter.step()
    var start = from
    var item = at
    var result = Undecided
    while result == Undecided do
      letter(item) match
        case End => result = start
        case '(' =>
          result =
            if letter(item + 1) == ')' then opened(start, item + 1 + 1, Position)
            else opened(start, item + 1, Unfinished)
        case ')'                            => result = closed(start, item + 1)
        case '$' if letter(item + 1) == End => result = if start == text.length then start else No
        case '%' if letter(item + 1) == 'b' =>
          start = balanced(start, item + 1 + 1)
          item += Balance
          if start < 0 then result = No
        case '%' if letter(item + 1) == 'f' =>
          val set = item + 1 + 1
          if letter(set) != '[' then arguments.fail("missing '[' after '%f' in pattern")
          val after = endOfItem(set)
          val before = if start == 0 then End else text(start - 1)
          val next = if start < text.length then text(start) else End
          if isInSet(before, set, after) || !isInSet(next, set, after) then result = No
          item = after
        case '%' if isDigit(letter(item + 1)) =>
          start = again(start, letter(item + 1))
          item += 1 + 1
          if start < 0 then result = No
        case _ =>
          val after = endOfItem(item)
          letter(after) match
            case '?' =>
              if isItem(start, item, after) then
                val end = matches(start + 1, after + 1)
                if end >= 0 then result = end
              item = after + 1
            case '*' => result = most(start, start, item, after)
            case '+' =>
              result =
                if isItem(start, item, after) then most(start + 1, start + 1, item, after) else No
            case '-' => result = fewest(start, item, after)
            case _   =>
              if isItem(start, item, after) then
                start += 1
                item = after
              else result = No
    depth -= 1
    // What was passed without a call for it
    meter.steps((item - at) >> 1)
    result

  /** As many of the item as there are, then fewer until the rest matches too. */
  private def most(start: Int, from: Int, item: Int, after: Int): Int =
    var end = from
    while isItem(end, item, after) do end += 1
    meter.steps(end - from)
    var result = No
    while result < 0 && end >= start do
      result = matches(end, after + 1)
      end -= 1
    result

  private def fewest(from: Int, item: Int, after: Int): Int =
    var start = from
    var result = matches(start, after + 1)
    while result < 0 && isItem(start, item, after) do
      start += 1
      result = matches(start, after + 1)
    result

  private def opened(start: Int, rest: Int, kind: Int): Int =
    if level >= MostCaptures then arguments.fail("too many captures")
    starts(level) = start
    lengths(level) = kind
    level += 1
    val result = matches(start, rest)
    if result < 0 then level -= 1
    result

  private def closed(start: Int, rest: Int): Int =
    val index = lengths.lastIndexOf(Unfinished, level - 1)
    if index < 0 then arguments.fail("invalid pattern capture")
    lengths(index) = start - starts(index)
    val result = matches(start, rest)
    if result < 0 then lengths(index) = Unfinished
    result

  /** After the same text as the capture of the number `digit`. */
  private def again(start: Int, digit: Int): Int =
    val index = digit - '1'
    if index < 0 || index >= level || lengths(index) == Unfinished then
      arguments.fail("invalid capture index")
    val length = lengths(index)
    if length < 0 || text.length - start < length then No
    else
      var same = 0
      while same < length && text(starts(index) + same) == text(start + same) do same += 1
      meter.steps(same / Meter.BytesEach)
      if same == length then start + length else No

  /** After the closing one of `%b()`. */
  private def balanced(start: Int, item: Int): Int =
    val (open, close) = (letter(item), letter(item + 1))
    if open == End || close == End then arguments.fail("unbalanced pattern")
    if start >= text.length || text(start) != open then No
    else
      var at = start + 1
      var count = 1
      while count > 0 && at < text.length do
        val character = text(at)
        if character == close then count -= 1
        else if character == open then count += 1
        at += 1
      meter.steps(at - start)
      if count == 0 then at else No

  /** After the item of the pattern at `from`, without what tells how many of it. */
  private def endOfItem(from: Int): Int = letter(from) match
    case '%' =>
      if letter(from + 1) == End then arguments.fail("malformed pattern (ends with '%')")
      from + 1 + 1
    case '[' =>
      var at = if letter(from + 1) == '^' then from + 1 + 1 else from + 1
      var isFirst = true
      while isFirst || letter(at) != ']' do
        isFirst = false
        if letter(at) == End then arguments.fail("malformed pattern (missing ']')")
        // An escaped `]` does not end the set
        at += (if letter(at) == '%' && letter(at + 1) != End then 1 + 1 else 1)
      meter.steps((at - from) / Meter.BytesEach)
      at + 1
    case _ => from + 1

  private def isItem(at: Int, item: Int, after: Int): Boolean =
    at < text.length && (letter(item) match
      case '.' => true
      case '%' => text.isIn(text(at), letter(item + 1))
      case '[' => isInSet(text(at), item, after)
      case one => one == text(at))

  /** Whether the set `[…]` from `set` until `after` has the character. */
  private def isInSet(character: Int, set: Int, after: Int): Boolean =
    val end = after - 1
    val isNegated = letter(set + 1) == '^'
    var at = if isNegated then set + 1 + 1 else set + 1
    var isFound = false
    while !isFound && at < end do
      if letter(at) == '%' then
        isFound = text.isIn(character, letter(at + 1))
        at += 1 + 1
      else if letter(at + 1) == '-' && at + 1 + 1 < end then
        isFound = letter(at) <= character && character <= letter(at + 1 + 1)
        at += Range
      else
        isFound = letter(at) == character
        at += 1
    meter.steps((at - set) / Meter.BytesEach)
    isFound != isNegated
  // scalafix:on DisableSyntax.var

  private def isDigit(letter: Int): Boolean = letter >= '0' && letter <= '9'

private object Matcher:
  private val MostCaptures = 32
  private val MostDepth = 20_000

  /** No match. */
  private val No = -1
  private val Undecided = -2

  /** The end of the pattern. */
  private val End = 0

  /** Instead of the length of a capture. */
  private val Unfinished = -1
  private val Position = -2

  /** The lengths of `%b()` and `a-z`. */
  private val Balance = 4
  private val Range = 3

  /** Those that are more than themselves where an item begins, or end the pattern. */
  private val Special = Set[Int](End, '(', ')', '$', '%', '[', '.')

  /** After these an item may match nothing. */
  private val Optional = Set[Int]('?', '*', '-')
