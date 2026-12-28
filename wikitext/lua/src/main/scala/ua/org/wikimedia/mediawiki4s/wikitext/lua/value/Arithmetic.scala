package ua.org.wikimedia.mediawiki4s.wikitext.lua.value

import java.util.Arrays

/** A calculation with two numbers; `event` is the metamethod for other values. */
private[lua] enum Operator(val event: LuaString):
  case Add extends Operator(LuaString.of("__add"))
  case Subtract extends Operator(LuaString.of("__sub"))
  case Multiply extends Operator(LuaString.of("__mul"))
  case Divide extends Operator(LuaString.of("__div"))
  case Remainder extends Operator(LuaString.of("__mod"))
  case Power extends Operator(LuaString.of("__pow"))

  def apply(left: Double, right: Double): Double = this match
    case Add       => Arithmetic.checked(left + right, left, right)
    case Subtract  => Arithmetic.checked(left - right, left, right)
    case Multiply  => Arithmetic.checked(left * right, left, right)
    case Divide    => Arithmetic.checked(left / right, left, right)
    case Remainder => Arithmetic.remainder(left, right)
    case Power     => Arithmetic.power(left, right)

private[lua] object Arithmetic:

  /** `result`, with the sign that the computers of a wiki give a NaN: that of the first NaN of the
    * calculation, or a minus where there was none.
    */
  def checked(result: Double, left: Double, right: Double): Double =
    if !result.isNaN then result
    else if left.isNaN then left
    else if right.isNaN then right
    else Num.NegativeNaN

  def remainder(left: Double, right: Double): Double =
    checked(left - Math.floor(left / right) * right, left, right)

  /** Unlike Java's, C's power of 1 is always 1, and so is that of -1 to an infinity. */
  def power(left: Double, right: Double): Double =
    if left == 1 || left == -1 && right.isInfinite then 1
    else checked(Math.pow(left, right), left, right)

  /** What `(int)` of C makes of a number, by way of 64 bits. */
  def toInt(number: Double): Int =
    val whole = number.toLong
    if number.isNaN || whole == Long.MaxValue then 0 else whole.toInt

  /** What `(long)` of C makes of a number: too large ones and a NaN are the least. */
  def toLong(number: Double): Long =
    val whole = number.toLong
    if number.isNaN || whole == Long.MaxValue then Long.MinValue else whole

  /** `value` as a calculation takes it: a text may be a number too. */
  def number(value: Value): Option[Double] = value match
    case number: Num     => Some(number.value)
    case text: LuaString => NumberText.read(text)
    case _               => None

  /** `value` as `..` takes it. */
  def text(value: Value): Option[LuaString] = value match
    case text: LuaString => Some(text)
    case number: Num     => Some(LuaString.of(NumberText.written(number.value)))
    case _               => None

  /** Whether they are equal without a metamethod. */
  def isSame(one: Value, other: Value): Boolean = one match
    case number: Num =>
      other match
        case same: Num => same.value == number.value
        case _         => false
    case text: LuaString => text == other
    case _               => one eq other

  /** By their bytes. */
  def compare(one: LuaString, other: LuaString): Int =
    Arrays.compareUnsigned(one.bytes, other.bytes)
