package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.util.matching.Regex

import PluralRules.{Number, Whole}

/** Which form of a word goes with a number: the first whose rule holds, and the one after all of
  * them when none does.
  */
final private[expand] class PluralRules private (rules: Vector[Number => Boolean]):

  /** Which form, from 0, a word has after `number`, a text as PHP writes numbers. */
  def form(number: String): Int = number match
    case Whole(whole, fraction) =>
      val read = Number(whole, Option(fraction).getOrElse(""))
      val found = rules.indexWhere(_(read))
      if found < 0 then rules.size else found
    case _ => rules.size

/** Reads the rules of CLDR (https://unicode.org/reports/tr35/tr35-numbers.html#Plural_rules_syntax)
  * as MediaWiki's table has them: conditions of `=`, `!=` and `%`, joined by `and` and `or`.
  */
private[expand] object PluralRules:

  private val Whole = "-?([0-9]+)(?:\\.([0-9]+))?".r

  /** The parts of a number that a rule may ask about. PHP calculates with them as it does with
    * fractions, and takes a whole number for its largest when it is over that.
    */
  final private class Number(whole: String, fraction: String):
    private def ofDigits(digits: String): Double =
      if digits.isEmpty then 0 else digits.toLongOption.getOrElse(Long.MaxValue).toDouble

    private val shortFraction = fraction.reverse.dropWhile(_ == '0').reverse

    def part(name: String): Double = name match
      case "n" => if fraction.isEmpty then ofDigits(whole) else s"$whole.$fraction".toDouble
      case "i" => ofDigits(whole)
      case "v" => fraction.length
      case "w" => shortFraction.length
      case "f" => ofDigits(fraction)
      case "t" => ofDigits(shortFraction)

  /** The rules of all forms but the last, with a `|` between two; none for an empty text. */
  def parse(text: String): PluralRules =
    PluralRules(text.split('|').toVector.filter(_.nonEmpty).map(either))

  private def either(rule: String): Number => Boolean =
    val any = rule.split(" or ", -1).toVector.map(all)
    number => any.exists(_(number))

  private def all(rule: String): Number => Boolean =
    val every = rule.split(" and ", -1).toVector.map(condition)
    number => every.forall(_(number))

  private val Condition: Regex =
    """([nivwft])(?: % ([1-9][0-9]*))? (!?=) ([0-9]+(?:\.\.[0-9]+)?(?:,[0-9]+(?:\.\.[0-9]+)?)*)""".r

  private def condition(text: String): Number => Boolean = text.trim match
    case Condition(name, divisor, sign, values) =>
      val isAmong = among(values)
      val rest = Option(divisor).fold(identity[Double])(by => _ % by.toDouble)
      number => isAmong(rest(number.part(name))) == (sign == "=")
    case other => throw IllegalArgumentException(s"no rule of plurals: $other")

  /** Whether a value is one of `values`, `1,3..5`, of which a range has only whole ones. */
  private def among(values: String): Double => Boolean =
    val ranges = values
      .split(',')
      .toVector
      .map: one =>
        val ends = one.split("\\.\\.").map(_.toDouble)
        ends.head -> ends.last
    value => ranges.exists((from, to) => from <= value && value <= to && value == value.floor)
