package ua.org.wikimedia.mediawiki4s.wikitext.math

/** What the extension Math does with a command to write its MathML: a case for each function that
  * its table names, with the arguments that the table gives. The functions of the class `Fun1`,
  * `Literal` and so on have the name of the case, in lower case at the start.
  */
private[math] enum Writing:
  case Accent(code: String, isStretchy: Option[Boolean])
  case Bmod
  case Cancel(notation: String)
  case CancelTo(notation: String)
  case CFrac
  case ChemCustom(text: String)
  case CrLaTeX
  case CustomLetters(letter: String, isOperator: Boolean)
  case Dots
  case Frac
  case GenFrac(left: String, right: String, thickness: String, style: String)
  case HandleOperatorName

  /** The text macros of `Fun1`. */
  case TextFont(font: Option[String])

  /** `\mbox` and its kin. */
  case HBox
  case HLine
  case HSkip
  case Intent
  case Lap
  case Limits
  case LongHarpoons(tex: String)
  case LongLeftRightArrows
  case Machine
  case MakeBig(texClass: String, size: String)
  case MathChoice
  case MathFont(font: String)
  case Mod
  case NamedFn
  case NamedOp(name: Option[String])
  case Not
  case Oint(sign: String)
  case Over
  case Overset
  case Phantom(isVertical: Boolean, isHorizontal: Boolean)
  case Pmod
  case RaiseLower
  case SetFont(font: String)
  case SetStyle
  case Sideset
  case Smash
  case SpacedArrow
  case Spacer(width: Double)
  case Sqrt
  case Stackrel
  case TeXAtom(texClass: String)
  case Tilde
  case TripleDash
  case UnderOver(sign: String, isStack: Boolean)
  case Underset
  case VarLim
  case VBox
  case XArrow(char: Int, left: Int, right: Int)

private[math] object Writing:

  /** The function called `name` in the table, with its arguments there; `None` for one that we do
    * not know, or that has other arguments than those we know.
    */
  def of(name: String, arguments: Vector[SmallJson]): Option[Writing] =
    // The table names a function of a class with the class before it; PHP does not mind the case.
    val function = name.drop(name.lastIndexOf('\\') + 1)
    withArguments
      .lift((function, arguments))
      .orElse(plain.get(function.toLowerCase).filter(_ => arguments.forall(isNotUsed)))

  /** The functions without arguments. */
  private val plain: Map[String, Writing] = Map(
    "fun1::bmod" -> Bmod,
    "cfrac" -> CFrac,
    "crlatex" -> CrLaTeX,
    "dots" -> Dots,
    "frac" -> Frac,
    "genfrac" -> GenFrac("", "", "", ""),
    "fun1nb::handleoperatorname" -> HandleOperatorName,
    "fun1::hbox" -> TextFont(None),
    "hbox" -> HBox,
    "hline" -> HLine,
    "hskip" -> HSkip,
    "fun2::intent" -> Intent,
    "fun1::lap" -> Lap,
    "literal::limits" -> Limits,
    "literal::longleftrightarrows" -> LongLeftRightArrows,
    "machine" -> Machine,
    "fun4::mathchoice" -> MathChoice,
    "literal::mod" -> Mod,
    "literal::namedfn" -> NamedFn,
    "literal::namedop" -> NamedOp(None),
    "not" -> Not,
    "over" -> Over,
    "overset" -> Overset,
    "phantom" -> Phantom(isVertical = false, isHorizontal = false),
    "fun1::pmod" -> Pmod,
    "raiselower" -> RaiseLower,
    "setstyle" -> SetStyle,
    "fun2nb::sideset" -> Sideset,
    "smash" -> Smash,
    "literal::spacedarrow" -> SpacedArrow,
    "sqrt" -> Sqrt,
    "fun2::stackrel" -> Stackrel,
    "tilde" -> Tilde,
    "literal::tripledash" -> TripleDash,
    "underset" -> Underset,
    "literal::varlim" -> VarLim,
    "vbox" -> VBox
  )

  /** Arguments that the function of the extension takes and does not read. */
  private def isNotUsed(argument: SmallJson): Boolean =
    argument match
      case SmallJson.Number(_) | SmallJson.Flag(_) => true
      case SmallJson.Text(text)                    => UnusedTexts.contains(text)
      case _                                       => false

  /** The line of `\hline`, the kinds of `\ce` and `\pu`, the letters of the four styles. */
  private val UnusedTexts = Set("solid", "dashed", "ce", "pu", "D", "T", "S", "SS")

  import SmallJson.{Flag, Items, Number, Text}

  private val withArguments: PartialFunction[(String, Vector[SmallJson]), Writing] = {
    case ("Fun1::accent", Vector(Text(code)))                => Accent(code, None)
    case ("Fun1::accent", Vector(Text(code), Flag(value)))   => Accent(code, Some(value))
    case ("Fun1::accent", Vector(Text(code), Number(value))) => Accent(code, Some(value != 0))
    case ("cancel", Vector(Text(notation)))                  => Cancel(notation)
    case ("cancelTo", Vector(Text(notation)))                => CancelTo(notation)
    case ("chemCustom", Vector(Text(text)))                  => ChemCustom(text)
    case ("customLetters", Vector(Text(letter)))             => CustomLetters(letter, false)
    case ("customLetters", Vector(Text(letter), Flag(is)))   => CustomLetters(letter, is)
    case ("genFrac", Vector(Text(left), Text(right), Text(thickness), Text(style))) =>
      GenFrac(left, right, thickness, style)
    case ("Fun1::hBox", Vector(SmallJson.Nothing, Text(font))) => TextFont(Some(font))
    case ("Literal::longHarpoons", Vector(Text(tex)))          => LongHarpoons(tex)
    case ("Literal::namedOp", Vector(Text(name)))              => NamedOp(Some(name))
    case ("makeBig", Vector(Text(texClass), Text(size)))       => MakeBig(texClass, size)
    case ("mathFont", Vector(Text(font)))                      => MathFont(font)
    case ("oint", Vector(Text(sign), Items(Vector())))         => Oint(sign)
    // The function goes by the name of the command, not by these signs.
    case ("over", Vector(Text(_), Text(_)))                        => Over
    case ("phantom", Vector(Number(vertical), Number(horizontal))) =>
      Phantom(vertical != 0, horizontal != 0)
    case ("setFont", Vector(Text(font)))                  => SetFont(font)
    case ("spacer", Vector(Number(width)))                => Spacer(width)
    case ("TeXAtom", Vector(Text(texClass)))              => TeXAtom(texClass)
    case ("underOver", Vector(Text(sign)))                => UnderOver(sign, false)
    case ("underOver", Vector(Text(sign), Number(stack))) => UnderOver(sign, stack != 0)
    case ("xArrow", Vector(Number(char), Number(left), Number(right))) =>
      XArrow(char.toInt, left.toInt, right.toInt)
  }
