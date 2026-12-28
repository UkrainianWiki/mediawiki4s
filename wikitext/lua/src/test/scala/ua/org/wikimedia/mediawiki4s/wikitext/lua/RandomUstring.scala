package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Random

/** Modules of random calls of `mw.ustring` on Ukrainian and mixed text. */
final class RandomUstring(random: Random):
  import RandomUstring.*

  /** A module whose function `f` returns what each of the calls gave, a line for each. */
  def next(): String =
    val calls = Vector.fill(Calls)(s"go(pcall(${call()}))").mkString("\n")
    s"$Head\n$calls\nreturn table.concat(r, '\\n') end return p"

  private def one[A](values: IndexedSeq[A]): A = values(random.nextInt(values.length))
  private def many(most: Int)(part: => String): String =
    Vector.fill(random.nextInt(most + 1))(part).mkString
  private def isOften(percent: Int): Boolean = random.nextInt(100) < percent
  private def optional(value: => Any): String = if isOften(30) then s",$value" else ""
  private def place(): Int = random.nextInt(24) - 12

  private def call(): String = random.nextInt(12) match
    case 0 | 1 | 2 | 3 =>
      s"U.${one(Vector("find", "match"))},${text()},${pattern()}${from()}"
    case 4 | 5 | 6 =>
      s"U.gsub,${text()},${pattern()},${replacement()}${optional(random.nextInt(4))}"
    case 7 | 8 | 9 => s"all,${text()},${pattern()}"
    case 10 => s"U.${one(Vector("sub", "codepoint"))},${text()},${place()}${optional(place())}"
    case _  => s"U.${one(Whole)},${text()}"

  private def from(): String =
    if isOften(30) then s",${place()}${optional(one(Vector("true", "false")))}" else ""

  private def quoted(text: String): String =
    text.getBytes(UTF_8).map(_ & 0xff).map(byte => f"\\$byte%03d").mkString("\"", "", "\"")

  private def character(): String = one(Characters)

  private def text(): String =
    val whole = quoted(many(14)(character()))
    // A text that is cut within a character is not UTF-8
    if isOften(3) then s"($whole):sub(2)" else whole

  private def item(): String = random.nextInt(12) match
    case 0 | 1 | 2 => character()
    case 3         => "."
    case 4 | 5     => s"%${one("acdlpsuwxzACDLPSUWXZ.%-(bї")}"
    case 6 | 7     => s"[${many(1)("^")}${many(3)(member())}${member()}]"
    case 8         => s"%b${character()}${character()}"
    case 9         => s"%f[${many(1)("^")}${member()}]"
    case 10        => s"%${random.nextInt(4)}"
    case _         => character()

  private def member(): String = random.nextInt(5) match
    case 0 => s"${one("abAа")}-${one("bcZя")}"
    case 1 => s"%${one("adwsplu]%-")}"
    case _ => character()

  private def pattern(): String =
    def piece(depth: Int): String = random.nextInt(8) match
      case 0 if depth < 3 => s"(${many(3)(piece(depth + 1))})"
      case 1              => "()"
      case _              => item() + many(1)(one("*+-?").toString)
    val anchors = Vector("^", "", "")
    quoted(many(1)(one(anchors)) + many(4)(piece(0)) + many(1)(one(Vector("$", "", ""))))

  private def replacement(): String = random.nextInt(8) match
    case 0 => "function(a,b) return b end"
    case 1 => "function(a,b) if a=='ї' then return nil end return #tostring(a) end"
    case 2 => "{['ї']='x',b=1.5,c=false,ab='%1'}"
    case 3 => one(Vector("12", "1.5"))
    case _ => quoted(many(4)(one(Vector("%0", "%1", "%2", "%%", "ґ", "%", "-", "$1", "\\"))))

private object RandomUstring:

  private val Calls = 50

  private val Whole =
    Vector("len", "toNFC", "toNFD", "toNFKC", "toNFKD", "upper", "lower", "isutf8")

  /** Letters in both alphabets, signs, a letter with a mark of its own and characters of 3 and 4
    * bytes.
    */
  private val Characters = Vector(
    "а",
    "а",
    "б",
    "ї",
    "Ї",
    "и\u0306",
    "'",
    "’",
    "a",
    "a",
    "b",
    "A",
    "1",
    "2",
    " ",
    " ",
    "\u00a0",
    ".",
    "-",
    "%",
    "(",
    ")",
    "[",
    "]",
    "\n",
    "\u0000",
    "é",
    "ß",
    "№",
    "—",
    "漢",
    "\uac00",
    "𝐀",
    "😀"
  )

  /** `go` keeps what a call gave, `all` what each match of `gmatch` did. */
  private val Head =
    """local p = {} function p.f()
      |local U, r = mw.ustring, {}
      |local function told(v)
      |  return (string.gsub(tostring(v), '[^%w ]', function(c) return '\\' .. string.byte(c) end))
      |end
      |local function go(...)
      |  local t = {}
      |  for i = 1, select('#', ...) do t[i] = told((select(i, ...))) end
      |  r[#r + 1] = table.concat(t, ' ')
      |end
      |local function all(s, p)
      |  local t = {}
      |  for a, b in U.gmatch(s, p) do
      |    t[#t + 1] = tostring(a) .. '/' .. tostring(b)
      |    if #t > 40 then break end
      |  end
      |  return table.concat(t, ',')
      |end""".stripMargin
