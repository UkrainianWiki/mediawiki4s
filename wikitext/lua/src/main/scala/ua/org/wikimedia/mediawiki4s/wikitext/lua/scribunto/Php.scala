package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.LuaString

/** A value as PHP has it, where Scribunto's functions are. A list and an object are the same array.
  */
private[mediawiki4s] enum Php:
  case Null
  case Truth(value: Boolean)
  case Whole(value: Long)
  case Real(value: Double)
  case Text(value: LuaString)
  case Entries(all: Vector[(Php.Key, Php)])

  /** A function of Lua. */
  case Callable

  /** What Lua calls it. */
  def kind: String = this match
    case Null               => "nil"
    case Truth(_)           => "boolean"
    case Whole(_) | Real(_) => "number"
    case Text(_)            => "string"
    case Entries(_)         => "table"
    case Callable           => "function"

private[mediawiki4s] object Php:

  /** What an array has for a key: a text that is written as a whole number is one. */
  type Key = Long | LuaString

  /** A `Long` has no more digits. */
  private val MostDigits = 19

  def keyOf(name: LuaString): Key =
    val digits = name.length - (if name.length > 0 && name.bytes(0) == '-' then 1 else 0)
    if digits == 0 || digits > MostDigits then name
    else
      val raw = name.raw
      val written = raw.takeRight(digits)
      val isWhole = written.forall(char => char >= '0' && char <= '9') &&
        (!written.startsWith("0") || raw == "0")
      if isWhole then raw.toLongOption.getOrElse(name) else name

  /** From here on not every whole number is a `Double`. */
  private val MostExact = 1L << 53

  /** A number of Lua, which has only one kind of them. */
  def number(value: Double): Php =
    if value == math.rint(value) && math.abs(value) < MostExact then Whole(value.toLong)
    else Real(value)
