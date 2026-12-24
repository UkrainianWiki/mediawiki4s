package ua.org.wikimedia.mediawiki4s.bots.topics.rule

/** Which of two rules has all the other's conditions and more, however their variables are named
  * and in whatever order their clauses stand.
  *
  * A condition is a clause of the pattern, a triple or a `FILTER`, taken as it is written. A rule
  * has more when, beside all the other's clauses, it has one that the other lacks, or one variable
  * where the other has two. What a clause means is not looked into, so these are not more, but
  * other conditions:
  *
  *   - `FILTER(a && b)` where the other has `FILTER(a)`, or `FILTER(a)` and `FILTER(b)`;
  *   - operands the other way round: `?a = ?b` and `?b = ?a`;
  *   - a constant in the place of a variable: `schema:about wd:Q5` and `schema:about ?i`;
  *   - a stronger test, such as `?n > 5` where the other has `?n > 3`, a longer path or a longer
  *     `EXISTS`.
  *
  * Two such rules of different directions leave a link they both select stopped and contested. So
  * do two whose conditions are so many and so alike that comparing them takes more than
  * [[Specificity.MostSteps]] steps: neither then counts as having more.
  */
private[topics] object Specificity:

  /** The most pairs of parts of two rules that are held against each other to compare them: a part
    * of a second, and far more than rules a person writes need.
    */
  val MostSteps: Int = 200000

  /** Whether `rule` has all the conditions of `than` and more, which is told within [[MostSteps]];
    * `false` when it is not.
    */
  def stricter(rule: Rule, than: Rule): Boolean =
    val steps = Steps(MostSteps)
    // An answer that the steps ran out on may be wrong either way.
    covers(than, rule, steps) && !covers(rule, than, steps) && !steps.spent

  /** Counts down the steps that are left. */
  private final class Steps(most: Int):
    // One comparison is one thread's, and its search is too branched to hand a number through.
    private var left = most // scalafix:ok DisableSyntax.var

    /** Whether more steps were asked for than there were. */
    def spent: Boolean = left < 0

    /** Takes a step; `false` when none is left. */
    def take(): Boolean =
      if left >= 0 then left -= 1
      !spent

  /** What a variable of the general rule is called in the specific one. */
  private type Renaming = Map[String, String]

  /** Whether some renaming of the variables of `general` makes each of its clauses a clause of
    * `specific`. `?child`, `?parent` and `?topic` keep their names; two variables may be renamed to
    * one. A variable that stands only in an `EXISTS` is renamed to such a variable and to one that
    * no other of them is renamed to, since it asks for any value. It ends soon, with any answer,
    * once `steps` are spent.
    */
  private def covers(general: Rule, specific: Rule, steps: Steps): Boolean =
    val matching = Matching(outer(general), outer(specific), steps)
    // The search below tries every pairing of clauses that are alike, so many of them spend the
    // steps; a clause that nothing matches, the usual case, is found before it.
    def matched(clause: Clause): Boolean =
      specific.where.exists(matching.unify(clause, _, Map.empty).nonEmpty)
    general.where.forall(matched) && general.where
      .foldLeft(LazyList(Map.empty[String, String])) { (renamings, clause) =>
        for
          renaming <- renamings
          other <- specific.where.to(LazyList)
          extended <- matching.unify(clause, other, renaming)
        yield
          // A variable of an `EXISTS` is of that filter alone.
          extended.filter((name, _) => matching.outer(name))
      }
      .nonEmpty

  /** The variables that have one value for the whole pattern. */
  private def outer(rule: Rule): Set[String] =
    Planner.Given ++ Clause.variables(rule.where.collect { case triple: Clause.Triple => triple })

  private final class Matching(val outer: Set[String], otherOuter: Set[String], steps: Steps):

    /** The renamings, each `renaming` and more, that make `general` read as `specific`. The trees
      * are compared node by node, but the clauses of an `EXISTS` as a set.
      */
    def unify(general: Any, specific: Any, renaming: Renaming): LazyList[Renaming] =
      if steps.take() then unified(general, specific, renaming) else LazyList.empty

    private def unified(general: Any, specific: Any, renaming: Renaming): LazyList[Renaming] =
      (general, specific) match
        case (Term.Variable(name), Term.Variable(other)) =>
          bound(name, other, renaming).to(LazyList)
        case (Test.Exists(clauses), Test.Exists(others)) => same(clauses, others, renaming)
        case (items: Seq[?], others: Seq[?])             =>
          if items.length == others.length then all(items.zip(others), renaming)
          else LazyList.empty
        case (node: Product, other: Product) if node.productArity > 0 =>
          if node.getClass == other.getClass then
            all(node.productIterator.zip(other.productIterator).toSeq, renaming)
          else LazyList.empty
        case _ => if general == specific then LazyList(renaming) else LazyList.empty

    private def all(pairs: Seq[(Any, Any)], renaming: Renaming): LazyList[Renaming] =
      pairs.foldLeft(LazyList(renaming)) { case (renamings, (general, specific)) =>
        for
          so <- renamings
          extended <- unify(general, specific, so)
        yield extended
      }

    /** The renamings under which `general` and `specific` are the same set of clauses. */
    private def same(
        general: Vector[Clause],
        specific: Vector[Clause],
        renaming: Renaming
    ): LazyList[Renaming] =
      general
        .foldLeft(LazyList(renaming)) { (renamings, clause) =>
          for
            so <- renamings
            other <- specific.to(LazyList)
            extended <- unify(clause, other, so)
          yield extended
        }
        .filter { so =>
          specific.forall(other => general.exists(unify(_, other, so).contains(so)))
        }

    private def bound(name: String, other: String, renaming: Renaming): Option[Renaming] =
      if Planner.Given(name) then Option.when(name == other)(renaming)
      else
        renaming.get(name) match
          case Some(renamed) => Option.when(renamed == other)(renaming)
          case None          =>
            val fits =
              if outer(name) then otherOuter(other)
              else !otherOuter(other) && !renaming.values.exists(_ == other)
            Option.when(fits)(renaming.updated(name, other))
