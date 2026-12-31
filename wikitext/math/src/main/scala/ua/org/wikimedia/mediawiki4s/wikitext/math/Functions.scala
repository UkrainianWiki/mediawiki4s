package ua.org.wikimedia.mediawiki4s.wikitext.math

import MathMl.{element, leaf, mo, row}
import Tex.*

/** What the commands with arguments write: the functions of `BaseParsing.php`, `Fun1.php`,
  * `Fun2.php` and their kin, by the name that the table gives them ([[Writing]]).
  */
private[math] object Functions:

  /** What `call` writes; what the extension has no function for is an error in its place. */
  def write(call: Call, context: Context): MathMl = Written(call, context).whole

  /** `MMLmerror::newFromText` */
  def error(message: String): MathMl = element("merror")(leaf("mtext", message))

  private final class Written(call: Call, context: Context):
    private val command = call.command
    private val writing = Commands.of(command).flatMap(_.writing)

    private def argument(index: Int): Tex = call.arguments.lift(index).getOrElse(Tex.group())

    /** The context of an argument (`argContext`). */
    private def contextOf(index: Int): Context =
      val style = call.form match
        case CallForm.Optional if index == 0 =>
          context.style.changed(Commands.of(command).flatMap(_.optionalStyle))
        case CallForm.Optional => TexWriter.argumentStyle(command, index - 1, context.style)
        case _                 => TexWriter.argumentStyle(command, index, context.style)
      val inner = context.forArgument.copy(
        style = style,
        font = Fonts.setBy(command, context.font).getOrElse(context.font)
      )
      writing match
        case Some(Writing.HandleOperatorName) => inner.copy(squashes = true)
        case Some(Writing.TextFont(Some(_))) if isCurly(argument(index)) =>
          inner.copy(squashes = true, isInText = true)
        case Some(Writing.Sideset) => inner.copy(isInSideset = true)
        case _                     => inner

    /** An argument as MathML. */
    private def at(index: Int): MathMl = TexWriter.argument(argument(index), contextOf(index))

    private def ord(children: MathMl*): MathMl = element("mrow", TexClass.Ord)(children*)

    def whole: MathMl =
      if call.form == CallForm.Translated then at(0) else ofCommand

    private def ofCommand: MathMl =
      writing match
        // Chemistry that was read as TeX.
        case Some(Writing.Machine)                  => element("mrow")(at(0))
        case Some(Writing.Accent(code, isStretchy)) => accent(code, isStretchy)
        case Some(Writing.Bmod)                     => bmod
        case Some(Writing.Cancel(notation))         => enclosed(at(0), notation)
        case Some(Writing.CancelTo(notation))       => cancelTo(notation)
        case Some(Writing.CFrac)                    => cFrac
        case Some(Writing.Frac)                     => ord(element("mfrac")(ord(at(0)), ord(at(1))))
        case Some(fraction @ Writing.GenFrac(_, _, _, _)) => genFrac(fraction)
        case Some(Writing.HandleOperatorName)             => operatorName
        case Some(Writing.TextFont(font))                 =>
          leaf("mtext", at(0).content, attributes = Fonts.ofText(font).attributes)
        case Some(Writing.HSkip)                            => hSkip
        case Some(Writing.Lap)                              => lap
        case Some(Writing.MathChoice)                       => mathChoice
        case Some(Writing.MathFont(_) | Writing.SetFont(_)) => ord(at(0))
        case Some(Writing.Overset)                          =>
          ord(TexWriter.above(element("mrow")(at(1)), at(0)))
        case Some(Writing.Phantom(isVertical, isHorizontal)) => phantom(isVertical, isHorizontal)
        case Some(Writing.Pmod)                              => pmod
        case Some(Writing.RaiseLower)                        => raiseLower
        case Some(Writing.Sideset)                           => sideset
        case Some(Writing.Smash)                             => smash
        case Some(Writing.Sqrt)                              => sqrt
        case Some(Writing.Stackrel)                          =>
          ord(
            element("mrow", TexClass.Rel)(
              TexWriter.above(element("mrow", TexClass.Op)(at(1)), ord(at(0)))
            )
          )
        case Some(Writing.TeXAtom(texClass))         => atom(texClass)
        case Some(Writing.UnderOver(sign, isStack))  => underOver(sign, isStack)
        case Some(Writing.Underset)                  => underset
        case Some(Writing.XArrow(char, left, right)) => xArrow(char, left, right)
        // The other functions of the table are of no command that the grammar gives arguments.
        case _ => error(s"Not implemented $NodeClass for $command")

    /** `Fun1::accent` */
    private def accent(code: String, isStretchy: Option[Boolean]): MathMl =
      val stretchy =
        if PseudoScripts.contains(code) then Attributes("data-mjx-pseudoscript" -> "true")
        else isStretchy.fold(Attributes.Empty)(is => Attributes("stretchy" -> is.toString))
      val attributes =
        if command == "\\vec" then stretchy.updated("class", "mwe-math-vec") else stretchy
      val inner = at(0)
      val sign = Character.toString(Integer.parseInt(code, Hex))
      TexWriter.above(if inner.isEmpty then ord() else inner, mo(sign, attributes = attributes))

    /** `Fun1::bmod` */
    private def bmod: MathMl =
      val space = Lengths.ofMu(Literals.ThickMu)
      ord(
        mo("mod", attributes = Attributes("lspace" -> space, "rspace" -> space)),
        ord(at(0)),
        ord(Boxes.space(Lengths.ofMu(Literals.ThinMu)))
      )

    /** `Fun1::pmod` */
    private def pmod: MathMl =
      val fixed = Attributes("stretchy" -> "false")
      ord(
        Boxes.space(Lengths.ofMu(BeforeModMu)),
        mo("(", attributes = fixed),
        leaf("mi", "mod"),
        Boxes.space(Lengths.ofMu(AfterModMu)),
        at(0),
        mo(")", attributes = fixed)
      )

    /** `menclose` */
    private def enclosed(content: MathMl, notation: String): MathMl =
      val classes = "menclose" +: notation.split(' ').toVector.map(part => s"menclose-$part")
      element("mrow", attributes = Attributes("class" -> classes.mkString(" ")))(
        element("mrow")(content)
      )

    /** `cancelTo` */
    private def cancelTo(notation: String): MathMl =
      val raised =
        Attributes("depth" -> "-.1em", "voffset" -> ".1em", "class" -> "mwe-math-cancelto")
      ord(
        element("msup")(
          enclosed(at(1), notation),
          element("mpadded", attributes = raised)(at(0))
        )
      )

    /** `cFrac` */
    private def cFrac: MathMl =
      val strut = Attributes("depth" -> "3pt", "height" -> "8.6pt", "width" -> "0")
      def part(index: Int): MathMl =
        val inner = element(
          "mstyle",
          attributes = Attributes("displaystyle" -> "false", "scriptlevel" -> "0")
        )(ord(at(index)))
        ord(ord(element("mpadded", attributes = strut)()), inner)
      ord(element("mfrac")(part(0), part(1)))

    /** `genFrac` */
    private def genFrac(look: Writing.GenFrac): MathMl =
      val isDisplay = look.style == "0"
      val size =
        if look.style.isEmpty then Attributes.Empty
        else Attributes("minsize" -> sizeOf(if isDisplay then "\\bigg" else "\\big"))
      def fence(sign: String, texClass: String): MathMl =
        if sign.isEmpty then MathMl.Nothing
        else element("mrow", texClass)(mo(sign, attributes = size))
      val line =
        if look.thickness.isEmpty then Attributes.Empty
        else Attributes("linethickness" -> look.thickness)
      val fraction = ord(
        fence(look.left, TexClass.Open),
        element("mfrac", attributes = line)(ord(at(0)), ord(at(1))),
        fence(look.right, TexClass.Close)
      )
      if look.style.isEmpty then ord(fraction)
      else
        val style = Attributes("displaystyle" -> isDisplay.toString, "scriptlevel" -> "0")
        ord(element("mstyle", attributes = style)(fraction))

    private def sizeOf(big: String): String =
      Commands.of(big).flatMap(_.writing) match
        case Some(Writing.MakeBig(_, size)) => size
        case _                              => ""

    /** `Fun1nb::handleOperatorName` */
    private def operatorName: MathMl =
      val isName = argument(0) match
        case Literal(_)          => true
        case group @ Group(_, _) => Groups.toOneLiteral(group).isDefined
        case _                   => false
      val inner = if isName then withClass(at(0)) else at(0)
      val not = if context.links.isNegated then Negation.alone else MathMl.Nothing
      row(not, inner, Literals.applied(context))

    /** The class of an operator for the first element (`addAttributesToFirstElement`). */
    private def withClass(name: MathMl): MathMl =
      name match
        case MathMl.Row(first +: others) => MathMl.Row(withClass(first) +: others)
        case other                       => other.having(MathMl.ClassTag, TexClass.Op)

    /** `hskip` */
    private def hSkip: MathMl =
      lengthText(argument(0)).fold(MathMl.Nothing): text =>
        Boxes.space(Lengths.read(text).getOrElse(""))

    /** The letters and signs of an argument in braces, of which there must be some
      * (`squashLitsToUnit`).
      */
    private def lengthText(argument: Tex): Option[String] =
      argument match
        case Group(parts, true) =>
          Some(parts.collect { case Literal(text) => text }.mkString)
            .filter(text => text.nonEmpty && text != "0")
        case _ => None

    /** `raiseLower` */
    private def raiseLower: MathMl =
      lengthText(argument(0))
        .flatMap(Lengths.read(_))
        .fold(MathMl.Nothing): size =>
          val (up, down) =
            if command == "\\raise" then (Lengths.added(size), Lengths.taken(size))
            else (Lengths.taken(size), Lengths.added(size))
          val moved = Attributes("height" -> up, "depth" -> down, "voffset" -> up)
          element("mrow")(element("mpadded", attributes = moved)(at(1)))

    /** `Fun1::lap` */
    private def lap: MathMl =
      val narrow = Attributes("width" -> "0")
      val attributes =
        if command == "\\llap" then narrow.updated("lspace", "-1width") else narrow
      ord(element("mpadded", attributes = attributes)(at(0)))

    /** `Fun4::mathChoice` */
    private def mathChoice: MathMl = at(context.style.level)

    /** `phantom` */
    private def phantom(isVertical: Boolean, isHorizontal: Boolean): MathMl =
      val width = if isVertical then Attributes("width" -> "0") else Attributes.Empty
      val height =
        if isHorizontal then Attributes("depth" -> "0", "height" -> "0") else Attributes.Empty
      ord(ord(element("mpadded", attributes = width ++ height)(element("mphantom")(at(0)))))

    /** `smash`; the text in brackets says of what. */
    private def smash: MathMl =
      val attributes = call.form match
        case CallForm.Optional =>
          val sides = argument(0).tex
          if sides.contains("{tb}") || sides.contains("{bt}") then Flat
          else if sides.contains("{t}") then Attributes("height" -> "0")
          else if sides.contains("{b}") then Attributes("depth" -> "0")
          else Attributes.Empty
        case _ => Flat
      ord(element("mpadded", attributes = attributes)(at(call.arguments.size - 1)))

    /** `sqrt` */
    private def sqrt: MathMl =
      if call.form == CallForm.Optional then
        val inner = at(1)
        ord(element("mroot")(if inner.isEmpty then ord() else inner, ord(at(0))))
      else ord(element("msqrt")(at(0)))

    /** `texAtom` */
    private def atom(texClass: String): MathMl =
      val inner = element("mrow", texClass)(at(0))
      if Alone.contains(command) then inner else ord(inner)

    /** `underOver` */
    private def underOver(sign: String, isStack: Boolean): MathMl =
      val whole =
        if command.startsWith("\\over") then TexWriter.above(at(0), mo(sign))
        else TexWriter.below(at(0), mo(sign))
      element("mrow", if isStack then TexClass.Op else TexClass.Ord)(whole)

    /** `underset` */
    private def underset: MathMl =
      val base = at(1)
      val under = at(0)
      if base.isEmpty || under.isEmpty then ord(base, under) else ord(TexWriter.below(base, under))

    /** `xArrow` */
    private def xArrow(char: Int, left: Int, right: Int): MathMl =
      val padding = Attributes(
        "height" -> "-.2em",
        "lspace" -> Lengths.ofMu(left),
        "voffset" -> "-.2em",
        "data-mwe-width" -> s"+${Lengths.ofMu(left + right)}"
      )
      val space = leaf("mspace", "", attributes = Attributes("depth" -> ".25em"))
      val arrow = element("mstyle", attributes = Attributes("scriptlevel" -> "0"))(
        mo(Character.toString(char), TexClass.Rel)
      )
      def padded(children: MathMl*): MathMl =
        element("mpadded", attributes = padding)(children*)
      if call.form == CallForm.Optional then
        ord(element("munderover")(arrow, padded(ord(at(0)), space), padded(at(1))))
      else TexWriter.above(arrow, padded(at(0), space))

    /** `Fun2nb::sideset` */
    private def sideset: MathMl =
      context.links.sidesetOperator.fold(
        error("Error parsing sideset expression, no succeeding operator found")
      ): operator =>
        // The operator is a neighbour of \sideset in its group.
        val around = context.forMember()
        val (left, right) = (at(0), at(1))
        def withSides(base: MathMl, attributes: Attributes = Attributes.Empty): MathMl =
          element("mmultiscripts", attributes = attributes)(
            base,
            right,
            MathMl.Nothing,
            element("mprescripts")(),
            left
          )
        operator match
          case Scripts(base, down, up) =>
            def script(tex: Option[Tex], change: StyleChange): MathMl =
              val style = context.style.changed(Some(change))
              val written = tex.fold(element("mrow")()): of =>
                TexWriter.argument(of, around.copy(style = style))
              element("mrow")(written)
            val display = Attributes("displaystyle" -> "true")
            element("mrow", TexClass.Op)(
              element("munderover")(
                element("mstyle", attributes = display)(withSides(sidesetBase(base, around))),
                script(down, StyleChange.Lower),
                script(up, StyleChange.Upper)
              )
            )
          case _ =>
            val sign = operator match
              case Literal(text) => Literals.operator(text, Attributes.Empty)
              case _             => None
            element("mrow", TexClass.Op)(
              withSides(
                sign.getOrElse(TexWriter.write(operator, around)),
                Attributes("data-mjx-script-align" -> "left")
              )
            )

    /** The base of the scripts after `\sideset`, which may have one part only. */
    private def sidesetBase(base: Tex, around: Context): MathMl =
      val large = Attributes("largeop" -> "true", "symmetric" -> "true")
      val only = base match
        case Literal(text)                  => Some(Literals.operator(text, large))
        case Group(Vector(part), _)         => Some(Some(TexWriter.argument(part, around)))
        case Matrix(name, _, Vector(cells)) =>
          Some(Some(Matrices.row(name, cells, around)))
        case _ => None
      only.fold(error("Sideset operator parsing not implemented yet")): written =>
        written.filterNot(_.isEmpty).getOrElse(TexWriter.write(base, around))

  private def isCurly(tex: Tex): Boolean =
    tex match
      case Group(_, isCurly) => isCurly
      case _                 => false

  private val Hex = 16
  private val BeforeModMu = 8
  private val AfterModMu = 6

  /** The accents that MathJax has to be told of: the acute and the grave. */
  private val PseudoScripts = Set("00B4", "0060")

  private val Flat = Attributes("height" -> "0", "depth" -> "0")

  /** The classes of TeX that get no row around them. */
  private val Alone = Set("\\mathbin", "\\mathop", "\\mathrel")

  /** The name of the class in the message of the extension. */
  private val NodeClass = "MEDIAWIKI\\EXTENSION\\MATH\\WIKITEXVC\\NODES\\TEXNODE"
