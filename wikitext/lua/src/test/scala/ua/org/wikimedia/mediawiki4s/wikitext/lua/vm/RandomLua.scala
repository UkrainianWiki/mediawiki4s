package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.lang.Double as JDouble

import scala.util.Random

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{
  Bool,
  LuaString,
  Nil,
  Num,
  NumberText,
  Value
}

/** A random chunk of Lua, and the same done by the classes alone, without running Lua. */
private[vm] final case class RandomChunk(lua: String, ours: () => Vector[String])

/** Random tables, for the order of `pairs` and the length, and random numbers. */
private[vm] final class RandomLua(random: Random):
  import RandomLua.*

  def next(): RandomChunk = if random.nextInt(4) == 0 then number() else table()

  private def oneOf[A](from: Vector[A]): A = from(random.nextInt(from.size))

  // Tables

  private def key(): Key = random.nextInt(20) match
    case n if n < 8  => word(oneOf(Words))
    case n if n < 11 => word(s"k${random.nextInt(60)}")
    case n if n < 16 => whole(random.nextInt(48))
    case 16          => whole(oneOf(Vector(-1, 64, 100, 1000, 65536, 1 << 27)))
    case 17          => Key("true", Bool.True)
    case 18          => Key("false", Bool.False)
    case _           =>
      val value = random.nextInt(20) / 2.0
      Key(value.toString, Num(value))

  private def word(text: String): Key = Key(s"\"$text\"", LuaString.of(text))
  private def whole(value: Int): Key = Key(value.toString, Num(value))

  private def table(): RandomChunk =
    val start = oneOf(Starts)
    val isList = random.nextInt(4) == 0
    val steps = Vector.tabulate(random.nextInt(if isList then 70 else 40)): n =>
      Step(if isList then whole(n + 1) else key(), isNil = random.nextInt(5) == 0)
    val sets = steps.map(step => s"t[${step.key.lua}]=${if step.isNil then "nil" else "1"} ")
    RandomChunk(
      s"local t=${start.lua} ${sets.mkString}$Walk",
      () =>
        val built = start.make()
        steps.foreach(step => built.set(step.key.value, if step.isNil then Nil else Num(1)))
        walked(built)
    )

  // Numbers

  private def number(): RandomChunk =
    val text = numeral()
    RandomChunk(
      s"return tonumber(\"$text\")",
      () =>
        Vector(
          NumberText
            .read(LuaString.of(text))
            .fold("nil:nil")(value => s"number:${NumberText.written(value)}")
        )
    )

  private def digits(most: Int): String =
    Vector.fill(random.nextInt(most + 1))(random.nextInt(10)).mkString

  private def numeral(): String = random.nextInt(8) match
    case 0 => JDouble.longBitsToDouble(random.nextLong()).toString.replace("Infinity", "9")
    case 1 => s"${digits(18)}.${digits(18)}"
    case 2 => s"${oneOf(Signs)}${digits(5)}.${digits(5)}e${oneOf(Signs)}${digits(3)}"
    case 3 => s"${oneOf(Signs)}0x${random.nextLong().toHexString}"
    case 4 =>
      s"0x${random.nextInt(4096).toHexString}.${random.nextInt(99).toHexString}p${oneOf(Signs)}${digits(2)}"
    case 5 => Vector.fill(random.nextInt(6))(oneOf(Pieces)).mkString
    case 6 => (random.nextInt() / 1000.0).toString
    case _ => s"${1 + random.nextInt(9)}${"0" * random.nextInt(20)}.5"

private[vm] object RandomLua:

  final case class Key(lua: String, value: Value)
  final case class Step(key: Key, isNil: Boolean)

  /** What a constructor makes of its source. */
  final case class Start(lua: String, make: () => LuaTable)

  private val Words = Vector(
    "name",
    "date",
    "url",
    "title",
    "work",
    "access",
    "first",
    "last",
    "isbn",
    "pages",
    "class",
    "width",
    "a",
    "b",
    "c",
    "x1",
    "x3",
    "year",
    "назва",
    "дата",
    "рік",
    "довга назва параметра, більша за 32 байти"
  )
  private val Signs = Vector("", "+", "-")
  private val Pieces =
    Vector("0x", "1", "0", ".", "e", "E5", "-", "+", " ", "nan", "inf", "f", "p2", "INFinity", "x")

  private val Walk =
    "local r={} for k in pairs(t) do r[#r+1]=tostring(k) end return #t, table.concat(r,\" \")"

  private def named(names: String*)(built: LuaTable): LuaTable =
    names.foreach(name => built.set(LuaString.of(name), Num(1)))
    built

  private def listed(values: Value*)(built: LuaTable): LuaTable =
    values.zipWithIndex.foreach((value, index) => built.set(index + 1, value))
    built

  private def empty(inArray: Int, inHash: Int): LuaTable =
    LuaTable(Meter(Long.MaxValue, Long.MaxValue), inArray, inHash)

  private val Starts = Vector(
    Start("{}", () => empty(0, 0)),
    Start("{}", () => empty(0, 0)),
    Start("{name=1,date=1,url=1}", () => named("name", "date", "url")(empty(0, 3))),
    Start(
      "{1,nil,3,x=1}",
      () => listed(Num(1), Nil, Num(3))(named("x")(empty(3, 1)))
    ),
    Start("{1,2,3,4,5}", () => listed((1 to 5).map(Num(_))*)(empty(5, 0)))
  )

  /** The length and the keys in their order, as `Walk` gives them. */
  def walked(table: LuaTable): Vector[String] =
    Vector(s"number:${table.length}", s"string:${keys(table).map(shown).mkString(" ")}")

  def keys(table: LuaTable): Vector[Value] =
    Iterator
      .iterate(table.after(-1))(table.after)
      .takeWhile(_ >= 0)
      .map(table.keyAt)
      .toVector

  private def shown(key: Value): String = key match
    case text: LuaString => text.utf8
    case number: Num     => NumberText.written(number.value)
    case bool: Bool      => bool.value.toString
    case other           => other.kind
