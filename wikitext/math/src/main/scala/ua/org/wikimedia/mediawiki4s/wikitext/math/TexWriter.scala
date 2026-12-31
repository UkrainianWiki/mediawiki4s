package ua.org.wikimedia.mediawiki4s.wikitext.math

import MathMl.{element, mo, row}
import Tex.*

/** Writes a formula that was read as MathML, as the extension Math does (`toMMLTree`). What each
  * command writes is in [[Functions]], a letter or a sign in [[Literals]], parts side by side in
  * [[Groups]] and an environment in [[Matrices]].
  */
private[math] object TexWriter:

  def write(tex: Tex): MathMl = write(tex, Context())

  def write(tex: Tex, context: Context): MathMl =
    tex match
      case literal @ Literal(_)           => Literals.write(literal, context)
      case group @ Group(_, _)            => Groups.write(group, context)
      case scripts @ Scripts(_, _, _)     => writeScripts(scripts, context)
      case matrix @ Matrix(_, _, _)       => Matrices.write(matrix, context)
      case call @ Call(_, _, _)           => Functions.write(call, context)
      case big @ Big(_, _)                => Boxes.big(big)
      case Box(_, words)                  => Boxes.words(words)
      case Fenced(left, right, inner)     => fenced(left, right, inner, context)
      case infix @ Infix(_, _, _)         => writeInfix(infix, context)
      case Declaration(command, argument) => declared(command, argument, context)

  /** `child`, an argument, in its context (`renderChild`). */
  def argument(child: Tex, context: Context): MathMl =
    child match
      // An argument that is only an apostrophe, as in a^', is ^\prime on nothing.
      case Prime => Primes.on(element("mrow", TexClass.Ord)(), 1)
      case _     => write(child, context)

  val Prime: Tex = Literal("'")

  /** The style of argument `index` of `command` (`macroArgStyle`). */
  def argumentStyle(command: String, index: Int, style: MathStyle): MathStyle =
    Commands
      .of(command)
      .fold(style): of =>
        style.changed(of.style).changed(of.argumentStyles.lift(index).flatten)

  private def declared(command: String, argument: Group, context: Context): MathMl =
    val inner = context.forArgument.copy(
      style = argumentStyle(command, 0, context.style),
      font = Fonts.setBy(command, context.font).getOrElse(context.font)
    )
    if Tex.setsStyle(command) then styled(inner.style)(write(argument, inner))
    else element("mrow", TexClass.Ord)(write(argument, inner))

  private def styled(style: MathStyle)(child: MathMl): MathMl =
    element(
      "mstyle",
      attributes = Attributes(
        "displaystyle" -> style.isDisplay.toString,
        "scriptlevel" -> style.scriptLevel.toString
      )
    )(child)

  /** `FQ::toMMLTree` */
  private def writeScripts(scripts: Scripts, context: Context): MathMl =
    val inner = context.copy(links = Links.Empty, isBeforeRight = false)
    def script(tex: Option[Tex], change: StyleChange): MathMl =
      val style = context.style.changed(Some(change))
      tex.fold(MathMl.Nothing)(argument(_, inner.copy(style = style)))
    val down = script(scripts.down, StyleChange.Lower)
    val up = script(scripts.up, StyleChange.Upper)
    def inRow(child: MathMl): MathMl = element("mrow", TexClass.Ord)(child)
    // The operator before \limits or \nolimits is the base of the scripts after them.
    val base = context.links.limitsBase.getOrElse(scripts.base)
    if context.isInSideset && base == Tex.group() then row(inRow(down), inRow(up))
    else if scripts.up.isEmpty && scripts.isEmpty then MathMl.Nothing
    else
      val limits = limitsOf(scripts.base).orElse(limitsOf(base))
      val isAbove = limits.contains("limits") ||
        (limits.contains("displaylimits") && context.style.isDisplay)
      val written = write(base, inner)
      val whole =
        row(if base.isEmpty then element("mrow", TexClass.Ord)() else MathMl.Nothing, written)
      (scripts.down, scripts.up) match
        case (Some(_), Some(_)) =>
          element(if isAbove then "munderover" else "msubsup")(whole, inRow(down), inRow(up))
        case (Some(_), None) =>
          if isAbove then below(whole, inRow(down)) else element("msub")(whole, inRow(down))
        case (None, _) =>
          val filled = if whole.isEmpty then MathMl.leaf("mi", "") else whole
          if isAbove then above(filled, inRow(up)) else element("msup")(filled, inRow(up))

  private def limitsOf(base: Tex): Option[String] =
    for
      name <- base.commandName
      command <- Commands.of(name)
      limits <- command.texts.get(Command.Field.Limits)
    yield limits

  /** `MMLmover::newSubtree`, which writes a row for what is empty. */
  def above(base: MathMl, over: MathMl, attributes: Attributes = Attributes.Empty): MathMl =
    element("mover", attributes = attributes)(filled(base), filled(over))

  /** `MMLmunder::newSubtree` */
  def below(base: MathMl, under: MathMl, attributes: Attributes = Attributes.Empty): MathMl =
    element("munder", attributes = attributes)(filled(base), filled(under))

  private def filled(part: MathMl): MathMl = if part.isEmpty then element("mrow")() else part

  /** `Lr::toMMLTree` */
  private def fenced(left: String, right: String, inner: Group, context: Context): MathMl =
    def fence(sign: String, texClass: String): MathMl =
      Literals
        .delimiter(sign, Attributes.Empty, takesOwn = true, texClass)
        // The extension writes the right one also for a left one that it does not know.
        .getOrElse(mo(right, texClass))
    element("mrow", TexClass.Inner)(
      fence(left, TexClass.Open),
      write(inner, context.forArgument.copy(isBeforeRight = true)),
      fence(right, TexClass.Close)
    )

  /** `BaseParsing::over` */
  private def writeInfix(infix: Infix, context: Context): MathMl =
    val command = infix.command
    def part(tex: Tex, index: Int): MathMl =
      val style = argumentStyle(command, index, context.style)
      element("mrow")(argument(tex, context.forArgument.copy(style = style)))
    val attributes =
      if command == "\\over" then Attributes.Empty else Attributes("linethickness" -> "0")
    val fraction =
      element("mfrac", attributes = attributes)(part(infix.before, 0), part(infix.after, 1))
    if command != "\\choose" then fraction
    else
      element("mrow", TexClass.Ord)(
        element("mrow", TexClass.Open)(mo("(")),
        fraction,
        element("mrow", TexClass.Close)(mo(")"))
      )

/** The classes of TeX that MathJax is told. */
private[math] object TexClass:
  val Ord: String = "ORD"
  val Op: String = "OP"
  val Rel: String = "REL"
  val Open: String = "OPEN"
  val Close: String = "CLOSE"
  val Inner: String = "INNER"
  val Punct: String = "PUNCT"
