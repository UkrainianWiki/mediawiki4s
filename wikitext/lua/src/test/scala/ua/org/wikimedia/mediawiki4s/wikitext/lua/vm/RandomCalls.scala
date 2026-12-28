package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.lang.Double as JDouble

import scala.util.Random

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.NumberText

/** Programs of random calls of Lua's libraries, which return what each gave. */
final class RandomCalls(random: Random):
  import RandomCalls.*

  /** A program of `count` calls. */
  def next(count: Int): String =
    s"""${RandomCalls.Head}
       |${Vector.fill(count)(s"go(pcall(${call()}))").mkString("\n")}
       |return unpack(r)""".stripMargin

  private def one[A](values: IndexedSeq[A]): A = values(random.nextInt(values.length))
  private def many(most: Int)(part: => String): String =
    Vector.fill(random.nextInt(most + 1))(part).mkString
  private def isOften(percent: Int): Boolean = random.nextInt(100) < percent

  private def call(): String = random.nextInt(16) match
    case 0 | 1 | 2 | 3 => format()
    case 4 | 5 | 6     => s"string.${one(Vector("find", "match"))},${text()},${pattern()}${from()}"
    case 7 | 8 | 9     =>
      s"string.gsub,${text()},${pattern()},${replacement()}${optional(random.nextInt(4))}"
    case 10 => s"all,${text()},${pattern()}"
    case 11 =>
      s"tonumber,${quoted(numeral())}${optional(random.nextInt(40))}"
    case 12 | 13 => s"sorted,{${items()}},${one(Orders)}"
    case 14      => other()
    case _       => date()

  private def optional(value: => Any): String = if isOften(30) then s",$value" else ""
  private def from(): String =
    if isOften(30) then s",${random.nextInt(24) - 12}${optional(one(Vector("true", "false")))}"
    else ""

  // Texts

  private def quoted(text: String): String =
    text.map(byte => f"\\${byte.toInt}%03d").mkString("\"", "", "\"")

  private def character(): Char =
    if isOften(4) then random.nextInt(256).toChar else one("aaabbbccA1 2.-%()[]\n\u0000")

  private def text(): String = quoted(many(14)(character().toString))

  private def item(): String = random.nextInt(12) match
    case 0 | 1 | 2 => one("abcA1").toString
    case 3         => "."
    case 4 | 5     => s"%${one("acdlpsuwxzACDLPSUWXZ.%-(b")}"
    case 6 | 7     => s"[${many(1)("^")}${many(3)(member())}${member()}]"
    case 8         => s"%b${character()}${character()}"
    case 9         => s"%f[${many(1)("^")}${member()}]"
    case 10        => s"%${random.nextInt(4)}"
    case _         => character().toString

  private def member(): String = random.nextInt(5) match
    case 0 => s"${one("abA1")}-${one("bcZ9")}"
    case 1 => s"%${one("adwsp]%-")}"
    case _ => character().toString

  private def pattern(): String =
    def piece(depth: Int): String = random.nextInt(8) match
      case 0 if depth < 3 => s"(${many(3)(piece(depth + 1))})"
      case 1              => "()"
      case _              => item() + many(1)(one("*+-?").toString)
    quoted(
      many(1)(one(Vector("^", "", ""))) + many(4)(piece(0)) + many(1)(one(Vector("$", "", "")))
    )

  private def replacement(): String = random.nextInt(8) match
    case 0 => "function(a,b) return b end"
    case 1 => "function(a,b) if a=='a' then return nil end return #tostring(a) end"
    case 2 => "{a='x',b=1.5,c=false,ab='%1'}"
    case 3 => one(Vector("nil", "true", "12", "{a={}}"))
    case _ => quoted(many(4)(one(Vector("%0", "%1", "%2", "%%", "x", "%", "-", "\u0000"))))

  // Numbers

  private def number(): Double = random.nextInt(9) match
    case 0 => one(Special)
    case 1 => JDouble.longBitsToDouble(random.nextLong())
    case 2 => random.nextInt(2000) - 1000
    case 3 => (random.nextInt(2000) - 1000) / 8.0
    case 4 => random.nextGaussian() * Math.pow(10, random.nextInt(40) - 20)
    case 5 => Math.pow(2, random.nextInt(70)) * (if isOften(50) then 1 else -1)
    case 6 => (random.nextInt(200) - 100) / 10.0
    case 7 => random.nextLong().toDouble
    case _ => random.nextInt(300)

  private def written(value: Double): String =
    if value.isNaN then if isOften(50) then "(0/0)" else "(-(0/0))"
    else if value.isInfinite then if value > 0 then "(1/0)" else "(-1/0)"
    else if value == 0 && 1 / value < 0 then "(-0)"
    else s"($value)"

  private def format(): String =
    val forms = Vector.fill(1 + random.nextInt(2)):
      val flags = many(3)(one("-+ #0").toString)
      val width = if isOften(40) then random.nextInt(30).toString else ""
      val precision = if isOften(50) then s".${many(1)(random.nextInt(25).toString)}" else ""
      s"$flags$width$precision${one("cdiuoxXeEfgGqsdxfgs")}"
    val values = forms.map: form =>
      if "qs".contains(form.last) then text() else written(number())
    s"string.format,${quoted(forms.map(form => s"%$form").mkString("|"))},${values.mkString(",")}"

  private def numeral(): String = random.nextInt(4) match
    case 0 => NumberText.written(number())
    case 1 => many(1)(" ") + many(6)(one("0123456789abcxzZ").toString) + many(1)(" ")
    case 2 => many(1)("-") + "0x" + many(9)(one("0123456789abcdefg.pP").toString)
    case _ => many(9)(one("0123456789.eE+- ").toString)

  // Tables, texts by places and dates

  private def items(): String =
    Vector.fill(random.nextInt(24))(random.nextInt(30).toString).mkString(",")

  private def place(): Int = random.nextInt(24) - 12

  private def other(): String = random.nextInt(7) match
    case 0 => s"string.sub,${text()},${place()}${optional(place())}"
    case 1 => s"string.byte,${text()}${optional(place())}${optional(place())}"
    case 2 => s"string.sub,${text()},${written(number())},${written(number())}"
    case 3 =>
      s"table.concat,{${items()}},${text()}${optional(place())}${optional(random.nextInt(9))}"
    case 4 => s"string.${one(Vector("upper", "lower", "reverse", "len"))},${text()}"
    case 5 =>
      s"math.${one(Vector("floor", "ceil", "abs", "modf", "frexp", "sqrt"))},${written(number())}"
    case _ =>
      s"math.${one(Vector("fmod", "max", "min"))},${written(number())},${written(number())}"

  private def date(): String =
    if isOften(50) then
      val format = many(1)("!") + many(3)(s"%${one(DateLetters)}|")
      val second = (random.nextGaussian() * Math.pow(10, random.nextInt(8) + 5)).toLong
      s"os.date,${quoted(format)},$second"
    else
      val fields = Vector("year", "month", "day", "hour", "min", "sec").map: name =>
        val value =
          if name == "year" then 1800 + random.nextInt(400)
          else random.nextInt(if isOften(20) then 2000 else 28)
        s"$name=$value"
      s"os.time,{${fields.mkString(",")}${many(1)(",isdst=true")}}"

private object RandomCalls:

  /** `go` keeps what a call gave, `all` what each match of `gmatch` did. */
  private val Head =
    """local r = {}
      |local function go(...)
      |  for i = 1, select('#', ...) do r[#r + 1] = tostring((select(i, ...))) end
      |end
      |local function all(s, p)
      |  local t = {}
      |  for a, b in string.gmatch(s, p) do t[#t + 1] = tostring(a) .. '/' .. tostring(b) end
      |  return table.concat(t, ',')
      |end
      |local function sorted(t, f) table.sort(t, f) return table.concat(t, ',') end""".stripMargin

  private val Orders = Vector(
    "nil",
    "nil",
    "function(a, b) return a > b end",
    "function(a, b) return a % 7 < b % 7 end",
    "function(a, b) return a <= b end",
    "function(a, b) return (a * 7 + b) % 3 == 0 end"
  )

  private val Special = Vector(0.0, -0.0, 1.0 / 0, -1.0 / 0, 0.0 / 0, 5e-324, 1e308, 0.5, 1.5, 2.5)

  private val DateLetters = "aAbBcCdDeFgGHIjklmMnpPrRsStTuUVwWxXyYzZ%E5"
