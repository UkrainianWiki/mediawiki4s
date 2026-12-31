package ua.org.wikimedia.mediawiki4s.wikitext.math

import MathMl.{element, leaf, mo, row}
import Tex.Literal

/** What a letter, a number, a sign or a command without arguments writes (`Literal.php`). */
private[math] object Literals:

  /** `Literal::toMMLTree`, whose sieves stand in its order. */
  def write(literal: Literal, context: Context): MathMl =
    val font = context.font.attributes
    val text = literal.text
    if text == " " then MathMl.Nothing
    else if text == "\\ " then leaf("mtext", NoBreakSpace)
    else if !context.isInText && isNumber(text) then number(text, font)
    else
      val name = nameOf(text)
      val fixed = font.updated("stretchy", "false")
      operator(name, fixed)
        .orElse(character(name))
        .orElse(identifier(name, font))
        .orElse(delimiter(name, fixed, takesOwn = true))
        .orElse(Commands.of(name.trim).flatMap(_.writing).map(called(_, literal, font, context)))
        .getOrElse:
          if context.isInMatrix && text.trim == "\\vline" then Vline
          else
            val (letters, attributes) = Fonts.written(name, font)
            if context.isInText then leaf("mtext", letters)
            else leaf("mi", letters, attributes = attributes)

  /** The literal without the arguments that it has in braces (`getStart`): all but a colour and
    * `\mbox{\AA}` has none.
    */
  private def nameOf(text: String): String = inBraces(text).fold(text)(_.group("start"))

  /** What stands in the first braces of a literal that has some (`getArgFromCurlies`). */
  def argumentOf(literal: Literal): Option[String] =
    inBraces(literal.text).map(_.group("argument"))

  private def inBraces(text: String) =
    Option.when(text.contains('{'))(text).flatMap(InBraces.findFirstMatchIn(_))

  /** `CURLY_PATTERN`, whose `\a-z` is a range from the bell to z, brackets and digits included. */
  private val InBraces = "(?<start>[\\x07-z]+)\\{(?<argument>[^}]+)\\}".r

  /** `is_numeric`, with a comma for the point as well. */
  private def isNumber(text: String): Boolean =
    text.headOption.exists(char => char.isDigit || "+-.,".contains(char)) &&
      Number.matches(text.replace(',', '.'))

  private val Number = "[+-]?(?:[0-9]++(?:\\.[0-9]*+)?|\\.[0-9]++)(?:[eE][+-]?[0-9]++)?".r

  private def number(text: String, font: Attributes): MathMl =
    // There are no italic digits in Unicode.
    val attributes =
      if font.get(Font.VariantTag).contains(Fonts.Italic) then
        font.updated("style", "font-style: italic")
      else font
    val (digits, rest) = Fonts.written(text, attributes)
    leaf("mn", digits, attributes = rest)

  /** `BaseMethods::checkAndParseOperator` */
  def operator(text: String, attributes: Attributes): Option[MathMl] =
    Commands
      .of(text.trim)
      .flatMap: command =>
        command.operator match
          case Some(sign) =>
            val texClass = if command.name == "\\colon" then TexClass.Punct else ""
            Some(mo(sign.text, texClass, attributes ++ sign.attributes))
          case None =>
            command.hasOwnInfix.map: isOwn =>
              if !isOwn then mo(text, attributes = attributes)
              else if text == "/" then
                mo(text, attributes = Attributes("lspace" -> "0", "rspace" -> "0"))
              else mo(text)

  /** `checkAndParseMathCharacter` */
  private def character(text: String): Option[MathMl] =
    for
      command <- Commands.of(text.trim)
      sign <- command.texts.get(Command.Field.Character)
    yield leaf("mi", sign, attributes = Attributes(Font.VariantTag -> Fonts.Normal))

  /** `checkAndParseIdentifier`, `parseIdentifier` */
  private def identifier(text: String, font: Attributes): Option[MathMl] =
    Commands
      .of(text.trim)
      .flatMap(_.identifier)
      .map: sign =>
        val ofFont =
          if font.get(Font.VariantTag).contains(Fonts.Bold) then
            font.updated(Font.VariantTag, Fonts.BoldItalic)
          else font
        val (letter, attributes) = Fonts.written(sign.text, sign.attributes ++ ofFont)
        leaf("mi", letter, attributes = attributes)

  /** `checkAndParseDelimiter`; with `takesOwn` it has the attributes of the table too. */
  def delimiter(
      text: String,
      attributes: Attributes,
      takesOwn: Boolean,
      texClass: String = ""
  ): Option[MathMl] =
    Commands
      .of(text.trim)
      .flatMap(_.delimiter)
      .map: sign =>
        val all = if takesOwn then sign.attributes ++ attributes else attributes
        mo(sign.text, texClass, all)

  /** What the function of the table writes for a command without arguments. */
  private def called(
      writing: Writing,
      literal: Literal,
      font: Attributes,
      context: Context
  ): MathMl =
    val name = nameOf(literal.text).trim
    def named(tag: String, text: String): MathMl =
      row(leaf(tag, text, attributes = font), applied(context))
    writing match
      case Writing.CrLaTeX =>
        leaf("mspace", "", attributes = Attributes("linebreak" -> "newline"))
      case Writing.CustomLetters(letter, true) => element("mrow", TexClass.Ord)(mo(letter))
      case Writing.CustomLetters(letter, _)    =>
        val variant = font.get(Font.VariantTag).getOrElse(Fonts.Normal)
        element("mrow", TexClass.Ord)(
          leaf("mi", letter, attributes = Attributes(Font.VariantTag -> variant))
        )
      case Writing.Dots              => dots(context.links.dots, font)
      case Writing.HBox              => letterInMbox(literal)
      case Writing.HLine             => element("mrow", "tbd")(leaf("mtext", "HLINE TBD"))
      case Writing.LongHarpoons(tex) =>
        TexReader
          .read(tex, TexRules(hasChemistry = true))
          .fold(_ => MathMl.Nothing, TexWriter.write(_))
      case Writing.LongLeftRightArrows => LongLeftRightArrows
      case Writing.Mod                 =>
        element("mrow", TexClass.Ord)(
          mo("mod", attributes = Attributes("lspace" -> "2.5pt", "rspace" -> "2.5pt"))
        )
      case Writing.NamedFn        => named("mi", name.stripPrefix("\\"))
      case Writing.NamedOp(other) =>
        // Not `mo` of MathMl: the text is a name.
        named("mo", other.getOrElse(name.stripPrefix("\\")))
      case Writing.Not         => Negation.alone
      case Writing.Oint(sign)  => oint(name, codeOf(sign))
      case Writing.SetStyle    => element("mrow", TexClass.Ord)()
      case Writing.SpacedArrow =>
        val space = element("mstyle", attributes = Attributes("scriptlevel" -> "0"))(
          Boxes.space(Lengths.ofMu(ThickMu))
        )
        row(space, mo(if name == "\\implies" then "&#x27F9;" else "&#x27FA;"), space)
      case Writing.Spacer(width) => Boxes.space(Lengths.em(width))
      case Writing.Tilde         => leaf("mtext", NoBreakSpace)
      case Writing.TripleDash    => mo("&#x2014;")
      case Writing.VarLim        => element("mrow", TexClass.Op)(varLim(name))
      // `\limits` without an operator before it, and what needs an argument.
      case _ => MathMl.Nothing

  /** The sign that a function is applied, if an argument follows (`getApplyFct`). */
  def applied(context: Context): MathMl =
    if context.links.hasFunctionArgument then ApplyFunction else MathMl.Nothing

  val ApplyFunction: MathMl = mo("&#x2061;")

  /** `BaseParsing::dots` */
  private def dots(kind: Option[String], font: Attributes): MathMl =
    val low = mo("&#x2026;", attributes = font)
    val middle = mo("&#x22EF;", attributes = font)
    def space(command: String): MathMl = TexWriter.write(Literal(command))
    kind match
      case Some("dotsb")      => middle
      case Some("dotsi")      => row(space("\\!"), middle)
      case Some("rightdelim") => row(low, space("\\,"))
      case _                  => low

  /** `BaseParsing::hBox`: a letter that has no place in a formula, as `\mbox{\AA}`. */
  private def letterInMbox(literal: Literal): MathMl =
    val letter = for
      name <- argumentOf(literal)
      command <- Commands.of(name)
    yield command.texts.getOrElse(Command.Field.Letter, name)
    letter.fold(Functions.error("undefined hbox")): text =>
      element("mrow", TexClass.Ord)(mo(text))

  /** `BaseParsing::oint` */
  private def oint(name: String, sign: String): MathMl =
    name match
      case "\\oint" | "\\P" => mo(sign)
      case _                =>
        element("mrow", TexClass.Ord)(
          element("mstyle", attributes = Attributes("mathsize" -> "2.07em"))(
            leaf("mtext", sign),
            Boxes.space(Lengths.ofMu(ThinMu))
          )
        )

  /** `MMLutil::uc2xNotation`: `\u222E` as a character by its number. */
  private def codeOf(sign: String): String =
    if sign.startsWith("\\u") then s"&#x${sign.stripPrefix("\\u")};" else sign

  /** `Literal::varlim` */
  private def varLim(name: String): MathMl =
    val lim = leaf("mi", "lim")
    val line = mo("&#x2015;")
    name match
      case "\\varlimsup" => TexWriter.above(lim, line, Attributes("accent" -> "true"))
      case "\\varliminf" => TexWriter.below(lim, line, Attributes("accentunder" -> "true"))
      case "\\varinjlim" => TexWriter.below(lim, mo("&#x2192;"))
      case _             => TexWriter.below(lim, mo("&#x2190;"))

  private val NoBreakSpace = "&#160;"

  /** The spaces of TeX, in mu. */
  val ThinMu: Int = 3
  val ThickMu: Int = 5

  private val Vline: MathMl =
    element("mrow", TexClass.Ord)(
      element("mpadded", attributes = Attributes("depth" -> "0", "height" -> "0"))(
        element("mstyle", attributes = Attributes("mathsize" -> "1.2em"))(
          mo("|", attributes = Attributes("stretchy" -> "false"))
        )
      )
    )

  private val LongLeftRightArrows: MathMl =
    val fixed = Attributes("stretchy" -> "false")
    val left = element("mpadded", attributes = Attributes("height" -> "0", "depth" -> "0"))(
      mo("&#x27F5;", attributes = fixed)
    )
    val line = leaf(
      "mspace",
      "",
      attributes = Attributes(
        "width" -> "0px",
        "height" -> ".25em",
        "depth" -> "0px",
        "mathbackground" -> "black"
      )
    )
    val arrows = TexWriter.above(
      element("mrow", TexClass.Op)(element("mrow", TexClass.Ord)(left), line),
      element("mrow", TexClass.Ord)(mo("&#x27F6;", attributes = fixed))
    )
    row(leaf("mtext", "&#xA0;"), element("mrow", TexClass.Rel)(arrows))
