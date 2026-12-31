package ua.org.wikimedia.mediawiki4s.wikitext.math.chem

import ua.org.wikimedia.mediawiki4s.wikitext.math.SmallJson

/** What a machine has read and not yet written. */
private[math] enum Field:
  /** The parts of a formula: what stands before it, before it above and below, itself, after it
    * below and above.
    */
  case Amount, AboveBefore, BelowBefore, Main, Below, Above

  /** The parts of an arrow: itself, the texts above and below it and what they are. */
  case Arrow, OverArrow, OverArrowKind, UnderArrow, UnderArrowKind

  case Words, Upright

/** What is done with what a pattern has found (`genericActions` and the `actions` of each machine).
  */
private[math] enum ChemAction:
  /** Adds what is found to a field. */
  case Add(field: Field)

  /** Takes it for the whole of the field. */
  case Take(field: Field)

  /** Adds this text to the letters. */
  case AddText(text: String)

  /** Writes a sign. */
  case Write(sign: ChemSign)

  /** Writes a brace. */
  case WriteText(text: String)

  /** Writes what is found, as it is, in a sign or as a kind of letters. */
  case Copy, Escape, SmallComma, Upright, Color

  /** Lets another machine read it. */
  case Read(machine: Machine)

  /** `1/2` */
  case Half

  case Bond(kind: Option[String])
  case Operator(kind: Option[String])

  /** Writes the formula, the arrow, the words or the unit that are read; `follows` tells whether
    * something is written after them, as [[Follows]] has it.
    */
  case Output(follows: Int)

  case ColoredPart(machine: Machine)
  case StateOfAggregation(space: String)
  case Pair(command: String)
  case OxidationOutput, RomanNumeral

  // Of a formula
  case MainAfterAbove, AboveInKroegerVink, ChargeOrBond, AmountToMain
  case DashAfter(isAfterAbove: Boolean)
  case SetBlank(isBefore: Boolean)
  case SetBond(isFirst: Boolean)
  case ChangeLevel(by: Int)
  case Comma

  // Of numbers and units
  case TightOperator, NumberWithExponent, Power, Exponent, WholeDigits, DecimalDigits

private[math] object ChemAction:

  /** What `Output` is told of what follows. */
  object Follows:
    val Nothing: Int = 0
    val Bond: Int = 2

  /** The action `name` of `machine` with its `option`; a machine's own ones come first. */
  def of(machine: Machine, name: String, option: Option[SmallJson]): Option[ChemAction] =
    val text = option.collect { case SmallJson.Text(text) => text }
    own(machine, name, option, text).orElse(generic(name, text))

  private def own(
      machine: Machine,
      name: String,
      option: Option[SmallJson],
      text: Option[String]
  ): Option[ChemAction] =
    import Machine as M
    (machine, name) match
      case (M.Unit, "output") => Some(Output(Follows.Nothing))
      case (_, "output")      =>
        val follows = option.collect { case SmallJson.Number(number) => number.toInt }
        Some(Output(follows.getOrElse(Follows.Nothing)))
      case (M.Compound | M.Unit, "operator")    => Some(Operator(text))
      case (M.Compound, "color-output")         => Some(ColoredPart(machine))
      case (M.Below | M.Above, "color-output")  => Some(ColoredPart(machine))
      case (M.Compound, "state of aggregation") => Some(StateOfAggregation("2mu"))
      case (M.Below, "state of aggregation")    => Some(StateOfAggregation("1mu"))
      case (M.Compound, "comma")                => Some(Comma)
      case (M.Decimal | M.UnitNumber, "comma")  => Some(Write(ChemSign.DecimalComma))
      case (M.Compound, "- after o/d")          =>
        option.collect { case SmallJson.Flag(is) => DashAfter(is) }
      case (M.Compound, _)                => ofCompound.get(name)
      case (M.Oxidation, "roman-numeral") => Some(RomanNumeral)
      case (M.TightTex, "tight operator") => Some(TightOperator)
      case (M.Unit, "enumber")            => Some(NumberWithExponent)
      case (M.Unit, "number^")            => Some(Power)
      case (M.Unit, "space")              => Some(Write(ChemSign.UnitSpace))
      case (M.UnitPart, "space")          => Some(Write(ChemSign.SmallUnitSpace))
      case (M.UnitPart, "cdot")           => Some(Write(ChemSign.TightDot))
      case (M.UnitPart, "^(-1)")          => Some(Exponent)
      case (M.UnitNumber, "output-0")     => Some(WholeDigits)
      case (M.UnitNumber, "output-o")     => Some(DecimalDigits)
      case _                              => None

  private val ofCompound: Map[String, ChemAction] = Map(
    "o after d" -> MainAfterAbove,
    "d= kv" -> AboveInKroegerVink,
    "charge or bond" -> ChargeOrBond,
    "a to o" -> AmountToMain,
    "sb=true" -> SetBlank(true),
    "sb=false" -> SetBlank(false),
    "beginsWithBond=true" -> SetBond(true),
    "beginsWithBond=false" -> SetBond(false),
    "parenthesisLevel++" -> ChangeLevel(1),
    "parenthesisLevel--" -> ChangeLevel(-1),
    "oxidation-output" -> OxidationOutput,
    "frac-output" -> Pair("frac"),
    "overset-output" -> Pair("overset"),
    "underset-output" -> Pair("underset"),
    "underbrace-output" -> Pair("underbrace"),
    "r=" -> Take(Field.Arrow),
    "rdt=" -> Take(Field.OverArrowKind),
    "rd=" -> Take(Field.OverArrow),
    "rqt=" -> Take(Field.UnderArrowKind),
    "rq=" -> Take(Field.UnderArrow)
  )

  private def generic(name: String, text: Option[String]): Option[ChemAction] =
    name match
      case "a="        => Some(Add(Field.Amount))
      case "b="        => Some(Add(Field.AboveBefore))
      case "p="        => Some(Add(Field.BelowBefore))
      case "o="        => Some(Add(Field.Main))
      case "o=+p1"     => text.map(AddText(_))
      case "q="        => Some(Add(Field.Below))
      case "d="        => Some(Add(Field.Above))
      case "rm="       => Some(Add(Field.Upright))
      case "text="     => Some(Add(Field.Words))
      case "insert"    => text.flatMap(ChemSign.of).map(Write(_))
      case "insert+p1" =>
        text.collect:
          case "1st-level escape"    => Escape
          case "comma enumeration S" => SmallComma
      case "copy"          => Some(Copy)
      case "write"         => text.map(WriteText(_))
      case "rm"            => Some(Upright)
      case "bond"          => Some(Bond(text))
      case "color0-output" => Some(Color)
      case "1/2"           => Some(Half)
      case _               => Machine.values.find(_.key == name).map(Read(_))

/** A sign that is always written so (`MhchemTexify::go2`).
  *
  * @param key
  *   its name in the table, where that has it
  */
private[math] enum ChemSign(val key: String, val tex: String):
  case Tiny extends ChemSign("tinySkip", "\\mkern{2mu}")
  case Hyphen extends ChemSign("hyphen", "\\text{-}")
  case Ellipsis extends ChemSign("ellipsis", "\\ldots ")
  case Addition extends ChemSign("addition compound", "\\,{\\cdot}\\,")
  case Circa extends ChemSign("circa", "{\\sim}")
  case DecimalComma extends ChemSign("commaDecimal", "{,}")
  case ElectronDot extends ChemSign("electron dot", "\\mkern{1mu} \\bullet\\mkern{1mu} ")
  case Neutral extends ChemSign("KV x", "{\\times}")
  case Prime extends ChemSign("prime", "\\prime ")
  case UnitSpace extends ChemSign("pu-space-1", "~")
  case SmallUnitSpace extends ChemSign("pu-space-2", "\\mkern{3mu} ")
  case Thousands extends ChemSign("1000 separator", "\\mkern{2mu} ")
  case Dot extends ChemSign("cdot", "\\cdot ")
  case TightDot extends ChemSign("tight cdot", "\\mkern{1mu}{\\cdot}\\mkern{1mu} ")
  case Times extends ChemSign("times", "\\times ")
  case Slash extends ChemSign("/", "/")
  case WideSlash extends ChemSign(" / ", "\\,/\\,")

private[math] object ChemSign:
  def of(key: String): Option[ChemSign] = values.find(_.key == key)
