package ua.org.wikimedia.mediawiki4s.wikitext.lua

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.*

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

  /** The entries of `table`, whose keys are numbers or texts and whose values are texts, in Lua's
    * order. When one of them is not UTF-8, all are cleaned. Of a key that two of them have for PHP,
    * `twice` is told.
    */
  def entries(table: LuaTable, twice: String => Nothing): Vector[(Key, String)] =
    @tailrec def from(place: Int, found: Vector[(Value, LuaString)]): Vector[(Value, LuaString)] =
      if place < 0 then found
      else
        val next = table.valueAt(place) match
          case text: LuaString => found :+ (table.keyAt(place) -> text)
          case _               => found
        from(table.after(place), next)
    val all = from(table.after(-1), Vector.empty)
    val areValid = all.forall: (key, value) =>
      Utf8.valid(value).isDefined && (key match
        case name: LuaString => Utf8.valid(name).isDefined
        case _               => true)
    val read = if areValid then Utf8.repaired else Utf8.cleaned
    val found = all.map((key, value) => keyOf(key, read) -> read(value))
    val keys = found.map((key, _) => key)
    keys.diff(keys.distinct).headOption.foreach(key => twice(key.toString))
    found

  private def keyOf(value: Value, read: LuaString => String): Key = value match
    case number: Num if number.value == number.value.toLong.toDouble => number.value.toLong
    case number: Num     => NumberText.written(number.value)
    case text: LuaString => key(read(text))
    case other           => other.kind
