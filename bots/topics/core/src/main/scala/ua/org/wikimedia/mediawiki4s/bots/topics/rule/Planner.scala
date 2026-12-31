package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Facts

/** Puts the clauses of a rule in the order in which they are searched, and makes them ready to run.
  *
  * The order is fixed once: at each step a filter whose variables are all bound, one without
  * `EXISTS` first; else the triple with the most bound ends, and of two such the one that needs the
  * fewest lookups. A triple with one bound end binds the other to each of its values in turn, until
  * the clauses after it have a solution.
  *
  * @param places
  *   the place of each variable in [[Search.values]]
  * @param search
  *   the search of the thread that plans, which walks once what a constant leads to
  * @param paths
  *   the paths over `facts`
  */
private[rule] final class Planner(
    facts: Facts,
    paths: Paths,
    where: Vector[Clause],
    places: Map[String, Int],
    search: Search
):

  private val texts = Clause.texts(where)

  /** Whether the link whose ends and topic a search holds is one that the rule selects. */
  def whole: Condition =
    // Every link fulfils the clause that it is one.
    plan(where.filterNot(_ == Planner.Link), Planner.Given)

  /** `clause`, run when the variables `bound` have their values. */
  private final case class Placed(clause: Clause, bound: Set[String])

  /** Whether `clauses` have a solution, `bound` being the variables bound around them. */
  private def plan(clauses: Vector[Clause], bound: Set[String]): Condition =
    ordered(clauses, bound).foldRight[Condition](_ => true) { (placed, rest) =>
      placed.clause match
        case triple: Clause.Triple => this.triple(triple, placed.bound, rest)
        case Clause.Filter(test)   =>
          val passes =
            Expressions(facts, places, texts, plan(_, placed.bound)).condition(test)
          searching => passes.holds(searching) && rest.holds(searching)
    }

  private def ordered(clauses: Vector[Clause], outer: Set[String]): Vector[Placed] =
    val shared =
      outer ++ clauses.collect { case triple: Clause.Triple => triple }.flatMap(variables)

    // A variable that stands only in an `EXISTS` is of that alone.
    def ready(clause: Clause, bound: Set[String]): Boolean =
      Clause.variables(Vector(clause)).intersect(shared).subsetOf(bound)

    def next(open: Vector[Clause], bound: Set[String]): Clause =
      val filters = open.collect {
        case filter: Clause.Filter if ready(filter, bound) => filter
      }
      filters
        .find(filter => Test.existing(filter.test).isEmpty)
        .orElse(filters.headOption)
        .getOrElse {
          open
            .collect { case triple: Clause.Triple => triple }
            .minBy(triple => (free(triple, bound).size, lookups(triple, bound)))
        }

    @tailrec
    def from(open: Vector[Clause], bound: Set[String], done: Vector[Placed]): Vector[Placed] =
      if open.isEmpty then done
      else
        val clause = next(open, bound)
        val more = clause match
          case triple: Clause.Triple => bound ++ variables(triple)
          case _: Clause.Filter      => bound
        from(open.patch(open.indexOf(clause), Nil, 1), more, done :+ Placed(clause, bound))

    from(clauses, outer, Vector.empty)

  private def variables(triple: Clause.Triple): Vector[String] =
    Vector(triple.s, triple.o).collect { case Term.Variable(name) => name }

  /** The ends of `triple` that have no value yet. */
  private def free(triple: Clause.Triple, bound: Set[String]): Vector[String] =
    variables(triple).filterNot(bound.contains)

  /** About how many values are looked up from the end that is bound, for a comparison only. */
  private def lookups(triple: Clause.Triple, bound: Set[String]): Double =
    triple.s match
      case Term.Variable(name) if !bound.contains(name) =>
        Planner.lookups(triple.path, forward = false)
      case Term.Variable(_) => Planner.lookups(triple.path, forward = true)
      // What a constant leads to is walked once for all the runs.
      case _ => 1

  private enum End:
    case Constant(value: Long)
    case Bound(place: Int)
    case Free(place: Int)

  private def end(term: Term, bound: Set[String]): End = term match
    case Term.Variable(name) if bound.contains(name) => End.Bound(places(name))
    case Term.Variable(name)                         => End.Free(places(name))
    case Term.Item(id)                               => End.Constant(id.value)
    case Term.Number(value)                          => End.Constant(value)
    case Term.Text(value)                            =>
      End.Constant(facts.labelled(value).fold(Search.NoCategory)(_.value))

  private def triple(triple: Clause.Triple, bound: Set[String], rest: Condition): Condition =
    val path = triple.path
    (end(triple.s, bound), end(triple.o, bound)) match
      case (End.Constant(from), to) =>
        known(paths.ends(path, forward = true, from, search), to, rest)
      case (End.Free(place), End.Constant(to)) =>
        known(paths.ends(path, forward = false, to, search), End.Free(place), rest)
      case (End.Bound(place), End.Constant(to)) =>
        val reached = paths.reaching(path, to, search)
        searching => reached.holds(searching.values(place), searching) && rest.holds(searching)
      case (End.Bound(from), End.Bound(to)) =>
        val walk = paths.forwards(path)
        searching =>
          val wanted = searching.values(to)
          walk.exists(searching.values(from), searching, _ == wanted) && rest.holds(searching)
      case (End.Bound(from), End.Free(to)) => each(paths.forwards(path), from, to, rest)
      case (End.Free(to), End.Bound(from)) => each(paths.backwards(path), from, to, rest)
      // The parser has refused such a rule.
      case (End.Free(_), End.Free(_)) =>
        throw IllegalArgumentException("a triple is joined to nothing")

  /** Whether `rest` holds with one of the values that `walk` leads to at the place `to`. */
  private def each(walk: Walk, from: Int, to: Int, rest: Condition): Condition =
    searching =>
      walk.exists(
        searching.values(from),
        searching,
        value =>
          searching.values(to) = value
          rest.holds(searching)
      )

  /** Whether what stands at `wanted` is one of `values`, or can be. */
  private def known(values: LongSet, wanted: End, rest: Condition): Condition =
    wanted match
      case End.Constant(value) =>
        val held = values.contains(value)
        searching => held && rest.holds(searching)
      case End.Bound(place) =>
        searching => values.contains(searching.values(place)) && rest.holds(searching)
      case End.Free(place) =>
        searching =>
          values.exists { value =>
            searching.spend(1)
            searching.values(place) = value
            rest.holds(searching)
          }

private[rule] object Planner:

  /** The variables that have a value before the search. */
  val Given: Set[String] =
    Set(RuleVocabulary.Child, RuleVocabulary.Parent, RuleVocabulary.Topic)

  private val Link: Clause = Clause.Triple(
    Term.Variable(RuleVocabulary.Child),
    Path.Step(Predicate.InCategory),
    Term.Variable(RuleVocabulary.Parent)
  )

  // About how many values one lookup gives. Only which is larger matters.
  private val Few = 3.0
  private val Several = 10.0
  private val Hundreds = 100.0
  private val Thousands = 1e4
  private val Classes = 1e5

  private def lookups(path: Path, forward: Boolean): Double = path match
    case Path.Then(a, b)   => lookups(a, forward) * lookups(b, forward)
    case Path.Or(a, b)     => lookups(a, forward) + lookups(b, forward)
    case Path.Repeat(_, _) => if forward then Hundreds else Classes
    case Path.Step(step)   =>
      step match
        case Predicate.InCategory                      => if forward then Few else Several
        case Predicate.Label | Predicate.About         => 1
        case Predicate.Pages | Predicate.Subcategories => if forward then 1 else Thousands
        case Predicate.Direct(_)                       => if forward then Few else Hundreds
