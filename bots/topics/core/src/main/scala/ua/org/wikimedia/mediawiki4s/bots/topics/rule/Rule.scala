package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Property
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId

/** Whether a link a rule selects is followed or stopped. */
enum Direction:
  case Follow, Stop

/** A rule: a small closed part of SPARQL that selects links, a `?child` in its `?parent`
  * ([[RuleParser]] reads it).
  *
  * @param where
  *   the clauses of the pattern, in the order they are written; a link is selected when all of them
  *   have one solution
  * @param text
  *   the whole file, as read
  */
final case class Rule(
    name: String,
    direction: Direction,
    reason: String,
    where: Vector[Clause],
    text: String
):

  /** Whether the rule depends on the topic: `?topic` stands anywhere in it. */
  def usesTopic: Boolean = Clause.variables(where).contains(RuleVocabulary.Topic)

  /** The first line of the file that names the property `id` (`P31`) in the pattern, prefixed or as
    * a whole IRI.
    */
  private[topics] def line(id: String): Option[Int] =
    RuleSource(text.stripPrefix("\uFEFF")).property(id)

  /** The Wikidata properties the rule uses (`P301`), which `avoid` refuses. */
  def properties: Set[String] =
    Clause.predicates(where).collect { case Predicate.Direct(property) => property.text }.toSet

/** An end of a triple, or a value in an expression. */
enum Term:
  case Variable(name: String)
  case Item(id: ItemId)
  case Text(value: String)
  case Number(value: Long)

/** What a triple reads from its subject to its object: SPARQL's `/`, `|`, `*` and `+`. */
enum Path:
  case Step(predicate: Predicate)
  case Then(a: Path, b: Path)
  case Or(a: Path, b: Path)

  /** `step` any number of times, at least `least`: 0 for `*`, 1 for `+`. */
  case Repeat(step: Predicate, least: Int)

/** The words of a triple's middle. */
enum Predicate:
  /** `mediawiki:isInCategory`, from a category to a category it is in. */
  case InCategory

  /** `rdfs:label`, from a category to its name: the title with spaces, without the prefix. */
  case Label

  /** `schema:about`, from a category to its Wikidata item. */
  case About

  /** `mediawiki:pages`, from a category to the number of its direct articles. */
  case Pages

  /** `mediawiki:subcategories`, from a category to the number of its visible subcategories. */
  case Subcategories

  /** `wdt:`, a statement between items. */
  case Direct(property: Property)

/** One part of a pattern. */
enum Clause:
  case Triple(s: Term, path: Path, o: Term)
  case Filter(test: Test)

object Clause:

  /** The names of the variables anywhere in `clauses`, `EXISTS` included. */
  private[rule] def variables(clauses: Vector[Clause]): Set[String] =
    all(clauses).flatMap(own).toSet

  /** The names of the variables that the triples of `clauses` themselves bind, which clauses share.
    * A variable that stands only in an `EXISTS` is of that alone.
    */
  private[rule] def shared(clauses: Vector[Clause]): Set[String] =
    clauses.collect { case triple: Clause.Triple => triple }.flatMap(own).toSet

  /** The names of the variables of one clause, those of its `EXISTS` left out. */
  private def own(clause: Clause): Vector[String] = clause match
    case Clause.Triple(s, _, o) => Vector(s, o).collect { case Term.Variable(name) => name }
    case Clause.Filter(test)    => Test.expressions(test).flatMap(Expr.variables)

  /** The names of the variables anywhere in `clauses` that are texts: the objects of a path that
    * ends in `rdfs:label`.
    */
  private[rule] def texts(clauses: Vector[Clause]): Set[String] =
    all(clauses).collect {
      case Clause.Triple(_, path, Term.Variable(name))
          if Path.predicates(path).lastOption.contains(Predicate.Label) =>
        name
    }.toSet

  /** The predicates anywhere in `clauses`, `EXISTS` included. */
  private[rule] def predicates(clauses: Vector[Clause]): Vector[Predicate] =
    all(clauses).flatMap {
      case Clause.Triple(_, path, _) => Path.predicates(path)
      case Clause.Filter(_)          => Vector.empty
    }

  /** `clauses` and the clauses of every `EXISTS` in them, however deep. */
  private def all(clauses: Vector[Clause]): Vector[Clause] =
    clauses.flatMap {
      case filter @ Clause.Filter(test) => filter +: all(Test.existing(test))
      case triple: Clause.Triple        => Vector(triple)
    }

object Path:

  private[rule] def predicates(path: Path): Vector[Predicate] = path match
    case Path.Step(predicate) => Vector(predicate)
    case Path.Then(a, b)      => predicates(a) ++ predicates(b)
    case Path.Or(a, b)        => predicates(a) ++ predicates(b)
    case Path.Repeat(step, _) => Vector(step)

/** How two values are compared. Only numbers have an order. */
enum Comparison(val sign: String):
  case Equal extends Comparison("=")
  case NotEqual extends Comparison("!=")
  case Less extends Comparison("<")
  case LessOrEqual extends Comparison("<=")
  case Greater extends Comparison(">")
  case GreaterOrEqual extends Comparison(">=")

/** A condition of a `FILTER`. */
enum Test:
  case And(a: Test, b: Test)
  case Or(a: Test, b: Test)
  case Not(test: Test)
  case Compare(op: Comparison, a: Expr, b: Expr)

  /** `CONTAINS`. */
  case Contains(text: Expr, part: Expr)

  /** `STRSTARTS`. */
  case Starts(text: Expr, start: Expr)

  /** `STRENDS`. */
  case Ends(text: Expr, end: Expr)

  /** `REGEX` without flags: `pattern` of `java.util.regex` is found anywhere in `text`. */
  case Regex(text: Expr, pattern: String)

  /** `EXISTS`: the clauses have a solution, their variables joining the outer ones by name. */
  case Exists(clauses: Vector[Clause])

object Test:

  /** The expressions `test` compares, those of its `EXISTS` left out. */
  private[rule] def expressions(test: Test): Vector[Expr] = test match
    case Test.And(a, b)            => expressions(a) ++ expressions(b)
    case Test.Or(a, b)             => expressions(a) ++ expressions(b)
    case Test.Not(inner)           => expressions(inner)
    case Test.Compare(_, a, b)     => Vector(a, b)
    case Test.Contains(text, part) => Vector(text, part)
    case Test.Starts(text, start)  => Vector(text, start)
    case Test.Ends(text, end)      => Vector(text, end)
    case Test.Regex(text, _)       => Vector(text)
    case Test.Exists(_)            => Vector.empty

  /** The clauses of the `EXISTS` that stand in `test`, not those within them. */
  private[rule] def existing(test: Test): Vector[Clause] = test match
    case Test.And(a, b)       => existing(a) ++ existing(b)
    case Test.Or(a, b)        => existing(a) ++ existing(b)
    case Test.Not(inner)      => existing(inner)
    case Test.Exists(clauses) => clauses
    case _                    => Vector.empty

/** A value in a `FILTER`. */
enum Expr:
  case Of(term: Term)

  /** `LCASE`. */
  case Lower(text: Expr)

  /** `STRLEN`, in code points. */
  case Length(text: Expr)

  /** `SUBSTR`: from the 1-based code point `from`, `length` of them or all that follow. `from` is
    * made of constants and at least 1.
    */
  case Sub(text: Expr, from: Expr, length: Option[Expr])

  /** `REPLACE` of every match of `pattern` by `by`, which is taken as it is. */
  case Replace(text: Expr, pattern: String, by: String)

  /** `STRBEFORE`: what stands before the first `mark`, the empty text when there is none. */
  case Before(text: Expr, mark: Expr)

  /** `CONCAT`. */
  case Concat(parts: Vector[Expr])
  case Plus(a: Expr, b: Expr)
  case Minus(a: Expr, b: Expr)

object Expr:

  private[rule] def variables(expr: Expr): Vector[String] = expr match
    case Expr.Of(Term.Variable(name)) => Vector(name)
    case Expr.Of(_)                   => Vector.empty
    case Expr.Lower(text)             => variables(text)
    case Expr.Length(text)            => variables(text)
    case Expr.Sub(text, from, length) =>
      variables(text) ++ variables(from) ++ length.toVector.flatMap(variables)
    case Expr.Replace(text, _, _) => variables(text)
    case Expr.Before(text, mark)  => variables(text) ++ variables(mark)
    case Expr.Concat(parts)       => parts.flatMap(variables)
    case Expr.Plus(a, b)          => variables(a) ++ variables(b)
    case Expr.Minus(a, b)         => variables(a) ++ variables(b)

/** Why a rule's file is refused.
  *
  * @param line
  *   the line of the file, the first being 1, when it can be told
  * @param message
  *   what is wrong, with no more of the file than the word at fault
  */
final case class RuleError(rule: String, line: Option[Int], message: String)
