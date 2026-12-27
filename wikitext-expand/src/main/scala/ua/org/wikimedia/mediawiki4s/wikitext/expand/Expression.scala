package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.Locale

import scala.annotation.tailrec
import scala.util.control.NoStackTrace

import Expression.*

/** What `#expr` says of a text that is no expression: a message of the wiki with its values. */
private[expand] final class ExpressionError(val key: String, val values: Vector[String])
    extends RuntimeException(key)
    with NoStackTrace

/** Calculates what `#expr` is given (`ExprParser` of ParserFunctions). */
private[expand] object Expression:

  /** A number: PHP keeps whole ones apart, of which more digits are shown. */
  enum Number:
    case Whole(value: Long)
    case Real(value: Double)

    def real: Double = this match
      case Whole(value) => value.toDouble
      case Real(value)  => value

    def text: String = this match
      case Whole(value) => value.toString
      case Real(value)  => PhpNumber.text(value)

    /** What is not 0; so is what is no number. */
    def isTrue: Boolean = real != 0

    /** The whole number of this one, without what is after its point; `None` past a `Long`. */
    def cut: Option[Long] = this match
      case Whole(value) => Some(value)
      case Real(value)  => Option.when(value >= Long.MinValue && value < TooLong)(value.toLong)

  /** The first number that is more than a `Long`. */
  private val TooLong = 9223372036854775808.0

  import Number.*

  /** `text` calculated, as it is written; empty for an empty one. */
  def value(text: String): Either[ExpressionError, String] =
    numbers(text).map(_.map(_.text).mkString("<br />\n"))

  /** Whether `text` is neither empty nor 0. */
  def isTrue(text: String): Either[ExpressionError, Boolean] =
    numbers(text).map: found =>
      found.size > 1 || found.exists(_.isTrue)

  private def numbers(text: String): Either[ExpressionError, Vector[Number]] =
    try Right(Calculation(Escaped.in(text)).result)
    catch case error: ExpressionError => Left(error)

  private val Escaped =
    Escaping.Replacements("&lt;" -> "<", "&gt;" -> ">", "&minus;" -> "-", "\u2212" -> "-")

  /** What stands between numbers, before one or around several. */
  sealed trait Operator:
    def name: String

    /** The higher one is done first. */
    def rank: Int

  case object Open extends Operator:
    val name: String = "("
    val rank: Int = -1

  final case class Unary(name: String, rank: Int)(val apply: Number => Number) extends Operator

  final case class Binary(name: String, rank: Int)(val apply: (Number, Number) => Number)
      extends Operator

  def fail(key: String, values: String*): Nothing =
    throw ExpressionError(s"pfunc_expr_$key", values.toVector)

  private val SignRank = 10
  private val FunctionRank = 9

  val Minus: Unary = Unary("-", SignRank):
    case Whole(Long.MinValue) => Real(TooLong)
    case Whole(value)         => Whole(-value)
    case Real(value)          => Real(-value)

  val Plus: Unary = Unary("+", SignRank)(identity)

  private def function(name: String)(apply: Number => Number): (String, Unary) =
    name -> Unary(name, FunctionRank)(apply)

  private def real(name: String)(apply: Double => Double): (String, Unary) =
    function(name)(number => Real(apply(number.real)))

  private def ofSine(name: String)(apply: Double => Double): (String, Unary) =
    real(name): value =>
      if value < -1 || value > 1 then fail("invalid_argument", name) else apply(value)

  /** The words that stand before a number. */
  val Functions: Map[String, Unary] = Map(
    function("not")(number => ofBoolean(!number.isTrue)),
    real("sin")(math.sin),
    real("cos")(math.cos),
    real("tan")(math.tan),
    ofSine("asin")(math.asin),
    ofSine("acos")(math.acos),
    real("atan")(math.atan),
    real("exp")(math.exp),
    real("ln")(value => if value <= 0 then fail("invalid_argument_ln", "ln") else math.log(value)),
    function("abs"):
      case Whole(value) if value != Long.MinValue => Whole(math.abs(value))
      case number                                 => Real(math.abs(number.real))
    ,
    real("floor")(math.floor),
    real("ceil")(math.ceil),
    function("trunc")(number => number.cut.fold(number)(Whole(_))),
    real("sqrt"): value =>
      val root = math.sqrt(value)
      if root.isNaN then fail("not_a_number", "sqrt") else root
  )

  val Constants: Map[String, Double] = Map("e" -> math.E, "pi" -> math.Pi)

  private val PowerRank = 8
  private val ProductRank = 7
  private val SumRank = 6
  private val RoundRank = 5
  private val ComparisonRank = 4
  private val AndRank = 3
  private val OrRank = 2

  private def ofBoolean(value: Boolean): Number = Whole(if value then 1 else 0)

  /** One that gives a whole number for two of them, when a `Long` holds it. */
  private def arithmetic(
      whole: (Long, Long) => Long,
      real: (Double, Double) => Double
  ): (Number, Number) => Number =
    case (Whole(left), Whole(right)) =>
      try Whole(whole(left, right))
      catch case _: ArithmeticException => Real(real(left.toDouble, right.toDouble))
    case (left, right) => Real(real(left.real, right.real))

  private val times = arithmetic(math.multiplyExact, _ * _)

  /** A power beyond this is 0, 1, -1 or more than a `Long`. */
  private val LongBits = 64

  private def power(left: Number, right: Number): Number = (left, right) match
    case (Whole(base), Whole(exponent)) if exponent >= 0 =>
      if base >= -1 && base <= 1 then
        Whole(if exponent == 0 then 1 else if (exponent & 1) == 1 then base else base * base)
      else
        Option
          .when(exponent <= LongBits)(BigInt(base).pow(exponent.toInt))
          .filter(_.isValidLong)
          .fold(Real(math.pow(base.toDouble, exponent.toDouble)))(exact => Whole(exact.toLong))
    case _ => Real(power(left.real, right.real))

  /** C's `pow`: 1 to any power is 1, also to what is no number, and so is -1 to an endless one. */
  private def power(base: Double, exponent: Double): Double =
    if base == 1 || (base == -1 && exponent.isInfinite) then 1 else math.pow(base, exponent)

  private def divided(left: Number, right: Number): Number =
    if right.real == 0 then fail("division_by_zero", "/")
    else
      (left, right) match
        case (Whole(top), Whole(bottom))
            if top % bottom == 0 && !(top == Long.MinValue && bottom == -1) =>
          Whole(top / bottom)
        case _ => Real(left.real / right.real)

  private def remainder(left: Number, right: Number): Number =
    if right.real.isNaN then Real(Double.NaN)
    else
      right.cut match
        case None          => left
        case Some(0)       => fail("division_by_zero", "mod")
        case Some(divisor) => left.cut.fold(left)(value => Whole(value % divisor))

  private def rounded(value: Number, digits: Number): Number = digits.cut match
    case Some(places) =>
      val number = value.real
      Real(PhpNumber.rounded(number, Math.clamp(places, -Int.MaxValue, Int.MaxValue)))
    case None if digits.real.isNaN => Real(Double.NaN)
    case None                      => if digits.real < 0 then Whole(0) else value

  private def comparison(name: String)(
      whole: (Long, Long) => Boolean,
      real: (Double, Double) => Boolean
  ): (String, Binary) = name -> Binary(name, ComparisonRank):
    case (Whole(left), Whole(right)) => ofBoolean(whole(left, right))
    case (left, right)               => ofBoolean(real(left.real, right.real))

  private def binary(name: String, rank: Int)(
      apply: (Number, Number) => Number
  ): (String, Binary) = name -> Binary(name, rank)(apply)

  private val Divide = Binary("/", ProductRank)(divided)
  private val NotEqual = comparison("<>")(_ != _, _ != _)

  /** The words and signs that stand between two numbers. */
  val Between: Map[String, Binary] = Map(
    binary("^", PowerRank)(power),
    binary("*", ProductRank)(times),
    "/" -> Divide,
    "div" -> Divide,
    binary("mod", ProductRank)(remainder),
    binary("fmod", ProductRank): (left, right) =>
      if right.real == 0 then fail("division_by_zero", "fmod") else Real(left.real % right.real),
    binary("+", SumRank)(arithmetic(math.addExact, _ + _)),
    binary("-", SumRank)(arithmetic(math.subtractExact, _ - _)),
    binary("round", RoundRank)(rounded),
    comparison("=")(_ == _, _ == _),
    comparison("<")(_ < _, _ < _),
    comparison(">")(_ > _, _ > _),
    comparison("<=")(_ <= _, _ <= _),
    comparison(">=")(_ >= _, _ >= _),
    NotEqual,
    "!=" -> NotEqual.last,
    binary("and", AndRank)((left, right) => ofBoolean(left.isTrue && right.isTrue)),
    binary("or", OrRank)((left, right) => ofBoolean(left.isTrue || right.isTrue)),
    binary("e", SignRank)((left, right) => times(left, power(Whole(10), right)))
  )

  /** How many numbers and how many operators may wait. */
  val MostWaiting: Int = 100

/** One expression that is read from left to right, a number or an operator at a time. */
private final class Calculation(text: String):

  // Each is of this one reading of one text.
  // scalafix:off DisableSyntax.var
  private var numbers = List.empty[Number]
  private var operators = List.empty[Operator]
  private var expectsNumber = true
  private var at = 0
  // scalafix:on DisableSyntax.var

  def result: Vector[Number] =
    while at < text.length do
      if numbers.size > MostWaiting || operators.size > MostWaiting then fail("stack_exhausted")
      next()
    operators.foreach:
      case Open     => fail("unclosed_bracket")
      case operator => calculate(operator)
    numbers.reverse.toVector

  private def taken(belongs: Char => Boolean): String =
    val end = text.indexWhere(!belongs(_), at)
    val found = text.substring(at, if end < 0 then text.length else end)
    at += found.length
    found

  private def next(): Unit =
    val char = text.charAt(at)
    if isBlank(char) then taken(isBlank): Unit
    else if isOfNumber(char) then
      if !expectsNumber then fail("unexpected_number")
      put(Number.Real(read(taken(isOfNumber))))
    else if isLetter(char) then word(taken(isLetter).toLowerCase(Locale.ROOT))
    else sign(char)

  private def isBlank(char: Char): Boolean = " \t\r\n".indexOf(char) >= 0
  private def isOfNumber(char: Char): Boolean = char == '.' || (char >= '0' && char <= '9')
  private def isLetter(char: Char): Boolean =
    (char >= 'a' && char <= 'z') || (char >= 'A' && char <= 'Z')

  /** `digits` up to a second point. */
  private def read(digits: String): Double =
    val second = digits.indexOf('.', digits.indexOf('.') + 1)
    val number =
      if digits.indexOf('.') >= 0 && second >= 0 then digits.substring(0, second) else digits
    if number == "." then 0 else number.toDouble

  private def put(number: Number): Unit =
    numbers ::= number
    expectsNumber = false

  private def word(word: String): Unit =
    Constants.get(word) match
      case Some(constant) if expectsNumber    => put(Number.Real(constant))
      case Some(_) if !Between.contains(word) => fail("unexpected_number")
      case _                                  =>
        Expression.Functions.get(word) match
          case Some(function) if expectsNumber => operators ::= function
          case Some(_)                         => fail("unexpected_operator", word)
          case None                            =>
            between(word, Between.getOrElse(word, fail("unrecognised_word", word)))

  private def sign(char: Char): Unit =
    val two = s"$char${text.lift(at + 1).getOrElse("")}"
    val name = if Between.contains(two) then two else char.toString
    val start = at
    at += name.length
    char match
      case '+' if expectsNumber => operators ::= Plus
      case '-' if expectsNumber => operators ::= Minus
      case '('                  =>
        if !expectsNumber then fail("unexpected_operator", "(")
        operators ::= Open
      case ')' => close()
      case _   =>
        def unknown = fail(
          "unrecognised_punctuation",
          Character.toString(text.codePointAt(start))
        )
        between(name, Between.getOrElse(name, unknown))

  private def close(): Unit =
    calculateWhile(_ != Open)
    if operators.isEmpty then fail("unexpected_closing_bracket")
    operators = operators.tail
    expectsNumber = false

  /** @param name
    *   the operator as it is written, `!=` or `div`
    */
  private def between(name: String, operator: Operator): Unit =
    if expectsNumber then fail("unexpected_operator", name)
    calculateWhile(_.rank >= operator.rank)
    operators ::= operator
    expectsNumber = true

  @tailrec private def calculateWhile(goesFirst: Operator => Boolean): Unit = operators match
    case operator :: rest if goesFirst(operator) =>
      calculate(operator)
      operators = rest
      calculateWhile(goesFirst)
    case _ => ()

  private def calculate(operator: Operator): Unit = (operator, numbers) match
    case (unary: Unary, number :: rest)          => numbers = unary.apply(number) :: rest
    case (binary: Binary, right :: left :: rest) => numbers = binary.apply(left, right) :: rest
    case _                                       => fail("missing_operand", operator.name)
