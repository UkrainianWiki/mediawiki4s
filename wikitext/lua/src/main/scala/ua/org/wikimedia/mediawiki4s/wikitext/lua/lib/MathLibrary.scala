package ua.org.wikimedia.mediawiki4s.wikitext.lua.lib

import java.lang.Double as JDouble

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{Arithmetic, LuaString, Num, Value}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, Machine}

/** `lmathlib.c`, with LuaSandbox's `random`. */
private[lib] object MathLibrary:
  // The numbers of arguments
  // scalafix:off NoMagicNumber

  def open(machine: Machine): Unit =
    val random = Random()
    val library = Libraries.table(machine, "math")(
      "abs" -> (arguments =>
        val number = arguments.number(1)
        Array(Num(if number.isNaN then Num.PositiveNaN else number.abs))
      ),
      "acos" -> of(Math.acos, Num.PositiveNaN),
      "asin" -> of(Math.asin, Num.PositiveNaN),
      "atan2" -> ofTwo(Math.atan2)((_, other) => other),
      "atan" -> of(Math.atan),
      "ceil" -> of(Math.ceil),
      "cosh" -> of(Math.cosh),
      "cos" -> of(Math.cos),
      "deg" -> of(_ / RadiansPerDegree),
      "exp" -> of(Math.exp),
      "floor" -> of(Math.floor),
      "fmod" -> ofTwo(_ % _)(positive),
      "frexp" -> parts,
      "ldexp" -> (arguments =>
        val number = arguments.number(1)
        Array(Num(checked(Math.scalb(number, arguments.int(2)), number)))
      ),
      "log10" -> of(Math.log10),
      "log" -> of(Math.log),
      "max" -> extreme(_ > _),
      "min" -> extreme(_ < _),
      "modf" -> whole,
      "pow" -> ofTwo(Arithmetic.power)((one, _) => one),
      "rad" -> of(_ * RadiansPerDegree),
      "random" -> (arguments => Array(Num(random.next(arguments)))),
      "randomseed" -> (arguments =>
        random.seed(arguments.int(1))
        Libraries.None
      ),
      "sinh" -> of(Math.sinh),
      "sin" -> of(Math.sin),
      "sqrt" -> of(Math.sqrt),
      "tanh" -> of(Math.tanh),
      "tan" -> of(Math.tan)
    )
    library.set(LuaString.of("pi"), Num(Math.PI))
    library.set(LuaString.of("huge"), Num(Double.PositiveInfinity))
    library.set(LuaString.of("mod"), library.get(LuaString.of("fmod")))

  private val RadiansPerDegree = Math.PI / 180

  /** A NaN goes through with its sign; else it is `invalid`, as the C library makes it. */
  private def checked(result: Double, from: Double, invalid: Double = Num.NegativeNaN): Double =
    if !result.isNaN then result else if from.isNaN then from else invalid

  private def of(
      function: Double => Double,
      invalid: Double = Num.NegativeNaN
  ): Arguments => Array[Value] =
    arguments =>
      val number = arguments.number(1)
      Array(Num(checked(function(number), number, invalid)))

  /** `nan` picks the NaN of two numbers when both are. */
  private def ofTwo(function: (Double, Double) => Double)(
      nan: (Double, Double) => Double
  ): Arguments => Array[Value] =
    arguments =>
      val (one, other) = (arguments.number(1), arguments.number(2))
      val from = if !one.isNaN then other else if !other.isNaN then one else nan(one, other)
      Array(Num(checked(function(one, other), from)))

  /** The processor's `fprem` prefers the NaN without a sign. */
  private def positive(one: Double, other: Double): Double =
    if JDouble.doubleToRawLongBits(one) < 0 then other else one

  private def extreme(isBeyond: (Double, Double) => Boolean): Arguments => Array[Value] =
    arguments =>
      val first = arguments.number(1)
      val found = (2 to arguments.length).foldLeft(first): (most, index) =>
        val number = arguments.number(index)
        if isBeyond(number, most) then number else most
      Array(Num(found))

  /** The whole part and the rest. */
  private def whole(arguments: Arguments): Array[Value] =
    val number = arguments.number(1)
    val whole = if number < 0 then Math.ceil(number) else Math.floor(number)
    val rest = if number.isInfinite then 0.0 else number - whole
    Array(
      Num(checked(whole, number)),
      Num(checked(Math.copySign(rest, number), number))
    )

  /** So many powers of 2 make a number normal that is too small to be. */
  private val Lift = 54

  /** A number from 0.5 until 1, and the power of 2 to multiply it with. */
  private def parts(arguments: Arguments): Array[Value] =
    val number = arguments.number(1)
    if number == 0 || number.isNaN || number.isInfinite then Array(Num(number), Num(0))
    else
      val lift = if Math.abs(number) < JDouble.MIN_NORMAL then Lift else 0
      val lifted = Math.scalb(number, lift)
      val exponent = Math.getExponent(lifted) + 1
      Array(Num(Math.scalb(lifted, -exponent)), Num(exponent - lift))

/** `rand_r` of the GNU C library, from which a program gets the same numbers each time. */
private final class Random:
  import Random.*

  // scalafix:off DisableSyntax.var
  private var state = 0
  // scalafix:on DisableSyntax.var

  def seed(number: Int): Unit = state = number

  private def bits(): Int =
    state = state * Factor + Step
    state >>> HalfWord

  private def draw(): Int =
    val first = bits() % HighRange
    val second = (first << Shift) ^ (bits() % LowRange)
    (second << Shift) ^ (bits() % LowRange)

  def next(arguments: Arguments): Double =
    val drawn = draw()
    val part = (if drawn == Int.MaxValue then 0 else drawn).toDouble / Int.MaxValue
    arguments.length match
      case 0 => part
      case 1 =>
        val most = arguments.int(1)
        if most < 1 then arguments.fail(1, Empty)
        Math.floor(part * most) + 1
      case 2 =>
        val (least, most) = (arguments.int(1), arguments.int(2))
        if least > most then arguments.fail(2, Empty)
        // In 32 bits, also where that is too few
        Math.floor(part * (most - least + 1)) + least
      case _ => arguments.fail("wrong number of arguments")

private object Random:
  private val Factor = 1103515245
  private val Step = 12345
  private val HalfWord = 16
  private val HighRange = 2048
  private val LowRange = 1024
  private val Shift = 10
  private val Empty = "interval is empty"
