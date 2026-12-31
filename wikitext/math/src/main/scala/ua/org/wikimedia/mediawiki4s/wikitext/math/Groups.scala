package ua.org.wikimedia.mediawiki4s.wikitext.math

import scala.annotation.tailrec

import MathMl.{element, mo, row}
import Tex.*

/** Primes after a part, which TeX writes as its superscript. */
private[math] object Primes:

  /** `TexArray::addPrimeContext` */
  def on(base: MathMl, count: Int, isFunction: Boolean = false): MathMl =
    if count == 0 then base
    else
      val filled = if base.isEmpty then element("mrow", TexClass.Ord)() else base
      val primed = element("msup")(filled, mo(signs(count)))
      if isFunction then row(primed, Literals.ApplyFunction) else primed

  private def signs(count: Int): String =
    ManySigns.getOrElse(count, "&#x2032;".repeat(count))

  private val ManySigns = Map(2 -> "&#x2033;", 3 -> "&#x2034;", 4 -> "&#x2057;")

/** The line of `\not` through a sign. */
private[math] object Negation:

  /** `TexArray::addNot` */
  def through(sign: MathMl): MathMl =
    sign match
      case MathMl.Leaf("mo", attributes, text) =>
        MathMl.Leaf("mo", attributes, s"$text&#x338;")
      case other => other

  /** `MMLParsingUtil::createNot` */
  val alone: MathMl =
    element("mrow", TexClass.Rel)(
      element("mpadded", attributes = Attributes("width" -> "0"))(MathMl.leaf("mtext", "&#x29F8;"))
    )

/** Parts side by side, some of which change others: primes, `\not`, colours (`TexArray.php`). */
private[math] object Groups:

  /** `TexArray::toMMLTree` */
  def write(group: Group, context: Context): MathMl =
    val squashed = if context.squashes then toOneLiteral(group) else None
    val parts = squashNumbers(squashed.fold(group.parts)(Vector(_)))
    val isCurly = group.isCurly && squashed.isEmpty
    val negatesFirst = context.links.isNegated && squashed.isEmpty
    val written = linked(parts, context, negatesFirst).map(writePart(_, context))
    // A declaration as \displaystyle counts as a part of its own beside what it holds for.
    val isStyled = parts.headOption.exists:
      case Declaration(command, argument) => Tex.setsStyle(command) && argument.parts.nonEmpty
      case _                              => false
    if isCurly && (parts.sizeIs > 1 || isStyled) then
      MathMl.Element("mrow", Attributes(MathMl.ClassTag -> TexClass.Ord), written)
    else
      written match
        // A lone operator in braces is a sign like a letter, without the spaces of an operator.
        case first +: others if isCurly && parts.sizeIs == 1 && first.isOperator =>
          MathMl.Row(first.having("lspace", "0").having("rspace", "0") +: others)
        case _ => MathMl.Row(written)

  /** The letters of a group as one name; `None` if a command is among them (`toOneLiteral`). */
  def toOneLiteral(group: Group): Option[Literal] =
    val texts = group.parts.collect { case Literal(text) if !text.contains('\\') => text }
    Option.when(texts.sizeIs == group.parts.size)(Literal(texts.mkString))

  /** Digits side by side as one number, also over a comma in braces, as in `3{,}14`. */
  private def squashNumbers(parts: Vector[Tex]): Vector[Tex] =
    @tailrec def next(at: Int, number: StringBuilder, done: Vector[Tex]): Vector[Tex] =
      def flushed: Vector[Tex] = if number.isEmpty then done else done :+ Literal(number.toString)
      parts.lift(at) match
        case None                                 => flushed
        case Some(Literal(text)) if isDigit(text) => next(at + 1, number.append(text), done)
        case Some(part) if number.nonEmpty && isComma(part) =>
          next(at + 1, number.append(','), done)
        case Some(part) => next(at + 1, StringBuilder(), flushed :+ part)
    next(0, StringBuilder(), Vector.empty)

  private def isDigit(text: String): Boolean =
    text.length == 1 && text.forall(char => char == '.' || (char >= '0' && char <= '9'))

  private def isComma(part: Tex): Boolean =
    part match
      case Group(Literal(",") +: _, true) => true
      case _                              => false

  /** A part with what the parts around it make of it.
    *
    * @param tex
    *   the part as it is written, without the primes that were its superscript; `None` for primes
    *   on nothing
    */
  private final case class Part(
      tex: Option[Tex],
      color: Option[Color],
      primes: Int,
      colors: Map[String, String],
      links: Links,
      isFunction: Boolean
  )

  /** A colour by its `name`, and its `value` when the formula has not defined it. */
  private final case class Color(name: String, value: String)

  /** What the parts before the next one leave for it. */
  private final case class Pending(
      done: Vector[Part],
      colors: Map[String, String],
      color: Option[Color] = None,
      isNegated: Boolean = false,
      primes: Int = 0,
      limitsBase: Option[Tex] = None
  )

  /** `TexArray::linkArgs` */
  private def linked(parts: Vector[Tex], context: Context, negatesFirst: Boolean): Vector[Part] =
    @tailrec def next(at: Int, pending: Pending): Vector[Part] =
      parts.lift(at) match
        case None       => pending.done
        case Some(part) =>
          val (skipped, after) = link(part, at, pending)
          next(at + 1 + skipped, after)

    /** How many parts after this one are used up, and what is left for the others. */
    def link(part: Tex, at: Int, before: Pending): (Int, Pending) =
      val following = parts.lift(at + 1)
      val ownPrimes = primesAbove(part)
      val bare = part match
        case Scripts(base, None, _) if ownPrimes > 0 => base
        case _                                       => part
      val pending = before.copy(limitsBase = None)
      lazy val primesAfter = parts.drop(at + 1).takeWhile(_ == TexWriter.Prime).size
      val sideset = sidesetOperator(bare, following)
      val skipped = if sideset.isDefined then 1 else 0
      if hasLimitsAfter(bare, following) then (skipped, pending.copy(limitsBase = Some(bare)))
      else if isCommand(bare, "\\not") then (skipped, pending.copy(isNegated = true))
      else if pending.done.isEmpty && bare == TexWriter.Prime then
        val primes =
          Part(None, None, 1 + primesAfter, pending.colors, Links.Empty, isFunction = false)
        (primesAfter, pending.copy(done = Vector(primes)))
      else
        val primes = if ownPrimes > 0 then ownPrimes else primesAfter
        val used = skipped + (if ownPrimes > 0 then 0 else primesAfter)
        val primed = if primes > 0 then pending.copy(primes = primes) else pending
        colorDefinition(bare) match
          case Some((name, color)) =>
            (used, primed.copy(colors = primed.colors.updated(name, color)))
          case None =>
            colorChange(bare) match
              case Some(color) => (used, primed.copy(color = color))
              case None        =>
                val isFunction = isNamedFunction(bare)
                val argument = if ownPrimes > 0 then None else following
                val hasArgument = isFunction && argument.exists(_ != TexWriter.Prime)
                val isNegated =
                  primed.isNegated || (negatesFirst && at == 0 && bare == part)
                val links = Links(
                  isNegated = isNegated,
                  hasFunctionArgument = hasArgument,
                  dots = dotsBefore(bare, following, context.isBeforeRight),
                  limitsBase = before.limitsBase,
                  sidesetOperator = sideset
                )
                val linkedPart = Part(
                  Some(withoutPrimes(part, ownPrimes)),
                  primed.color,
                  primed.primes,
                  primed.colors,
                  links,
                  isFunction = isFunction && !hasArgument
                )
                val rest = primed.copy(
                  done = primed.done :+ linkedPart,
                  primes = 0,
                  isNegated = false
                )
                (used, rest)

    next(0, Pending(Vector.empty, context.colors))

  /** `f^\prime` as `f`, `f_x^\prime` as `f_x`. */
  private def withoutPrimes(part: Tex, primes: Int): Tex =
    part match
      case Scripts(base, None, Some(_)) if primes > 0 => base
      case Scripts(base, down, Some(_)) if primes > 0 => Scripts(base, down, None)
      case _                                          => part

  /** How many primes a superscript is, if it is nothing else (`countPrimeSuperscript`). */
  private def primesAbove(part: Tex): Int =
    part match
      case Scripts(_, _, Some(up)) => primesIn(up)
      case _                       => 0

  private def primesIn(tex: Tex): Int =
    tex match
      case Literal(text)   => if text.trim == "\\prime" then 1 else 0
      case Group(parts, _) =>
        val counts = parts.map(primesIn)
        if counts.contains(0) then 0 else counts.sum
      case _ => 0

  private def isCommand(part: Tex, name: String): Boolean =
    part match
      case Literal(text) => text.trim == name
      case _             => false

  /** `checkForSideset`: the operator after `\sideset`. */
  private def sidesetOperator(part: Tex, following: Option[Tex]): Option[Tex] =
    part match
      case Call("\\sideset", _, CallForm.Loose) =>
        following.filter:
          case Literal(_) | Scripts(_, _, _)                  => true
          case Call(_, arguments, _) if arguments.sizeIs == 1 => true
          case Group(_, isCurly)                              => isCurly
          case _                                              => false
      case _ => None

  /** `checkForLimits`: an operator before `\limits_a`. */
  private def hasLimitsAfter(part: Tex, following: Option[Tex]): Boolean =
    val isLimited = following.exists:
      case Scripts(base, _, _) => isCommand(base, "\\limits") || isCommand(base, "\\nolimits")
      case _                   => false
    isLimited && part.commandName
      .flatMap(Commands.of)
      .exists(_.texts.contains(Command.Field.Limits))

  /** `checkForDots`: how high the dots stand, by what follows them. */
  private def dotsBefore(
      part: Tex,
      following: Option[Tex],
      isBeforeRight: Boolean
  ): Option[String] =
    def kindBefore(sign: String): Option[String] =
      Commands.of(sign.trim).flatMap(_.texts.get(Command.Field.DotsBefore))
    def kind(following: Tex): Option[String] =
      following match
        case Literal(text)   => kindBefore(text)
        case Big(command, _) => kindBefore(command)
        case Call(command, arguments, _) if arguments.sizeIs <= MostBeforeDots =>
          kindBefore(command)
        case _ => None
    if !isCommand(part, "\\dots") then None
    else
      following.fold(Option.when(isBeforeRight)("rightdelim")):
        case Scripts(base, _, _) => kind(base)
        case other               => kind(other)

  /** `checkForNamedFctArgs` */
  private def isNamedFunction(part: Tex): Boolean =
    part match
      case Literal(text) =>
        Commands.of(text.trim).exists(_.is(Command.Group.LatexFunction))
      case Call("\\operatorname", _, CallForm.Loose) => true
      case _                                         => false

  /** `parseDefineColorExpression`: the name and the value of a colour that is defined as rgb. */
  private def colorDefinition(part: Tex): Option[(String, String)] =
    part match
      case Literal(DefinedRgb(name, red, green, blue)) =>
        val parts = Vector(red, green, blue).map: share =>
          f"${PhpNumber.rounded(share.toDouble * MaxOfRgb, 0).toInt}%02x"
        Some(name -> parts.mkString("#", "", ""))
      case _ => None

  private val DefinedRgb = """\\definecolor \{(.*?)\}\{rgb\}\{([^,}]*),([^,}]*),([^,}]*)\}""".r

  /** The commands of `Fun1` and `Fun2`. */
  private val MostBeforeDots = 2

  private val MaxOfRgb = 255

  /** `checkForColor`: `Some(None)` for `\pagecolor`, which ends a colour. */
  private def colorChange(part: Tex): Option[Option[Color]] =
    part match
      case literal @ Literal(text) if text.startsWith("\\color") =>
        // PHP takes a colour "0" for none.
        Some(Literals.argumentOf(literal).filter(_ != "0").map(colorOf))
      case Literal(text) if text.startsWith("\\pagecolor") => Some(None)
      case _                                               => None

  /** The names are those of the table, as `Red`. This is looked up once, not for each part. */
  private def colorOf(name: String): Color =
    val known = Commands.of(name.capitalize).flatMap(_.texts.get(Command.Field.Color))
    Color(name, known.getOrElse(name))

  /** `TexArray::renderPlanItem` */
  private def writePart(part: Part, context: Context): MathMl =
    val written = part.tex match
      case None      => element("mrow", TexClass.Ord)()
      case Some(tex) =>
        val whole = tex match
          case Group(Vector(), true) => element("mrow", TexClass.Ord)()
          case _ => TexWriter.write(tex, context.forMember(part.links, part.colors))
        val negatesGroup = tex match
          case Group(parts, _)    => parts.nonEmpty
          case Matrix(_, _, rows) => rows.nonEmpty
          case _                  => false
        if part.links.isNegated && !negatesGroup then Negation.through(whole) else whole
    val primed = Primes.on(written, part.primes, part.isFunction)
    part.color match
      case None                     => primed
      case Some(Color(name, value)) =>
        val color = part.colors.getOrElse(name, value)
        element("mstyle", attributes = Attributes("mathcolor" -> color))(primed)
