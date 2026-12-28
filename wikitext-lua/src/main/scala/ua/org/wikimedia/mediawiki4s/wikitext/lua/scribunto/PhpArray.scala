package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Num, Value}

/** Between the arrays of PHP, whose keys are whole numbers or texts, and the tables of Lua
  * (`data_conversion.c` of LuaSandbox).
  */
private[lua] object PhpArray:

  type Key = Long | String

  /** `name` as an array has it for a key: a number when it is written as one. */
  def key(name: String): Key =
    val digits = name.stripPrefix("-")
    val isWritten = digits.nonEmpty && digits.length <= MostDigits &&
      digits.forall(char => char >= '0' && char <= '9') &&
      (if digits.startsWith("0") then name == "0" else true)
    if isWritten then name.toLongOption.getOrElse(name) else name

  /** A `Long` has no more digits. */
  private val MostDigits = 19

  def valueOf(key: Key): Value = key match
    case number: Long => Num(number.toDouble)
    case name: String => LuaString.of(name)
