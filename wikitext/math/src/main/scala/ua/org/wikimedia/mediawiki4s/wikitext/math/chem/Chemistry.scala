package ua.org.wikimedia.mediawiki4s.wikitext.math.chem

import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.boundary
import scala.util.boundary.{Label, break}

import ua.org.wikimedia.mediawiki4s.wikitext.math.Budget

/** Why chemistry was not translated. */
private[math] enum ChemFailure:
  /** mhchem throws an exception, and MediaWiki reads the text as TeX. */
  case Unreadable

  /** MediaWiki ends in an error of its program, since a part of a letter was read as a text. */
  case Broken

  /** The limit called `limit` is passed
    * ([[ua.org.wikimedia.mediawiki4s.wikitext.math.FormulaLimits]]).
    */
  case OverLimit(limit: String)

/** Chemistry and physical units as TeX: what `mhchem` makes of the argument of `\ce` and `\pu`. It
  * is a port of the port in the extension Math (`MhchemParser.php`, `MhchemStateMachines.php`,
  * `MhchemTexify.php`), whose names stand in the comments, with its table of transitions
  * ([[Machines]]).
  */
private[math] object Chemistry:

  /** The TeX of `text`, written so that the extension's grammar reads it (`optimizeForTexVC`).
    *
    * @param depth
    *   in how many parts of a formula it stands
    */
  def tex(
      text: String,
      machine: Machine,
      budget: Budget,
      depth: Int = 0
  ): Either[ChemFailure, String] =
    boundary:
      val translation = Translation(budget)
      val parts = translation.read(Bytes.of(text), machine, depth)
      val written = translation.joined(parts)
      if translation.hasUnknown then Left(ChemFailure.Unreadable)
      else
        val isBare = parts.exists(_.isEscape) || Set("", "0")(written)
        // A text with parts of letters is none for the parser of the extension.
        Right(Bytes.text(if isBare then written else s"{$written}").getOrElse(""))

  private type Stop = Label[Either[ChemFailure, String]]

  /** TeX that stands for one thing.
    *
    * @param isEscape
    *   whether it parts cells or rows, so that no braces may stand around it
    */
  final private case class Part(tex: String, isEscape: Boolean = false)

  /** How the text above a formula is written after it: as a charge, by Kröger and Vink straight
    * above what is below, or as an oxidation state.
    */
  private enum Style:
    case Charge, KroegerVink, Oxidation

  /** What a machine keeps while it reads. */
  final private class Buffer:
    private val fields = mutable.Map.empty[Field, StringBuilder]
    var level: Int = 0 // scalafix:ok DisableSyntax.var
    var beginsWithBond: Boolean = false // scalafix:ok DisableSyntax.var
    var isAfterBlank: Boolean = false // scalafix:ok DisableSyntax.var
    var style: Style = Style.Charge // scalafix:ok DisableSyntax.var

    def get(field: Field): Option[String] = fields.get(field).map(_.toString)
    def text(field: Field): String = get(field).getOrElse("")
    def has(field: Field): Boolean = fields.contains(field)
    def add(field: Field, text: String): Unit =
      fields.getOrElseUpdate(field, StringBuilder()).append(text): Unit
    def set(field: Field, text: Option[String]): Unit =
      fields.remove(field): Unit
      text.foreach(add(field, _))

    /** All but the level of the brackets and whether it began with a bond. */
    def clear(): Unit =
      fields.clear()
      isAfterBlank = false
      style = Style.Charge

  final private class Translation(budget: Budget)(using stop: Stop) extends Work:

    /** Whether something was met that mhchem has no TeX for, which it only finds in the end. */
    var hasUnknown: Boolean = false // scalafix:ok DisableSyntax.var

    private def fail(failure: ChemFailure): Nothing = break(Left(failure))

    def unreadable(): Nothing = fail(ChemFailure.Unreadable)

    private def step(count: Int): Unit =
      if !budget.takes(count) then fail(ChemFailure.OverLimit("steps"))

    def scanned(characters: Int): Unit = step(characters / CharactersInStep)

    private def known(tex: Option[String]): String =
      if tex.isEmpty then hasUnknown = true
      tex.getOrElse("")

    /** One text of `parts`; fractions have theirs four times, so that it may grow. */
    def joined(parts: Vector[Part]): String =
      if parts.iterator.map(_.tex.length.toLong).sum > budget.limits.length then
        fail(ChemFailure.OverLimit("length"))
      parts.iterator.map(_.tex).mkString

    private def texOf(text: String, machine: Machine, depth: Int): String =
      joined(read(text, machine, depth))

    /** What `machine` makes of `text` (`MhchemParser::go`). */
    def read(text: String, machine: Machine, depth: Int): Vector[Part] =
      if text.isEmpty then Vector.empty
      else if depth >= budget.limits.depth then fail(ChemFailure.OverLimit("depth"))
      else
        scanned(text.length)
        Run(cleaned(text), machine, depth + 1).whole

    /** Without the ends of lines, with one kind of dash. */
    private def cleaned(text: String): String =
      if text.forall(char => char < FirstOfMore && char != '\n') then text
      else if Bytes.text(text).isEmpty then fail(ChemFailure.Broken)
      else
        val dashed = Dash.matcher(text.replace("\n", "")).replaceAll("-")
        dashed.replace(EllipsisSign, "...")

    final private class Run(text: String, machine: Machine, depth: Int):
      private val buffer = Buffer()
      private val written = Vector.newBuilder[Part]

      def whole: Vector[Part] =
        next(0, FirstState, 0)
        written.result()

      private final case class Place(at: Int, state: String)

      /** Reads on from `at`, where it has been so many `times`. */
      @tailrec private def next(at: Int, state: String, times: Int): Unit =
        step(1)
        if times > MostTimes then unreadable()
        tried(Machines.transitions(machine, state), 0, Place(at, state)) match
          case Some(place) => next(place.at, place.state, if place.at == at then times + 1 else 0)
          case None        => ()

      /** Tries `transitions` from `index` on; `None` when all is read. */
      @tailrec private def tried(
          transitions: Vector[Transition],
          index: Int,
          place: Place
      ): Option[Place] =
        if index == transitions.size then Some(place)
        else
          val transition = transitions(index)
          transition.pattern.find(text, place.at, Translation.this) match
            case None        => tried(transitions, index + 1, place)
            case Some(found) =>
              transition.actions.foreach(action => written ++= done(action, found))
              val state = transition.next.getOrElse(place.state)
              val at = if transition.isRevisit then place.at else found.end
              if place.at == text.length then None
              else if transition.isContinued then tried(transitions, index + 1, Place(at, state))
              else Some(Place(at, state))

      private def one(tex: String): Vector[Part] = Vector(Part(tex))

      private def inner(text: String, machine: Machine): String = texOf(text, machine, depth)

      private def done(action: ChemAction, found: Found): Vector[Part] =
        import ChemAction.*
        def quiet(change: => Unit): Vector[Part] =
          change
          Vector.empty
        action match
          case Add(field)       => quiet(buffer.add(field, found.text))
          case Take(field)      => quiet(buffer.set(field, Some(found.text)))
          case AddText(text)    => quiet(buffer.add(Field.Main, text))
          case Write(sign)      => one(sign.tex)
          case WriteText(text)  => one(text)
          case Copy             => one(found.text)
          case Escape           => Vector(Part(s"${found.text} ", isEscape = true))
          case SmallComma       => one(s"{${found.text}}\\mkern{1mu} ")
          case Upright          => one(upright(found.text))
          case Color            => one(s"\\color{${found.text}}")
          case Read(machine)    => read(found.text, machine, depth)
          case Half             => half(found.text)
          case Bond(kind)       => one(bond(kind.getOrElse(found.text)))
          case Operator(kind)   => one(operator(kind.getOrElse(found.text)))
          case Output(follows)  => output(follows)
          case ColoredPart(own) =>
            one(s"{\\color{${found.text}}{${inner(found.part(1), own)}}}")
          case StateOfAggregation(space) =>
            one(s"\\mskip{$space} ${inner(found.text, Machine.Letters)}")
          case Pair(command)      => one(pair(command, found))
          case OxidationOutput    => one(s"{${inner(found.text, Machine.Oxidation)}}")
          case RomanNumeral       => one(upright(buffer.text(Field.Main)))
          case MainAfterAbove     => mainAfterAbove(found.text)
          case AboveInKroegerVink =>
            quiet:
              buffer.set(Field.Above, Some(found.text))
              buffer.style = Style.KroegerVink
          case ChargeOrBond =>
            if buffer.beginsWithBond then output(Follows.Nothing) :+ Part(bond("-"))
            else quiet(buffer.set(Field.Above, Some(found.text)))
          case AmountToMain =>
            quiet:
              buffer.set(Field.Main, buffer.get(Field.Amount))
              buffer.set(Field.Amount, None)
          case DashAfter(isAfterAbove) => dashAfter(found.text, isAfterAbove)
          case SetBlank(isBefore)      => quiet { buffer.isAfterBlank = isBefore }
          case SetBond(isFirst)        => quiet { buffer.beginsWithBond = isFirst }
          case ChangeLevel(by)         => quiet { buffer.level += by }
          case Comma                   => one(comma(found.text))
          case TightOperator           => quiet(buffer.add(Field.Main, s"{${found.text}}"))
          case NumberWithExponent      => numberWithExponent(found)
          case Power                   => power(found)
          case Exponent                => quiet(buffer.add(Field.Upright, s"^{${found.text}}"))
          case WholeDigits             => digits(isWhole = true)
          case DecimalDigits           => digits(isWhole = false)

      private def output(follows: Int): Vector[Part] =
        machine match
          case Machine.Compound =>
            val made =
              if buffer.has(Field.Arrow) then one(arrow) else formula(follows)
            buffer.clear()
            made
          case Machine.Words    => outputOf(Field.Words)(_ => true)(words)
          case Machine.Tex      => outputOf(Field.Main)(_ => true)(tex => s"$tex ")
          case Machine.TightTex => outputOf(Field.Main)(!Set("", "0")(_))(tex => s"$tex ")
          case Machine.Unit     =>
            val made = unit
            buffer.clear()
            made
          case Machine.UnitPart =>
            val made = buffer
              .get(Field.Upright)
              .filter(_.nonEmpty)
              .fold(Vector.empty): text =>
                inBraces(text).fold(one(upright(text)))(read(_, Machine.Unit, depth))
            buffer.clear()
            made
          case _ => Vector.empty

      private def outputOf(field: Field)(holds: String => Boolean)(
          written: String => String
      ): Vector[Part] =
        val text = buffer.get(field).filter(holds)
        if text.nonEmpty then buffer.clear()
        text.map(text => Part(written(text))).toVector

      // Formulas

      /** The parts of `chemfive`. */
      private def formula(follows: Int): Vector[Part] =
        import Field.*
        if follows == ChemAction.Follows.Nothing && !OfFormula.exists(buffer.has) then Vector.empty
        else
          val skip = if buffer.isAfterBlank then one("~") else Vector.empty
          val hasMain = Vector(Main, Below, Above).exists(buffer.has)
          val hasBefore = buffer.has(AboveBefore) || buffer.has(BelowBefore)
          if !hasMain && !hasBefore && follows != ChemAction.Follows.Bond then move(Amount, Main)
          else if !hasMain && hasBefore then
            move(Amount, Main)
            move(AboveBefore, Above)
            move(BelowBefore, Below)
          else if buffer.has(Main) && buffer.style == Style.KroegerVink then
            if OxidationState.find(buffer.text(Above), 0, Translation.this).nonEmpty then
              buffer.style = Style.Oxidation
            else if !buffer.has(Below) then buffer.style = Style.Charge
          skip :+ Part(fiveParts)

      private def move(from: Field, to: Field): Unit =
        buffer.set(to, buffer.get(from))
        buffer.set(from, None)

      private def fiveParts: String =
        val amount = inner(buffer.text(Field.Amount), Machine.Amount)
        val aboveBefore = inner(buffer.text(Field.AboveBefore), Machine.Above)
        val belowBefore = inner(buffer.text(Field.BelowBefore), Machine.Below)
        val main = inner(buffer.text(Field.Main), Machine.Letters)
        val below = inner(buffer.text(Field.Below), Machine.Below)
        val ofAbove =
          if buffer.style == Style.Oxidation then Machine.Oxidation else Machine.Above
        val above = inner(buffer.text(Field.Above), ofAbove)
        val before =
          if aboveBefore.isEmpty && belowBefore.isEmpty then ""
          else
            s"$HighA^{\\hphantom{$aboveBefore}}_{\\hphantom{$belowBefore}}\\mkern{-1.5mu}$HighA" +
              s"^{\\smash[t]{\\vphantom{2}}\\llap{$aboveBefore}}" +
              s"_{\\vphantom{2}\\llap{\\smash[t]{$belowBefore}}}"
        val up = if above.isEmpty then "" else s"^{$above}"
        val down = if below.isEmpty then "" else s"_{\\smash[t]{$below}}"
        def high(script: String) = if script.isEmpty then "" else HighA + script
        val scripts = buffer.style match
          case Style.KroegerVink => high(up + down)
          case Style.Oxidation   => high(up) + high(down)
          case Style.Charge      => high(down) + high(up)
        val first = if amount.isEmpty then "" else s"${signInBraces(amount)}\\,"
        s"$first$before${signInBraces(main)}$scripts"

      private def signInBraces(tex: String): String =
        if tex.startsWith("+") || tex.startsWith("-") then s"{$tex}" else tex

      private def mainAfterAbove(text: String): Vector[Part] =
        val above = buffer.text(Field.Above)
        val made =
          if Count.matcher(above).matches then
            buffer.set(Field.Above, None)
            val before = output(ChemAction.Follows.Nothing) :+ Part(ChemSign.Tiny.tex)
            buffer.add(Field.AboveBefore, above)
            before
          else output(ChemAction.Follows.Nothing)
        buffer.add(Field.Main, text)
        made

      private def dashAfter(dash: String, isAfterAbove: Boolean): Vector[Part] =
        val main = buffer.text(Field.Main)
        def found(pattern: ChemPattern) = pattern.find(main, 0, Translation.this)
        val orbital = found(Orbital)
        val letter = found(LatinLetter)
        val isGreek = Bytes.text(main).nonEmpty && found(GreekLetter).nonEmpty
        val isHyphen = dash == "-" && (orbital.exists(_.end == main.length) || isGreek ||
          letter.nonEmpty || found(LetterInDollars).nonEmpty)
        val isAlone = !OfFormula.filter(_ != Field.Main).exists(buffer.has)
        if isHyphen then
          if isAlone && orbital.isEmpty && letter.nonEmpty then
            buffer.set(Field.Main, Some(s"$$$main$$"))
          output(ChemAction.Follows.Nothing) :+ Part(ChemSign.Hyphen.tex)
        else if isAfterAbove && Digits.matcher(buffer.text(Field.Above)).matches then
          buffer.add(Field.Above, dash)
          output(ChemAction.Follows.Nothing)
        else output(ChemAction.Follows.Nothing) :+ Part(bond("-"))

      private def comma(text: String): String =
        // `rtrim` leaves a form feed.
        val sign = text.reverse.dropWhile(char => Bytes.isBlank(char) && char != '\f').reverse
        val space = if sign != text && buffer.level == 0 then "6mu" else "3mu"
        s"{$sign}\\mkern{$space} "

      private def pair(command: String, found: Found): String =
        val first = inner(found.part(0), Machine.Compound)
        val second = inner(found.part(1), Machine.Compound)
        val between = if command == "underbrace" then "_" else ""
        s"\\$command{$first}$between{$second}"

      private def words(text: String): String =
        if text.exists("^_".contains(_)) then
          val shown = replacedOnce(replacedOnce(text, " ", "~"), "-", "\\text{-}")
          s"\\mathrm{$shown}"
        else s"\\text{$text}"

      private def replacedOnce(text: String, part: String, by: String): String =
        text.indexOf(part) match
          case -1 => text
          case at => text.take(at) + by + text.drop(at + part.length)

      private def upright(text: String): String = s"\\mathrm{$text}"

      private def bond(kind: String): String = known(Bonds.get(kind))

      private def operator(kind: String): String = known(Operators.get(kind))

      // Arrows

      private def arrow: String =
        def label(field: Field, kind: Field): String =
          val text = buffer.text(field)
          buffer.get(kind) match
            case Some("M") => inner(text, Machine.Tex)
            case Some("T") => words(text)
            case _         => inner(text, Machine.Compound)
        val over = label(Field.OverArrow, Field.OverArrowKind)
        val under = label(Field.UnderArrow, Field.UnderArrowKind)
        val sign = buffer.text(Field.Arrow)
        val name = known(Arrows.get(sign))
        val tex =
          if over.isEmpty && under.isEmpty then s"\\long$name"
          else if StackedArrows(sign) then
            val above = if over.isEmpty then s"\\long$name" else s"\\overset{$over}{\\long$name}"
            val space = if sign == "<-->" then "2mu" else "6mu"
            if under.isEmpty then above else s"\\underset{\\lower{$space}{$under}}{$above}"
          else s"\\x$name${if under.isEmpty then "" else s"[{$under}]"}{$over}"
        s" {}\\mathrel{$tex}{} "

      // Numbers

      private def half(text: String): Vector[Part] =
        val sign = text.takeWhile("+-".contains(_))
        val fraction = Fraction.matcher(text.drop(sign.length))
        if !fraction.matches then unreadable()
        def group(name: String) = Option(fraction.group(name)).map(_.replace("$", ""))
        val tex =
          s"\\frac{${group("above").getOrElse("")}}{${group("below").getOrElse("")}}"
        (Vector(sign).filter(_.nonEmpty) ++ Vector(inAllStyles(tex)) ++
          group("letter").map(letter => s"$letter ")).map(Part(_))

      /** As large as the text allows. */
      private def inAllStyles(tex: String): String =
        s"\\mathchoice{\\textstyle$tex}{$tex}{$tex}{$tex}"

      private def signOf(text: String): String =
        if text == "+-" || text == "+/-" then "\\pm " else text

      private def numberWithExponent(found: Found): Vector[Part] =
        found.parts match
          case Vector(sign, number, doubt, letter, times, exponent) =>
            val whole =
              if number.isEmpty then Vector.empty
              else
                val inBrackets =
                  if doubt.exists(",.".contains(_)) then read(doubt, Machine.UnitNumber, depth)
                  else shown(doubt)
                val dot = if letter == "e" || times == "*" then ChemSign.Dot else ChemSign.Times
                val multiplied = if letter.isEmpty && times.isEmpty then "" else dot.tex
                read(number, Machine.UnitNumber, depth) ++ inBrackets ++ shown(multiplied)
            shown(signOf(sign)) ++ whole ++
              shown(if exponent.isEmpty then "" else s"10^{$exponent}")
          case _ => unreadable()

      private def shown(tex: String): Vector[Part] =
        Option.when(tex.nonEmpty)(Part(tex)).toVector

      private def power(found: Found): Vector[Part] =
        found.parts match
          case Vector(sign, number, exponent) =>
            one(signOf(sign)) ++ read(number, Machine.UnitNumber, depth) ++ one(s"^{$exponent}")
          case _ => unreadable()

      /** Digits in threes, when they are more than four: from the point on both sides of it. */
      private def digits(isWhole: Boolean): Vector[Part] =
        val text = buffer.text(Field.Words)
        buffer.clear()
        if text.length <= MostTogether then one(text)
        else
          val first = if isWhole then (text.length - 1) % Together + 1 else Together
          val groups = text.take(first) +: text.drop(first).grouped(Together).toVector
          groups.map(Part(_)).flatMap(Vector(Part(ChemSign.Thousands.tex), _)).drop(1)

      // Units

      /** The text in the braces that `text` is, if it is so. */
      private def inBraces(text: String): Option[String] =
        InBraces.find(text, 0, Translation.this).filter(_.end == text.length).map(_.text)

      private def unit: Vector[Part] =
        def bare(field: Field) =
          buffer.get(field).map(text => inBraces(text).getOrElse(text))
        val above = bare(Field.Above).map: text =>
          // Fahrenheit is written as Celsius above a slash or without one.
          degreesIn(degreesIn(text, 'C', 'C'), 'F', 'C')
        val below = bare(Field.Below).map: text =>
          degreesIn(degreesIn(text, 'C', 'C'), 'F', 'F')
        below match
          case None        => read(above.getOrElse(""), Machine.UnitPart, depth)
          case Some(below) =>
            val first = read(above.getOrElse(""), Machine.Unit, depth)
            val second = read(below, Machine.Unit, depth)
            if buffer.text(Field.Main) == "//" then
              one(inAllStyles(s"\\frac{${joined(first)}}{${joined(second)}}"))
            else
              val isWide = first.sizeIs > 1 || second.sizeIs > 1
              val slash = if isWide then ChemSign.WideSlash else ChemSign.Slash
              first ++ one(slash.tex) ++ second

      private def degreesIn(text: String, unit: Char, written: Char): String =
        Vector(s"$DegreeSign$unit", s"^o$unit", s"^{o}$unit").foldLeft(text): (text, sign) =>
          text.replace(sign, s"{}^{\\circ}$written")

  private val FirstState = "0"

  /** How often a machine may stay at a place (`$watchdog`). */
  private val MostTimes = 10

  /** So many characters are gone over in the time of a step. */
  private val CharactersInStep = 16
  private val FirstOfMore = '\u0080'
  private val Dash = Pattern.compile("\u00e2\u0080[\u0090\u0093\u0094]|\u00e2\u0088\u0092")
  private val EllipsisSign = "\u00e2\u0080\u00a6"
  private val DegreeSign = "\u00c2\u00b0"

  /** What holds scripts at the height of a capital letter. */
  private val HighA = "{\\vphantom{A}}"
  private val OfFormula = Vector(
    Field.Amount,
    Field.AboveBefore,
    Field.BelowBefore,
    Field.Main,
    Field.Below,
    Field.Above
  )

  private val Count = Pattern.compile("[1-9][0-9]*+")
  private val Digits = Pattern.compile("[0-9]++")
  private val Fraction = Pattern.compile(
    "(?<above>[0-9]++|\\$[a-z]\\$|[a-z])/(?<below>[0-9]++)(?<letter>\\$[a-z]\\$|[a-z])?"
  )
  private val MostTogether = 4
  private val Together = 3

  private val OxidationState = ChemPatterns("d-oxidation$")
  private val Orbital = ChemPatterns("orbital")
  private val GreekLetter = ChemPatterns("one lowercase greek letter $")
  private val LatinLetter = ChemPatterns("one lowercase latin letter $")
  private val LetterInDollars = ChemPatterns("$one lowercase latin letter$ $")
  private val InBraces = ChemPatterns("{(...)}")

  /** `getArrow`. The table finds arrows of Unicode too, for which mhchem has no TeX here: the names
    * of its letters are written wrong.
    */
  private val Arrows = Map(
    "->" -> "rightarrow",
    "<-" -> "leftarrow",
    "<->" -> "leftrightarrow",
    "<-->" -> "leftrightarrows",
    "<=>" -> "rightleftharpoons",
    "<=>>" -> "Rightleftharpoons",
    "<<=>" -> "Leftrightharpoons"
  )

  /** Those that have their texts above and below them, not within. */
  private val StackedArrows = Set("<=>", "<=>>", "<<=>", "<-->")

  /** `getBond` */
  private val Bonds =
    def high(size: String) = s"\\raise{.${size}em}"
    def low(size: String) = s"\\rlap{\\lower{.${size}em}{-}}"
    val threeLines = s"{${low("2")}\\rlap{${high("2")}{\\tripledash}}-}"
    Map(
      "1" -> "{-}",
      "-" -> "{-}",
      "2" -> "{=}",
      "=" -> "{=}",
      "3" -> "{\\equiv}",
      "#" -> "{\\equiv}",
      "~" -> "{\\tripledash}",
      "~-" -> s"{${low("1")}${high("1")}{\\tripledash}}",
      "~--" -> threeLines,
      "~=" -> threeLines,
      "-~-" -> s"{${low("2")}\\rlap{${high("2")}{-}}\\tripledash}",
      "..." -> "{{\\cdot}{\\cdot}{\\cdot}}",
      "...." -> "{{\\cdot}{\\cdot}{\\cdot}{\\cdot}}",
      "->" -> "{\\rightarrow}",
      "<-" -> "{\\leftarrow}",
      "<" -> "{<}",
      ">" -> "{>}"
    )

  /** `getOperator` */
  private val Operators =
    def relation(tex: String) = s" {}$tex{} "
    Map(
      "+" -> relation("+"),
      "-" -> relation("-"),
      "=" -> relation("="),
      "<" -> relation("<"),
      ">" -> relation(">"),
      "<<" -> relation("\\ll"),
      ">>" -> relation("\\gg"),
      "\\pm" -> relation("\\pm"),
      "\\approx" -> relation("\\approx"),
      "$\\approx$" -> relation("\\approx"),
      "v" -> " \\downarrow{} ",
      "(v)" -> " \\downarrow{} ",
      "^" -> " \\uparrow{} ",
      "(^)" -> " \\uparrow{} "
    )
