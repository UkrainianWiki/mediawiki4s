package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicInteger

import scala.annotation.tailrec
import scala.collection.concurrent.TrieMap
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes.lowered

/** Compares parts of a style sheet with a grammar and finds the way to read them that css-sanitizer
  * finds first.
  *
  * A grammar becomes a machine of states, each made when it is first needed. A match goes back to
  * its last choice where it cannot go on, as css-sanitizer does, but is never twice in one state at
  * one place, so that it takes no more steps than there are states for each part.
  */
final private[styles] class ValueMatcher(types: String => Option[ValueGrammar]):

  import ValueGrammar.*
  import ValueMatcher.*

  private val insides = IdentityHashMap[Inside, Program]()

  /** The machine for `grammar`. */
  def program(grammar: ValueGrammar): Program = Program(compiled(grammar, Done))

  /** `parts` with the white space that means something told from the rest, `None` when they are not
    * as `program` wants them.
    */
  def matched(program: Program, parts: Vector[CssPart], how: How): Option[Vector[CssPart]] =
    Run(how).whole(program, parts).map(found => marked(parts, found))

  private def marked(parts: Vector[CssPart], found: List[Found]): Vector[CssPart] =
    val spaces = found.collect { case Found.Space(at) => at }.toSet
    val ranges = found.collect { case Found.Range(at, length) => at -> length }.toMap
    def of(parts: Vector[CssPart]): Vector[CssPart] = parts.map:
      case CssPart.Group(open, inside) => CssPart.Group(open, of(inside))
      case CssPart.One(token)          =>
        if token.kind == CssKind.Space then
          CssPart.One(token.copy(isSignificant = spaces(token.at)))
        else CssPart.One(token.copy(rangeLength = ranges.getOrElse(token.at, token.rangeLength)))
    of(parts)

  /** The machine for what stands in brackets, one for each place in the table. */
  private def insideOf(group: Inside): Program = insides.synchronized:
    insides.computeIfAbsent(group, one => program(one.part))

  /** The first state of the machine that reads `grammar` and then goes on to `next`. */
  private def compiled(grammar: ValueGrammar, next: => State): State = grammar match
    case Word(words)       => Take(Leaf.Word(words), next)
    case Mark(marks)       => Take(Leaf.Mark(marks), next)
    case group: Inside     => Take(Leaf.Brackets(group.open, group.names, insideOf(group)), next)
    case Named(name)       => types(name).fold(Take(Leaf.Named(name), next))(compiled(_, next))
    case Choice(parts)     => Fork(parts.map(compiled(_, next)))
    case InTurn(parts)     => inTurn(parts, next)
    case WithCommas(parts) => Listed(parts, next).start
    case AnyOrder(parts, isAll) => Group(parts, isAll, next).without(Set.empty)
    case repeated: Repeated     => Loop(repeated, next).after(0)

  private def inTurn(parts: Vector[ValueGrammar], next: => State): State = parts match
    case first +: rest => compiled(first, inTurn(rest, next))
    case _             => next

  /** `a || b` and `a && b`: a state for each set of the parts that were taken. */
  final private class Group(parts: Vector[ValueGrammar], isAll: Boolean, next: => State):
    private val states = TrieMap.empty[Set[Int], State]

    def without(taken: Set[Int]): State =
      if taken.size == parts.length then next
      else
        states.getOrElseUpdate(
          taken,
          Fork:
            val rest = parts.indices.toVector.filterNot(taken)
            val isEnd = !isAll && taken.nonEmpty
            rest.map(n => compiled(parts(n), without(taken + n))) ++ Option.when(isEnd)(next)
        )

  /** `a?`, `a*`, `a#{2,3}`: a state for each number of times that still tells anything. */
  final private class Loop(of: Repeated, next: => State):
    private val states = TrieMap.empty[Int, State]

    /** After `times` of them. */
    def after(times: Int): State =
      // The first differs from all others by the comma.
      val count = if of.most.isEmpty then math.min(times, math.max(of.least, 1)) else times
      states.getOrElseUpdate(
        count,
        Fork:
          Option.when(of.most.forall(count < _))(another(count)).toVector ++
            Option.when(count >= of.least)(next)
      )

    private def another(count: Int): State =
      if of.hasCommas && count > 0 then Comma(compiled(of.part, after(count + 1)))
      else compiled(of.part, after(count + 1))

  /** `a , b`: once no comma follows a part, all others must be such as may be left out. */
  final private class Listed(parts: Vector[ValueGrammar], next: => State):
    def start: State = at(0, hasComma = false)

    private def at(n: Int, hasComma: Boolean): State =
      if n == parts.length then if hasComma then BeforeComma(next) else next
      else
        def after = AfterComma(at(n + 1, hasComma = true), rest(n + 1))
        present(parts(n)) match
          case None       => compiled(parts(n), after)
          case Some(part) => Fork(Vector(compiled(part, after), at(n + 1, hasComma)))

    private def rest(n: Int): State =
      if parts.drop(n).forall(present(_).isDefined) then next else Never

  /** `part` as it is when it is there, `None` when it may not be left out. */
  @tailrec private def present(part: ValueGrammar): Option[ValueGrammar] = part match
    case Repeated(one, 0, most, commas) => Some(Repeated(one, 1, most, commas))
    case Named(name)                    =>
      types(name) match
        case Some(grammar) => present(grammar)
        case None          => None
    case _ => None

  // --- a match ---

  /** One match, which reads what stands in brackets once for each grammar. */
  final private class Run(how: How):

    private val known = mutable.HashMap.empty[(Program, Int), Option[List[Found]]]

    def whole(program: Program, parts: Vector[CssPart]): Option[List[Found]] =
      val seen = mutable.HashSet.empty[Long]
      @tailrec def go(ways: List[Way]): Option[List[Found]] = ways match
        case Nil                             => None
        case Way(state, at, found) :: others =>
          if !seen.add((state.id.toLong << Integer.SIZE) | at) then go(others)
          else
            state match
              case Done if at == parts.length => Some(found)
              case Done | Never               => go(others)
              case fork: Fork                 =>
                go(fork.all.foldRight(others)((one, so) => Way(one, at, found) :: so))
              case take: Take =>
                taken(take.leaf, parts, at) match
                  case Some(Taken(end, more)) => go(Way(take.next, end, more ::: found) :: others)
                  case None                   => go(others)
              case fork: AfterComma =>
                val isComma = parts.lift(at).exists(_.is(CssKind.Comma))
                val way = if isComma then Way(fork.yes, next(parts, at), found)
                else Way(fork.no, at, found)
                go(way :: others)
              case comma: Comma =>
                val end = afterSpaces(parts, at)
                if !parts.lift(end).exists(_.is(CssKind.Comma)) then go(others)
                else go(Way(comma.next, afterSpaces(parts, end + 1), found) :: others)
              case back: BeforeComma =>
                go(
                  Way(back.next, parts.lastIndexWhere(_.is(CssKind.Comma), at - 1), found) :: others
                )
      go(List(Way(program.start, if how.skipsSpace then afterSpaces(parts, 0) else 0, Nil)))

    private def next(parts: Vector[CssPart], at: Int): Int =
      if how.skipsSpace then afterSpaces(parts, at + 1) else at + 1

    @tailrec private def afterSpaces(parts: Vector[CssPart], at: Int): Int =
      if at < parts.length && parts(at).isSpace then afterSpaces(parts, at + 1) else at

    private def taken(leaf: Leaf, parts: Vector[CssPart], at: Int): Option[Taken] = leaf match
      case Leaf.Word(words) =>
        token(parts, at)(one => one.kind == CssKind.Ident && words(lower(one)))
      case Leaf.Mark(marks) =>
        token(parts, at)(one => one.kind == CssKind.Delim && marks(one.value))
      case Leaf.Brackets(open, names, program) =>
        inBrackets(parts, at)(
          one => one.kind == open && (names.isEmpty || names(lower(one))),
          program
        )
      case Leaf.Named("any-space") => Some(Taken(afterSpaces(parts, at), Nil))
      case Leaf.Named("space")     => space(parts, at)
      case Leaf.Named("no-space")  =>
        Option.unless(at > 0 && parts(at - 1).isSpace)(Taken(at, Nil))
      case Leaf.Named("urange")      => range(parts, at)
      case Leaf.Named("declaration") =>
        val end = endOfAnything(parts, at)
        Option.when(end > at && how.isDeclaration(parts.slice(at, end)))(Taken(end, Nil))
      case Leaf.Named(name) =>
        val (kind, of) = name.span(_ != ':')
        if kind == "url" then url(of.drop(1), parts, at)
        else token(parts, at)(CssTypes.isOf(kind, of.drop(1), _, how.isAllowed))

    private def lower(token: CssToken): String = lowered(token.value)

    private def token(parts: Vector[CssPart], at: Int)(isIt: CssToken => Boolean): Option[Taken] =
      parts.lift(at) match
        case Some(CssPart.One(one)) if isIt(one) => Some(Taken(next(parts, at), Nil))
        case _                                   => None

    private def inBrackets(parts: Vector[CssPart], at: Int)(
        isIt: CssToken => Boolean,
        program: Program
    ): Option[Taken] =
      parts.lift(at) match
        case Some(CssPart.Group(open, inside)) if isIt(open) =>
          known
            .getOrElseUpdate((program, open.at), whole(program, inside))
            .map(Taken(next(parts, at), _))
        case _ => None

    /** White space that means something, also when it was passed over before. */
    private def space(parts: Vector[CssPart], at: Int): Option[Taken] =
      val end = afterSpaces(parts, at)
      val first = if end > at then at else if how.skipsSpace then at - 1 else parts.length
      parts.lift(first).filter(_.isSpace).map(one => Taken(end, List(Found.Space(one.first.at))))

    /** `url(…)`, or `url` or `src` with a text. */
    private def url(kind: String, parts: Vector[CssPart], at: Int): Option[Taken] =
      val address = parts.lift(at) match
        case Some(CssPart.One(one)) if one.kind == CssKind.Url => Some(one.value)
        case Some(CssPart.Group(open, inside))
            if open.kind == CssKind.Function && Set("url", "src")(lower(open)) =>
          val held = if how.skipsSpace then inside.filterNot(_.isSpace) else inside
          held match
            // PHP takes an empty text and "0" for none.
            case Vector(CssPart.One(one)) if one.kind == CssKind.Text =>
              Some(one.value).filterNot(Set("", "0"))
            case _ => None
        case _ => None
      address.filter(how.isAllowed(kind, _)).map(_ => Taken(next(parts, at), Nil))

    /** A range of characters, `U+0-7F`, which is several tokens (`UrangeMatcher`). */
    private def range(parts: Vector[CssPart], at: Int): Option[Taken] =
      val tokens = parts
        .slice(at, at + MostInRange)
        .takeWhile(part => !part.isSpace)
        .collect { case CssPart.One(token) => token }
      tokens.indices.reverseIterator
        .find(n => CssTypes.isRange(tokens.take(n + 1).map(_.text).mkString))
        .map: n =>
          val end = next(parts, at + n)
          Taken(end, List(Found.Range(tokens.head.at, end - at)))

    /** Where what may stand anywhere ends (`AnythingMatcher`). */
    @tailrec private def endOfAnything(parts: Vector[CssPart], at: Int): Int =
      if parts.lift(at).exists(isAnything) then endOfAnything(parts, next(parts, at)) else at

    private def isAnything(part: CssPart): Boolean = part match
      case CssPart.One(token)       => !NotAnything(token.kind)
      case CssPart.Group(_, inside) => inside.forall(isAnything)

private[styles] object ValueMatcher:

  /** What a match asks of the style sheet's rules.
    *
    * @param skipsSpace
    *   whether white space may stand between any two parts
    * @param isAllowed
    *   whether a kind of address may be the one given
    * @param isDeclaration
    *   whether parts are a declaration that is let through
    */
  final case class How(
      skipsSpace: Boolean,
      isAllowed: (String, String) => Boolean,
      isDeclaration: Vector[CssPart] => Boolean = _ => false
  )

  /** A machine by its first state. */
  final class Program private[ValueMatcher] (first: => State):
    lazy val start: State = first

  private val ids = AtomicInteger()

  /** One step of a machine. */
  sealed abstract private[ValueMatcher] class State:
    val id: Int = ids.getAndIncrement()

  /** The end of the machine: the match holds when nothing is left. */
  private object Done extends State

  /** Where no way leads on. */
  private object Never extends State

  /** Takes the part here when it is as `leaf` says. */
  final private class Take(val leaf: Leaf, following: => State) extends State:
    lazy val next: State = following

  /** Goes on in the first of `ways` that leads to the end. */
  final private class Fork(ways: => Vector[State]) extends State:
    lazy val all: Vector[State] = ways

  /** Goes on in `present` after a comma, else in `absent`. */
  final private class AfterComma(present: => State, absent: => State) extends State:
    lazy val yes: State = present
    lazy val no: State = absent

  /** After white space that may stand before a comma, the comma, and white space again. */
  final private class Comma(following: => State) extends State:
    lazy val next: State = following

  /** Goes back to before the comma that was just read. */
  final private class BeforeComma(following: => State) extends State:
    lazy val next: State = following

  /** What a state takes. */
  private enum Leaf:
    case Word(words: Set[String])
    case Mark(marks: Set[String])
    case Named(name: String)
    case Brackets(open: CssKind, names: Set[String], program: Program)

  /** What a match found out about the token `at`. */
  private enum Found:
    case Space(at: Int)
    case Range(at: Int, length: Int)

  final private case class Taken(end: Int, found: List[Found])
  final private case class Way(state: State, at: Int, found: List[Found])

  /** `u`, `+`, a name and six `?`. */
  private val MostInRange = 9

  private val NotAnything = Set(
    CssKind.BadText,
    CssKind.BadUrl,
    CssKind.BadNumber,
    CssKind.RoundClose,
    CssKind.CurlyClose,
    CssKind.SquareClose,
    CssKind.End
  )
