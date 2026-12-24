package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.util.Locale
import java.util.regex.Pattern

import scala.jdk.CollectionConverters.*
import scala.util.Try

import org.apache.jena.sparql.expr.{Expr as JenaExpr, *}
import org.apache.jena.sparql.serializer.SerializationContext
import org.apache.jena.sparql.syntax.{Element, ElementGroup}

/** Reads Jena's expression of a `FILTER` into a [[Test]] of [[Expr]]s: the functions and operators
  * of the language and no other. Whether their operands are of the right kinds is
  * [[KindChecker]]'s.
  */
private[rule] final class ExpressionReader(source: RuleSource, patterns: PatternReader):

  /** How deep `EXISTS` may stand in `EXISTS`. */
  private val DeepestExists = 3

  /** The longest pattern of `REGEX` and `REPLACE`, in code points. */
  private val LongestPattern = 200

  /** The functions that may stand in a rule: one of them out of place may be right elsewhere. */
  private val Listed = Set(
    "CONTAINS",
    "STRSTARTS",
    "STRENDS",
    "REGEX",
    "EXISTS",
    "LCASE",
    "SUBSTR",
    "STRLEN",
    "REPLACE",
    "STRBEFORE",
    "CONCAT"
  )

  /** A condition. */
  def test(expr: JenaExpr, depth: Int): Either[Fault, Test] =
    def both(a: JenaExpr, b: JenaExpr)(make: (Test, Test) => Test): Either[Fault, Test] =
      for
        first <- test(a, depth)
        second <- test(b, depth)
      yield make(first, second)
    def values(a: JenaExpr, b: JenaExpr)(make: (Expr, Expr) => Test): Either[Fault, Test] =
      for
        first <- value(a)
        second <- value(b)
      yield make(first, second)
    def compared(op: Comparison, f: ExprFunction2): Either[Fault, Test] =
      values(f.getArg1, f.getArg2)(Test.Compare(op, _, _))
    expr match
      case f: E_LogicalAnd         => both(f.getArg1, f.getArg2)(Test.And(_, _))
      case f: E_LogicalOr          => both(f.getArg1, f.getArg2)(Test.Or(_, _))
      case f: E_LogicalNot         => test(f.getArg, depth).map(Test.Not(_))
      case f: E_Equals             => compared(Comparison.Equal, f)
      case f: E_NotEquals          => compared(Comparison.NotEqual, f)
      case f: E_LessThan           => compared(Comparison.Less, f)
      case f: E_LessThanOrEqual    => compared(Comparison.LessOrEqual, f)
      case f: E_GreaterThan        => compared(Comparison.Greater, f)
      case f: E_GreaterThanOrEqual => compared(Comparison.GreaterOrEqual, f)
      case f: E_StrContains        => values(f.getArg1, f.getArg2)(Test.Contains(_, _))
      case f: E_StrStartsWith      => values(f.getArg1, f.getArg2)(Test.Starts(_, _))
      case f: E_StrEndsWith        => values(f.getArg1, f.getArg2)(Test.Ends(_, _))
      case f: E_Regex              => regex(f)
      case f: E_Exists             => exists(f.getElement, depth)
      case f: E_NotExists          => exists(f.getElement, depth).map(Test.Not(_))
      case other                   => Left(misplaced(other, "is not a condition"))

  private def exists(body: Element, depth: Int): Either[Fault, Test] =
    if depth >= DeepestExists then
      Left(Fault(source.first("EXISTS"), s"`EXISTS` stands at most $DeepestExists deep"))
    else
      body match
        case group: ElementGroup =>
          patterns.group(group, depth + 1).flatMap { clauses =>
            if clauses.isEmpty then Left(Fault(source.only("EXISTS"), "`EXISTS` has nothing in it"))
            else Right(Test.Exists(clauses))
          }
        case other => Left(patterns.refused(other))

  private def regex(f: E_Regex): Either[Fault, Test] =
    f.getArgs.asScala.toList match
      case List(text, pattern) =>
        for
          read <- value(text)
          constant <- constantPattern("REGEX", pattern)
        yield Test.Regex(read, constant)
      case _ =>
        Left(Fault(source.first("REGEX"), "`REGEX` takes no flags: compare with LCASE instead"))

  /** The constant text `expr`, which `java.util.regex` compiles and which does not repeat too often
    * ([[Repetitions]]).
    */
  private def constantPattern(function: String, expr: JenaExpr): Either[Fault, String] =
    def fault(why: String): Fault =
      Fault(source.only(function), s"the pattern of `$function` $why")
    constantText(expr).toRight(fault("is not a constant text")).flatMap { pattern =>
      if pattern.codePointCount(0, pattern.length) > LongestPattern then
        Left(fault(s"is longer than $LongestPattern characters"))
      else
        Try(Pattern.compile(pattern)).toEither.left
          .map(_ => fault("does not compile"))
          .flatMap(_ => Repetitions.refused(pattern).map(fault).toLeft(pattern))
    }

  private def constantText(expr: JenaExpr): Option[String] =
    expr match
      case constant: NodeValue =>
        patterns.term(constant.asNode).toOption.collect { case Term.Text(value) => value }
      case _ => None

  /** A value. */
  private def value(expr: JenaExpr): Either[Fault, Expr] =
    def one(a: JenaExpr)(make: Expr => Expr): Either[Fault, Expr] = value(a).map(make)
    def two(a: JenaExpr, b: JenaExpr)(make: (Expr, Expr) => Expr): Either[Fault, Expr] =
      for
        first <- value(a)
        second <- value(b)
      yield make(first, second)
    expr match
      case variable: ExprVar   => patterns.term(variable.asVar).map(Expr.Of(_))
      case constant: NodeValue => patterns.term(constant.asNode).map(Expr.Of(_))
      case f: E_Add            => two(f.getArg1, f.getArg2)(Expr.Plus(_, _))
      case f: E_Subtract       => two(f.getArg1, f.getArg2)(Expr.Minus(_, _))
      case f: E_StrLowerCase   => one(f.getArg)(Expr.Lower(_))
      case f: E_StrLength      => one(f.getArg)(Expr.Length(_))
      case f: E_StrBefore      => two(f.getArg1, f.getArg2)(Expr.Before(_, _))
      case f: E_StrSubstring   =>
        each(f.getArgs.asScala.toVector)(value).flatMap {
          case Vector(text, from)         => substring(text, from, None)
          case Vector(text, from, length) => substring(text, from, Some(length))
          case _ => Left(Fault(source.only("SUBSTR"), "`SUBSTR` takes two or three arguments"))
        }
      case f: E_StrConcat =>
        each(f.getArgs.asScala.toVector)(value).flatMap { parts =>
          if parts.isEmpty then
            Left(Fault(source.only("CONCAT"), "`CONCAT` takes at least one argument"))
          else Right(Expr.Concat(parts))
        }
      case f: E_StrReplace => replace(f)
      case other           => Left(misplaced(other, "is not a value of a rule"))

  // Below 1, Jena's substring differs from the standard's, and only a constant is known not to be.
  private def substring(text: Expr, from: Expr, length: Option[Expr]): Either[Fault, Expr] =
    Either.cond(
      constantNumber(from).exists(_ >= 1),
      Expr.Sub(text, from, length),
      Fault(source.only("SUBSTR"), "the start of `SUBSTR` is a constant of at least 1")
    )

  private def constantNumber(expr: Expr): Option[Long] =
    def both(a: Expr, b: Expr)(join: (Long, Long) => Long): Option[Long] =
      for
        first <- constantNumber(a)
        second <- constantNumber(b)
      yield join(first, second)
    expr match
      case Expr.Of(Term.Number(value)) => Some(value)
      case Expr.Plus(a, b)             => both(a, b)(_ + _)
      case Expr.Minus(a, b)            => both(a, b)(_ - _)
      case _                           => None

  private def replace(f: E_StrReplace): Either[Fault, Expr] =
    def fault(why: String): Fault = Fault(source.only("REPLACE"), why)
    f.getArgs.asScala.toList match
      case List(text, pattern, by) =>
        for
          read <- value(text)
          constant <- constantPattern("REPLACE", pattern)
          _ <- Either.cond(
            !Pattern.compile(constant).matcher("").matches,
            (),
            fault("the pattern of `REPLACE` matches the empty text")
          )
          _ <- ReplacePattern
            .refused(constant)
            .map { found =>
              val why = "which can match nothing inside a text or changes what the rest means"
              fault(s"the pattern of `REPLACE` has `$found`, $why")
            }
            .toLeft(())
          replacement <- constantText(by)
            .filterNot(found => found.contains('$') || found.contains('\\'))
            .toRight(
              fault("the replacement of `REPLACE` is a constant text without `$` and `\\`")
            )
        yield Expr.Replace(read, constant, replacement)
      case _ => Left(fault("`REPLACE` takes three arguments, and no flags"))

  /** The refusal of what stands where a condition or a value is read: a variable or a constant, or
    * a function or operator by its name. A name the language lacks is wrong wherever it stands;
    * anything else is located only when it is on one line.
    */
  private def misplaced(expr: JenaExpr, why: String): Fault =
    val word = expr match
      case variable: ExprVar => s"?${variable.getVarName}"
      // A text is not shown: it may be long.
      case constant: NodeValue => if constant.isString then "a text" else constant.asUnquotedString
      case custom: E_Function  => RuleVocabulary.shortened(custom.getFunctionIRI)
      case _: E_NotOneOf       => "NOT IN"
      case f: ExprFunction     =>
        Option(f.getOpName).getOrElse {
          f.getFunctionPrintName(SerializationContext()).toUpperCase(Locale.ROOT)
        }
      case other => other.getClass.getSimpleName
    val unlisted = expr match
      case _: ExprFunction => word.headOption.exists(_.isLetter) && !Listed.contains(word)
      case _               => false
    val line = expr match
      case text: NodeValue if text.isString => source.textLine(text.getString)
      case _ if unlisted                    => source.first(word)
      case _                                => source.only(word)
    Fault(line, s"`${cut(word)}` $why")
