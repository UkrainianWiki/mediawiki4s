package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import scala.annotation.tailrec

/** What the parts of a pattern must be for no expression to fail when it runs and no variable to be
  * of no use: every variable of one kind and every constant of the kind its place takes; every
  * variable joined by triples to the link or the topic; and no filter on a variable that no triple
  * binds.
  */
private[rule] final class KindChecker(source: RuleSource):

  private enum Kind(val article: String):
    case Category extends Kind("a category")
    case Item extends Kind("an item")
    case Text extends Kind("a text")
    case Number extends Kind("a number")

  /** The variables that mean the link and the topic: given, and categories. */
  private val Given: Set[String] =
    Set(RuleVocabulary.Child, RuleVocabulary.Parent, RuleVocabulary.Topic)

  def check(where: Vector[Clause]): Either[Fault, Unit] =
    for
      _ <- linked(where)
      kinds <- declared(where, Given.map(_ -> Kind.Category).toMap)
      _ <- joined(where, Given, kinds)
    yield ()

  private def linked(where: Vector[Clause]): Either[Fault, Unit] =
    val link = Clause.Triple(
      Term.Variable(RuleVocabulary.Child),
      Path.Step(Predicate.InCategory),
      Term.Variable(RuleVocabulary.Parent)
    )
    Either.cond(
      where.contains(link),
      (),
      Fault(None, "the pattern lacks `?child mediawiki:isInCategory ?parent`")
    )

  /** `kinds` with those of the variables of every triple, however deep. */
  private def declared(
      clauses: Vector[Clause],
      kinds: Map[String, Kind]
  ): Either[Fault, Map[String, Kind]] =
    clauses.foldLeft[Either[Fault, Map[String, Kind]]](Right(kinds)) { (sofar, clause) =>
      sofar.flatMap { known =>
        clause match
          case Clause.Triple(s, path, o) =>
            for
              ends <- ends(path)
              (from, to) = ends
              first <- of(s, from, known)
              second <- of(o, to, first)
            yield second
          case Clause.Filter(test) => declared(Test.existing(test), known)
      }
    }

  /** `known` with the variable of `term` of `kind`, or `term` checked to be of it. */
  private def of(
      term: Term,
      kind: Kind,
      known: Map[String, Kind]
  ): Either[Fault, Map[String, Kind]] =
    // A constant as a message names it. A text is not shown: it may be long.
    def constant(
        found: Kind,
        word: String,
        line: => Option[Int]
    ): Either[Fault, Map[String, Kind]] =
      Either.cond(
        found == kind,
        known,
        Fault(line, s"`$word` is ${found.article} where ${kind.article} stands")
      )
    def written(found: Kind, word: String): Either[Fault, Map[String, Kind]] =
      constant(found, word, source.only(word))
    term match
      case Term.Variable(name) =>
        known.get(name) match
          case Some(other) if other != kind =>
            val word = s"?$name"
            val message = s"`$word` is used as ${other.article} and as ${kind.article}"
            Left(Fault(source.only(word), message))
          case _ => Right(known.updated(name, kind))
      case Term.Item(id)      => written(Kind.Item, s"wd:${id.text}")
      case Term.Text(value)   => constant(Kind.Text, "a text", source.textLine(value))
      case Term.Number(value) => written(Kind.Number, value.toString)

  /** The kinds a path goes from and to. */
  private def ends(path: Path): Either[Fault, (Kind, Kind)] =
    path match
      case Path.Step(predicate) => Right(ends(predicate))
      case Path.Repeat(step, _) => Right(ends(step))
      case Path.Then(a, b)      =>
        for
          first <- ends(a)
          second <- ends(b)
          (from, middle) = first
          (next, to) = second
          _ <- Either.cond(middle == next, (), cannotJoin(b, middle))
        yield (from, to)
      case Path.Or(a, b) =>
        for
          first <- ends(a)
          second <- ends(b)
          _ <- Either.cond(
            first == second,
            (),
            Fault(source.only("|"), "`|` joins paths between the same kinds")
          )
        yield first

  private def cannotJoin(path: Path, kind: Kind): Fault =
    val word = Path.predicates(path).headOption.fold("/")(name)
    Fault(source.only(word), s"`$word` cannot follow ${kind.article}")

  private def name(predicate: Predicate): String = predicate match
    case Predicate.InCategory       => "mediawiki:isInCategory"
    case Predicate.Label            => "rdfs:label"
    case Predicate.About            => "schema:about"
    case Predicate.Pages            => "mediawiki:pages"
    case Predicate.Subcategories    => "mediawiki:subcategories"
    case Predicate.Direct(property) => s"wdt:${property.text}"

  private def ends(predicate: Predicate): (Kind, Kind) = predicate match
    case Predicate.InCategory                      => (Kind.Category, Kind.Category)
    case Predicate.Label                           => (Kind.Category, Kind.Text)
    case Predicate.About                           => (Kind.Category, Kind.Item)
    case Predicate.Pages | Predicate.Subcategories => (Kind.Category, Kind.Number)
    case Predicate.Direct(_)                       => (Kind.Item, Kind.Item)

  /** Checks one group, `outer` being the variables that are given or bound around it. */
  private def joined(
      clauses: Vector[Clause],
      outer: Set[String],
      kinds: Map[String, Kind]
  ): Either[Fault, Unit] =
    val triples = clauses.collect { case Clause.Triple(s, _, o) =>
      Vector(s, o).collect { case Term.Variable(name) => name }
    }
    val bound = outer ++ triples.flatten
    val reached = reachable(triples, outer)
    for
      _ <- triples.flatten.find(!reached.contains(_)) match
        case Some(name) =>
          val word = s"?$name"
          Left(
            Fault(
              source.only(word),
              s"`$word` is joined by no chain of triples to `?child`, `?parent` or `?topic`"
            )
          )
        case None => Right(())
      _ <- each(clauses.collect { case Clause.Filter(test) => test })(typed(_, bound, kinds))
    yield ()

  @tailrec
  private def reachable(triples: Vector[Vector[String]], from: Set[String]): Set[String] =
    val more = from ++ triples.filter(_.exists(from.contains)).flatten
    if more.size == from.size then from else reachable(triples, more)

  private def typed(test: Test, bound: Set[String], kinds: Map[String, Kind]): Either[Fault, Unit] =
    def both(a: Test, b: Test): Either[Fault, Unit] =
      typed(a, bound, kinds).flatMap(_ => typed(b, bound, kinds))
    def texts(function: String, operands: Expr*): Either[Fault, Unit] =
      each(operands.toVector)(takes(function, _, Kind.Text, bound, kinds)).map(_ => ())
    test match
      case Test.And(a, b)            => both(a, b)
      case Test.Or(a, b)             => both(a, b)
      case Test.Not(inner)           => typed(inner, bound, kinds)
      case Test.Compare(op, a, b)    => compared(op, a, b, bound, kinds)
      case Test.Contains(text, part) => texts("CONTAINS", text, part)
      case Test.Starts(text, start)  => texts("STRSTARTS", text, start)
      case Test.Ends(text, end)      => texts("STRENDS", text, end)
      case Test.Regex(text, _)       => texts("REGEX", text)
      case Test.Exists(clauses)      => joined(clauses, bound, kinds)

  private def compared(
      op: Comparison,
      a: Expr,
      b: Expr,
      bound: Set[String],
      kinds: Map[String, Kind]
  ): Either[Fault, Unit] =
    val ordered = op != Comparison.Equal && op != Comparison.NotEqual
    for
      first <- kind(a, bound, kinds)
      second <- kind(b, bound, kinds)
      _ <-
        if ordered then
          Either.cond(
            first == Kind.Number && second == Kind.Number,
            (),
            Fault(source.only(op.sign), s"`${op.sign}` compares numbers only")
          )
        else
          Either.cond(
            first == second,
            (), {
              val word = variableOf(b).orElse(variableOf(a)).getOrElse(op.sign)
              Fault(
                source.only(op.sign).orElse(source.only(word)),
                s"`$word`: `${op.sign}` compares ${first.article} with ${second.article}"
              )
            }
          )
    yield ()

  private def variableOf(expr: Expr): Option[String] = expr match
    case Expr.Of(Term.Variable(name)) => Some(s"?$name")
    case _                            => None

  /** Checks that `operand` of `function` is of `wanted`. */
  private def takes(
      function: String,
      operand: Expr,
      wanted: Kind,
      bound: Set[String],
      kinds: Map[String, Kind]
  ): Either[Fault, Unit] =
    kind(operand, bound, kinds).flatMap { found =>
      Either.cond(
        found == wanted,
        (), {
          val word = variableOf(operand).getOrElse(function)
          val what = variableOf(operand).fold(found.article)(name => s"`$name`, ${found.article}")
          Fault(
            source.only(function).orElse(source.only(word)),
            s"`$function` takes ${wanted.article}, not $what"
          )
        }
      )
    }

  private def kind(expr: Expr, bound: Set[String], kinds: Map[String, Kind]): Either[Fault, Kind] =
    def all(function: String, wanted: Kind, result: Kind, operands: Expr*): Either[Fault, Kind] =
      each(operands.toVector)(takes(function, _, wanted, bound, kinds)).map(_ => result)
    expr match
      case Expr.Of(Term.Variable(name)) =>
        val word = s"?$name"
        kinds
          .get(name)
          .filter(_ => bound.contains(name))
          .toRight(Fault(source.only(word), s"`$word` is bound by no triple"))
      case Expr.Of(Term.Item(_))        => Right(Kind.Item)
      case Expr.Of(Term.Text(_))        => Right(Kind.Text)
      case Expr.Of(Term.Number(_))      => Right(Kind.Number)
      case Expr.Lower(text)             => all("LCASE", Kind.Text, Kind.Text, text)
      case Expr.Length(text)            => all("STRLEN", Kind.Text, Kind.Number, text)
      case Expr.Sub(text, from, length) =>
        for
          _ <- takes("SUBSTR", text, Kind.Text, bound, kinds)
          result <- all("SUBSTR", Kind.Number, Kind.Text, (from +: length.toVector)*)
        yield result
      case Expr.Replace(text, _, _) => all("REPLACE", Kind.Text, Kind.Text, text)
      case Expr.Before(text, mark)  => all("STRBEFORE", Kind.Text, Kind.Text, text, mark)
      case Expr.Concat(parts)       => all("CONCAT", Kind.Text, Kind.Text, parts*)
      case Expr.Plus(a, b)          => all("+", Kind.Number, Kind.Number, a, b)
      case Expr.Minus(a, b)         => all("-", Kind.Number, Kind.Number, a, b)
