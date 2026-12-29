package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes.lowered

/** A token, or what stands in brackets or in a function, with its own parts. */
private[styles] enum CssPart:
  case One(token: CssToken)

  /** `open` is the bracket or the function's name; the bracket at its end may be missing. */
  case Group(open: CssToken, inside: Vector[CssPart])

  /** The token with which it begins. */
  def first: CssToken = this match
    case One(token)     => token
    case Group(open, _) => open

  def isSpace: Boolean = is(CssKind.Space)

  /** Whether it is a token of `kind`. */
  def is(kind: CssKind): Boolean = this match
    case One(token)  => token.kind == kind
    case Group(_, _) => false

private[styles] object CssPart:

  /** The tokens of `parts` in order, each bracket closed. */
  def tokens(parts: Vector[CssPart]): Vector[CssToken] =
    val out = Vector.newBuilder[CssToken]
    def add(parts: Vector[CssPart]): Unit = parts.foreach:
      case One(token)          => out += token
      case Group(open, inside) =>
        out += open
        add(inside)
        out += CssToken(closing(open.kind))
    add(parts)
    out.result()

  def closing(open: CssKind): CssKind = open match
    case CssKind.SquareOpen => CssKind.SquareClose
    case CssKind.CurlyOpen  => CssKind.CurlyClose
    case _                  => CssKind.RoundClose

/** A rule of a style sheet: what stands before its block, and the block's parts. */
private[styles] enum CssRule:

  /** `@media … { … }`, or without a block `@namespace …;`. */
  case At(
      name: CssToken,
      prelude: Vector[CssPart],
      block: Option[Vector[CssPart]],
      blockPlace: CssPlace = CssPlace.Nowhere
  )

  /** `a > b { … }`; `place` is that of its first token. */
  case Style(place: CssPlace, prelude: Vector[CssPart], block: Vector[CssPart])

/** `name: value`, without the white space around the value and the `!important` after it. */
final private[styles] case class Declaration(
    name: CssToken,
    value: Vector[CssPart],
    isImportant: Boolean
)

/** Reads the rules of a style sheet as css-sanitizer does (`Parser`), which reads a block again
  * when it knows what may stand in it. What is wrong goes to `errors`.
  */
final private[styles] class CssTree(errors: mutable.Buffer[StyleError]):

  import CssKind.*
  import CssPart.*
  import CssTree.*

  /** The rules of the whole style sheet `css`. */
  def sheet(css: String): Vector[CssRule] =
    val read = CssTokens.of(css)
    val (parts, isCut, found) = Grouping(read.tokens).all
    val (before, after) = read.errors.partition((at, _) => at <= isCut.getOrElse(Int.MaxValue))
    errors ++= before.map((_, error) => error) ++ found ++ after.map((_, error) => error)
    rules(parts, isTop = true, read.tokens.last.place)

  /** The rules in the block of another rule. */
  def rules(block: Vector[CssPart]): Vector[CssRule] = rules(block, isTop = false, CssPlace.Nowhere)

  private def rules(parts: Vector[CssPart], isTop: Boolean, end: CssPlace): Vector[CssRule] =
    @tailrec def from(at: Int, so: Vector[CssRule]): Vector[CssRule] =
      if at >= parts.length || parts(at).is(End) then so
      else
        parts(at) match
          case One(token) if token.kind == Space => from(at + 1, so)
          case One(token) if isTop && (token.kind == CommentOpen || token.kind == CommentClose) =>
            from(at + 1, so)
          case One(token) if token.kind == AtKeyword =>
            val (rule, next) = atRule(parts, at, token, end)
            from(next, so :+ rule)
          case first =>
            val block = parts.indexWhere(isBlock, at)
            if block < 0 then
              if !endsCut(parts) then errors += StyleError("unexpected-eof-in-rule", end)
              so
            else
              val rule =
                CssRule.Style(first.first.place, parts.slice(at, block), blockOf(parts(block)))
              from(block + 1, so :+ rule)
    from(0, Vector.empty)

  /** The rule whose `@name` is at `at`, and where the next one begins. */
  private def atRule(
      parts: Vector[CssPart],
      at: Int,
      name: CssToken,
      end: CssPlace
  ): (CssRule.At, Int) =
    val last = parts.indexWhere(part => isBlock(part) || part.is(Semicolon), at)
    if last < 0 then
      if !endsCut(parts) then errors += StyleError("unexpected-eof-in-rule", end)
      (CssRule.At(name, parts.drop(at + 1), None), parts.length)
    else
      val block = Option.when(isBlock(parts(last)))(blockOf(parts(last)))
      (CssRule.At(name, parts.slice(at + 1, last), block, parts(last).first.place), last + 1)

  /** The declarations in a block, where other rules may not stand. */
  def declarations(block: Vector[CssPart]): Vector[Declaration] =
    declarationsAndRules(block, hasRules = false).collect { case one: Declaration => one }

  /** The declarations and the rules in the block of `@page`. */
  def declarationsAndRules(block: Vector[CssPart]): Vector[Declaration | CssRule.At] =
    declarationsAndRules(block, hasRules = true)

  private def declarationsAndRules(
      parts: Vector[CssPart],
      hasRules: Boolean
  ): Vector[Declaration | CssRule.At] =
    @tailrec def from(
        at: Int,
        so: Vector[Declaration | CssRule.At]
    ): Vector[Declaration | CssRule.At] =
      if at >= parts.length || parts(at).is(End) then so
      else
        parts(at) match
          case One(token) if token.kind == Space || token.kind == Semicolon => from(at + 1, so)
          case One(token) if token.kind == AtKeyword                        =>
            if !hasRules then errors += StyleError(Unexpected, token.place)
            val (rule, next) = atRule(parts, at, token, CssPlace.Nowhere)
            from(next, if hasRules then so :+ rule else so)
          case first =>
            val found = parts.indexWhere(_.is(Semicolon), at)
            val end = if found < 0 then parts.length else found
            first match
              case One(token) if token.kind == Ident =>
                val place = if found < 0 then CssPlace.Nowhere else parts(found).first.place
                from(end + 1, so ++ declaration(token, parts.slice(at + 1, end), place))
              case _ =>
                errors += StyleError(Unexpected, first.first.place)
                from(end + 1, so)
    from(0, Vector.empty)

  private def declaration(
      name: CssToken,
      rest: Vector[CssPart],
      end: CssPlace
  ): Option[Declaration] =
    val colon = rest.dropWhile(_.isSpace)
    if !colon.headOption.exists(_.is(Colon)) then
      errors += StyleError("expected-colon", colon.headOption.fold(end)(_.first.place))
      None
    else
      val value = colon.drop(1).dropWhile(_.isSpace)
      val important = value.lastIndexWhere(!_.isSpace)
      val mark = value.lastIndexWhere(!_.isSpace, important - 1)
      val isImportant = mark >= 0 && isMark(value(mark)) && isWord(value(important))
      val kept = if isImportant then value.take(mark) else value
      Some(Declaration(name, kept.take(kept.lastIndexWhere(!_.isSpace) + 1), isImportant))

  private def isMark(part: CssPart): Boolean = part match
    case One(token) => token.is("!")
    case _          => false

  private def isWord(part: CssPart): Boolean = part match
    case One(token) => token.kind == Ident && lowered(token.value) == "important"
    case _          => false

private[styles] object CssTree:

  /** The parts of `text`, `None` when anything is wrong with it. */
  def parts(text: String): Option[Vector[CssPart]] =
    val read = CssTokens.of(text)
    val (parts, _, errors) = Grouping(read.tokens).all
    Option.when(read.errors.isEmpty && errors.isEmpty)(parts)

  /** `parts` alone as a declaration, `None` when they are none. */
  def declaration(parts: Vector[CssPart]): Option[Declaration] =
    parts.dropWhile(_.isSpace) match
      case CssPart.One(token) +: rest if token.kind == CssKind.Ident =>
        CssTree(mutable.ArrayBuffer.empty).declaration(token, rest, CssPlace.Nowhere)
      case _ => None

  import CssKind.*
  import CssPart.*

  /** `Parser::CV_DEPTH_LIMIT` */
  private val MostNested = 100

  private val Unexpected = "unexpected-token-in-declaration-list"

  private def isBlock(part: CssPart): Boolean = part match
    case Group(open, _) => open.kind == CurlyOpen
    case One(_)         => false

  private def blockOf(part: CssPart): Vector[CssPart] = part match
    case Group(_, inside) => inside
    case One(_)           => Vector.empty

  /** Whether `parts` end where the sheet was given up for its many brackets. */
  @tailrec private def endsCut(parts: Vector[CssPart]): Boolean = parts.lastOption match
    case Some(Group(_, inside)) => endsCut(inside)
    case Some(One(token))       => token.kind == End
    case None                   => false

  /** Puts `tokens` in their brackets. Those deeper than `MostNested`, and all after them, are left
    * out; the block of a rule at the top does not count.
    */
  final private class Grouping(tokens: Vector[CssToken]):

    private val errors = Vector.newBuilder[StyleError]
    private var at = 0 // scalafix:ok DisableSyntax.var
    private var cut = Option.empty[Int] // scalafix:ok DisableSyntax.var

    /** The parts, the token at which it gave up and what is wrong. */
    def all: (Vector[CssPart], Option[Int], Vector[StyleError]) =
      val parts = inside(End, 1)
      (parts, cut, errors.result())

    /** The parts from `at` to the bracket `close` of this depth, or to the end of the sheet. */
    private def inside(close: CssKind, depth: Int): Vector[CssPart] =
      val parts = Vector.newBuilder[CssPart]
      @tailrec def next(): Unit =
        val token = tokens(at)
        if token.kind == close then ()
        else if token.kind != End then
          val isBlock = close == End && token.kind == CurlyOpen
          parts += part(token, if isBlock then 0 else depth)
          at = math.min(at + 1, tokens.length - 1)
          next()
      next()
      parts.result()

    private def part(token: CssToken, depth: Int): CssPart =
      if depth > MostNested then
        errors += StyleError("recursion-depth-exceeded", token.place)
        cut = Some(at)
        at = tokens.length - 1
        One(CssToken(End, place = token.place))
      else
        token.kind match
          case Function | RoundOpen | SquareOpen | CurlyOpen =>
            at += 1
            val group = Group(token, inside(closing(token.kind), depth + 1))
            if tokens(at).kind == End && cut.isEmpty then
              val where = if token.kind == Function then "function" else "block"
              errors += StyleError(s"unexpected-eof-in-$where", tokens(at).place)
            group
          case _ => One(token)
