package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.lang.StringBuilder
import java.util.Locale
import java.util.regex.{Matcher, Pattern}

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Facts
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** Whether the values that a search has so far lead to a solution. */
private[rule] trait Condition:
  def holds(search: Search): Boolean

private trait TextOf:
  def apply(search: Search): String

private trait NumberOf:
  def apply(search: Search): Long

/** Makes the conditions of `FILTER`s ready to run.
  *
  * @param places
  *   the place of each variable in [[Search.values]]
  * @param texts
  *   the variables that are texts
  * @param existing
  *   the condition of an `EXISTS` of these clauses
  */
private[rule] final class Expressions(
    facts: Facts,
    places: Map[String, Int],
    texts: Set[String],
    existing: Vector[Clause] => Condition
):

  def condition(test: Test): Condition = test match
    case Test.And(a, b) =>
      val first = condition(a)
      val second = condition(b)
      search => first.holds(search) && second.holds(search)
    case Test.Or(a, b) =>
      val first = condition(a)
      val second = condition(b)
      search => first.holds(search) || second.holds(search)
    case Test.Not(inner) =>
      val negated = condition(inner)
      search => !negated.holds(search)
    case Test.Compare(op, a, b)    => compared(op, a, b)
    case Test.Contains(text, part) => both(text, part)(_.contains(_))
    case Test.Starts(text, start)  => both(text, start)(_.startsWith(_))
    case Test.Ends(text, end)      => both(text, end)(_.endsWith(_))
    case Test.Regex(text, pattern) =>
      val whole = this.text(text)
      val compiled = Pattern.compile(pattern)
      search => compiled.matcher(Watched(whole(search), search)).find()
    case Test.Exists(clauses) => existing(clauses)

  private def both(a: Expr, b: Expr)(test: (String, String) => Boolean): Condition =
    val first = text(a)
    val second = text(b)
    search => test(first(search), second(search))

  private def compared(op: Comparison, a: Expr, b: Expr): Condition =
    if isText(a) then
      val equal = both(a, b)(_ == _)
      if op == Comparison.Equal then equal else search => !equal.holds(search)
    else
      val first = number(a)
      val second = number(b)
      op match
        case Comparison.Equal          => search => first(search) == second(search)
        case Comparison.NotEqual       => search => first(search) != second(search)
        case Comparison.Less           => search => first(search) < second(search)
        case Comparison.LessOrEqual    => search => first(search) <= second(search)
        case Comparison.Greater        => search => first(search) > second(search)
        case Comparison.GreaterOrEqual => search => first(search) >= second(search)

  private def isText(expr: Expr): Boolean = expr match
    case Expr.Of(Term.Variable(name)) => texts.contains(name)
    case Expr.Of(Term.Text(_))        => true
    case Expr.Of(_)                   => false
    case Expr.Lower(_)                => true
    case Expr.Length(_)               => false
    case Expr.Sub(_, _, _)            => true
    case Expr.Replace(_, _, _)        => true
    case Expr.Before(_, _)            => true
    case Expr.Concat(_)               => true
    case Expr.Plus(_, _)              => false
    case Expr.Minus(_, _)             => false

  private def text(expr: Expr): TextOf = expr match
    case Expr.Of(Term.Text(value))    => _ => value
    case Expr.Of(Term.Variable(name)) =>
      val place = places(name)
      search => facts.label(CategoryNode(search.values(place).toInt))
    case Expr.Lower(inner) =>
      val lowered = text(inner)
      search => lowered(search).toLowerCase(Locale.ROOT)
    case Expr.Sub(whole, from, length) =>
      val cut = text(whole)
      val start = number(from)
      val most = length.fold[NumberOf](_ => Int.MaxValue.toLong)(number)
      search => part(cut(search), start(search), most(search))
    case Expr.Replace(whole, pattern, by) =>
      val replaced = text(whole)
      val compiled = Pattern.compile(pattern)
      val written = Matcher.quoteReplacement(by)
      search =>
        val matcher = compiled.matcher(Watched(replaced(search), search))
        val out = StringBuilder()
        @tailrec def rest(): String =
          if matcher.find() then
            matcher.appendReplacement(out, written)
            bounded(out): Unit
            rest()
          else
            matcher.appendTail(out)
            bounded(out).toString
        rest()
    case Expr.Before(whole, mark) =>
      val cut = text(whole)
      val end = text(mark)
      search =>
        val found = cut(search)
        found.substring(0, math.max(0, found.indexOf(end(search))))
    case Expr.Concat(parts) =>
      val each = parts.map(text)
      search =>
        val joined = each.foldLeft(StringBuilder()) { (out, part) =>
          bounded(out.append(part(search)))
        }
        search.spend(joined.length)
        joined.toString
    case other => notOfKind(other)

  /** `made`, a text in the making; the rule fails when it is too long. */
  private def bounded(made: StringBuilder): StringBuilder =
    if made.length > Expressions.LongestText then throw TextTooLong()
    made

  /** `length` code points of `text` from the 1-based `from`, or those of them that are there. */
  private def part(text: String, from: Long, length: Long): String =
    val before = from - 1
    val kept = math.min(length, text.codePointCount(0, text.length) - before)
    if kept <= 0 then ""
    else
      val start = text.offsetByCodePoints(0, before.toInt)
      text.substring(start, text.offsetByCodePoints(start, kept.toInt))

  /** A number, or what stands for a category or an item, of which `=` compares two. */
  private def number(expr: Expr): NumberOf = expr match
    case Expr.Of(Term.Number(value))  => _ => value
    case Expr.Of(Term.Item(id))       => _ => id.value
    case Expr.Of(Term.Variable(name)) =>
      val place = places(name)
      search => search.values(place)
    case Expr.Length(inner) =>
      val measured = text(inner)
      search =>
        val found = measured(search)
        found.codePointCount(0, found.length)
    case Expr.Plus(a, b) =>
      val first = number(a)
      val second = number(b)
      search => first(search) + second(search)
    case Expr.Minus(a, b) =>
      val first = number(a)
      val second = number(b)
      search => first(search) - second(search)
    case other => notOfKind(other)

  // The parser has refused such a rule.
  private def notOfKind(expr: Expr): Nothing =
    throw IllegalArgumentException(s"an expression of another kind: ${expr.toString}")

private[rule] object Expressions:

  /** The most characters of a text that `REPLACE` or `CONCAT` makes. A title has at most 255 bytes,
    * so only a rule that makes texts of texts comes near.
    */
  val LongestText: Int = 10000

/** A rule made a text longer than [[Expressions.LongestText]]. */
private[rule] final case class TextTooLong()
    extends RuntimeException("a text it makes has more than 10,000 characters")

/** `text` for a pattern to read, whose every character counts as work: a pattern can go back over a
  * text more times than there is time for.
  */
private final class Watched(text: String, search: Search) extends CharSequence:
  override def length: Int = text.length
  override def charAt(at: Int): Char =
    search.spend(1)
    text.charAt(at)
  override def subSequence(from: Int, until: Int): CharSequence = text.subSequence(from, until)
  override def toString: String = text
