package ua.org.wikimedia.mediawiki4s.wikitext.math

import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.boundary
import scala.util.boundary.Label

import FormulaError.{Other, OverLimit, Syntax, UnknownFunction}
import Tex.*
import chem.{ChemFailure, Chemistry, Machine}

/** What a formula may have.
  *
  * @param hasChemistry
  *   whether the commands of mhchem may stand in it (`<chem>`, `<math chem>`)
  */
private[math] final case class TexRules(
    hasChemistry: Boolean = false,
    limits: FormulaLimits = FormulaLimits.Default
)

/** Reads a formula by the grammar of the extension Math (`src/WikiTexVC/parser.pegjs`), whose rules
  * are named in the comments. The grammar tries its rules in order and stops at the first unknown
  * command that it comes to, so the order here is its order.
  */
private[math] object TexReader:

  def read(
      tex: String,
      rules: TexRules = TexRules(),
      page: StepsOfPage = StepsOfPage()
  ): Either[FormulaError, Group] =
    if tex.length > rules.limits.length then Left(OverLimit("length"))
    else
      attempt(tex, Budget(rules.limits, page), takesOld = false)
        // `TexVC::check`: the commands of the old texvc are taken only in a second reading.
        .orElse(attempt(tex, Budget(rules.limits, page), takesOld = true))
        .getOrElse(Left(Syntax))
        .flatMap(allowed(_, rules))

  /** `None` when a command of the old texvc stands in the way. */
  private def attempt(
      tex: String,
      budget: Budget,
      takesOld: Boolean
  ): Option[Either[FormulaError, Group]] =
    boundary[Option[Either[FormulaError, Group]]]:
      Some(Reading(tex, budget, takesOld).whole.toRight(Syntax))

  /** `TexVC::postProcess`. */
  private def allowed(tree: Group, rules: TexRules): Either[FormulaError, Group] =
    def has(group: Command.Group): Boolean =
      tree.hasWord(word => Commands.of(word).exists(_.is(group)))
    if !rules.hasChemistry && has(Command.Group.MhchemRequired) then
      Left(Other("mhchem package required."))
    else if has(Command.Group.IntentRequired) then Left(Other("virtual intent package required."))
    else Right(tree)

  private type Stop = Label[Option[Either[FormulaError, Group]]]

  private final case class Read[+A](value: A, end: Int)

  /** @param start
    *   how deep in other parts the text stands: that of chemistry is read by itself
    */
  private final class Reading(tex: String, budget: Budget, takesOld: Boolean, start: Int = 0)(using
      Stop
  ):

    /** What `lit` gave at a position. Rules that begin alike read the same part again. */
    private val litAt = mutable.LongMap.empty[Option[Read[Tex]]]

    private def fail(error: FormulaError): Nothing = boundary.break(Some(Left(error)))

    private def failOld(): Nothing = boundary.break(None)

    /** `start`, `tex_expr` */
    def whole: Option[Group] =
      val first = expr(blanks(0), start, takesClose = true)
      if first.end == tex.length then Some(sideBySide(first.value))
      else
        for
          infix <- infixAfter(first, start)
          if infix.end == tex.length
        yield group(infix.value)

    /** `ne_expr FUN_INFIX ne_expr`, of which the first is read. */
    private def infixAfter(first: Read[Vector[Tex]], depth: Int): Option[Read[Tex]] =
      for
        sign <- commandAt(first.end) if first.value.nonEmpty && sign.value.is(Command.Group.Infix)
        second = expr(blanks(sign.end), depth, takesClose = true) if second.value.nonEmpty
      yield Read(
        Infix(
          sign.value.name,
          sideBySide(first.value),
          sideBySide(second.value)
        ),
        second.end
      )

    // Blanks and commands

    /** `_` */
    @tailrec private def blanks(at: Int): Int =
      if at < tex.length && Blanks.contains(tex.charAt(at)) then blanks(at + 1) else at

    private def charAt(at: Int): Option[Char] = Option.when(at < tex.length)(tex.charAt(at))

    /** `generic_func`, not yet with the blanks after it. */
    private def nameAt(at: Int): Option[Read[String]] =
      Option
        .when(tex.startsWith("\\", at))(lettersEnd(at + 1))
        .filter(_ > at + 1)
        .map(end => Read(tex.substring(at, end), end))

    @tailrec private def lettersEnd(at: Int): Int =
      if at < tex.length && isLetter(tex.charAt(at)) then lettersEnd(at + 1) else at

    private def commandAt(at: Int): Option[Read[Command]] =
      for
        name <- nameAt(at)
        command <- Commands.of(name.value)
      yield Read(command, name.end)

    /** `char` and the blanks after it. */
    private def sign(at: Int, char: Char): Option[Int] =
      Option.when(charAt(at).contains(char))(blanks(at + 1))

    // Expressions

    /** `expr`, and `expr_nosqc` without `takesClose`: whether `]` may stand in it. */
    private def expr(at: Int, depth: Int, takesClose: Boolean): Read[Vector[Tex]] =
      @tailrec def next(at: Int, done: Vector[Tex]): Read[Vector[Tex]] =
        scripted(at, depth, takesClose) match
          case Some(read) => next(read.end, done :+ read.value)
          case None       =>
            commandAt(at).filter(_.value.is(Command.Group.Declaration)) match
              case Some(name) =>
                deeper(depth)
                val inner = expr(blanks(name.end), depth + 1, takesClose)
                val group = sideBySide(inner.value)
                Read(done :+ Declaration(name.value.name, group), inner.end)
              case None => Read(done, at)
      next(at, Vector.empty)

    private def deeper(depth: Int): Unit =
      if depth >= budget.limits.depth then fail(OverLimit("depth"))

    /** `lit_aq` and `litsq_aq`: a part with its scripts, of which there is at most one of each. */
    private def scripted(at: Int, depth: Int, takesClose: Boolean): Option[Read[Tex]] =
      val base = lit(at, depth).orElse:
        if takesClose then sign(at, ']').map(Read(Literal("]"), _)) else None
      val start = base.fold(at)(_.end)
      def scripts(down: Option[Read[Tex]], up: Option[Read[Tex]], end: Int): Option[Read[Tex]] =
        val whole = Scripts(base.fold(group())(_.value), down.map(_.value), up.map(_.value))
        Some(Read(whole, end))
      script(start, '_', depth) match
        case Some(down) =>
          val up = script(down.end, '^', depth)
          scripts(Some(down), up, up.getOrElse(down).end)
        case None =>
          script(start, '^', depth) match
            case Some(up) =>
              val down = script(up.end, '_', depth)
              scripts(down, Some(up), down.getOrElse(up).end)
            case None => base

    /** `SUB lit`, `SUP lit` */
    private def script(at: Int, mark: Char, depth: Int): Option[Read[Tex]] =
      sign(at, mark).flatMap(lit(_, depth))

    // `lit`

    private def lit(at: Int, depth: Int): Option[Read[Tex]] =
      if !budget.takes(1) then fail(OverLimit("steps"))
      litAt.getOrElse(
        at, {
          deeper(depth)
          val read = charAt(at).flatMap: char =>
            if char == '\\' then nameAt(at).fold(escaped(at))(command(at, _, depth + 1))
            else plain(at, char, depth + 1)
          litAt.update(at, read)
          read
        }
      )

    private def literal(text: String, end: Int): Option[Read[Tex]] =
      Some(Read(Literal(text), blanks(end)))

    /** What begins with no `\`. */
    private def plain(at: Int, char: Char, depth: Int): Option[Read[Tex]] =
      if tex.startsWith(":=", at) then literal(":=", at + Pair)
      else if isLetter(char) || Signs.contains(char) then literal(char.toString, at + 1)
      else if OldSigns.contains(char) then
        if takesOld then literal(s"\\$char", at + 1) else failOld()
      else if char == '{' then braces(at, depth)
      else None

    /** `CURLY_OPEN expr CURLY_CLOSE`, `CURLY_OPEN ne_expr FUN_INFIX ne_expr CURLY_CLOSE` */
    private def braces(at: Int, depth: Int): Option[Read[Tex]] =
      val inner = expr(blanks(at + 1), depth, takesClose = true)
      sign(inner.end, '}') match
        case Some(end) => Some(Read(Group(inner.value, isCurly = true), end))
        case None      =>
          for
            infix <- infixAfter(inner, depth)
            end <- sign(infix.end, '}')
          yield Read(infix.value, end)

    /** `\` and a sign that is no letter. */
    private def escaped(at: Int): Option[Read[Tex]] =
      charAt(at + 1)
        .filter(EscapedSigns.contains(_))
        .flatMap(char => literal(s"\\$char", at + Pair))

    /** A command, which `name` is, with what it takes. */
    private def command(at: Int, name: Read[String], depth: Int): Option[Read[Tex]] =
      val after = blanks(name.end)
      if name.value == Begin then environment(at, after, depth)
      else
        Commands.of(name.value) match
          case Some(command) => known(command, after, depth)
          // The table has \begin; the extension adds \end to the commands that it knows.
          case None if name.value == End => None
          case None                      => fail(UnknownFunction(name.value))

    /** The rules of `lit` for a command of the table, in their order. */
    private def known(command: Command, after: Int, depth: Int): Option[Read[Tex]] =
      import Command.{Field, Group as In}
      val name = command.name
      def text(field: Field): Option[String] = command.texts.get(field)
      def ifIs(group: In)(read: => Option[Read[Tex]]): Option[Read[Tex]] =
        if command.is(group) then read else None
      def call(count: Int, form: CallForm, as: String = name): Option[Read[Tex]] =
        arguments(after, count, depth).map(read => Read(Call(as, read.value, form), read.end))

      ifIs(In.Nullary)(literal(s"$name ", after))
        .orElse(ifIs(In.InMbox)(literal(s"\\mbox{$name} ", after)))
        .orElse(if name == Mbox then lettersInMbox(after) else None)
        .orElse(ifIs(In.Color)(color(name, after)))
        .orElse(ifIs(In.DefineColor)(definedColor(name, after)))
        .orElse(ifIs(In.LatexFunction)(literal(name + spaceBefore(after), after)))
        .orElse(text(Field.Alias).map(alias => Read(ofAlias(alias), after)))
        .orElse:
          text(Field.OldAlias).map: alias =>
            if takesOld then Read(ofAlias(alias), after) else failOld()
        .orElse:
          ifIs(In.MediaWikiFunction):
            val word = Literal(name.stripPrefix("\\"))
            Some(Read(Call(OperatorName, Vector(word), CallForm.Loose), after))
        .orElse(ifIs(In.Delimiter)(literal(s"$name ", after)))
        .orElse(text(Field.DelimiterAlias).flatMap(alias => literal(s"$alias ", after)))
        .orElse:
          ifIs(In.Big):
            delimiter(after).map(read => Read(Big(name, read.value), read.end))
        .orElse(ifIs(In.Left)(fenced(after, depth)))
        .orElse(ifIs(In.OneOptional)(optional(name, after, depth)))
        .orElse(ifIs(In.One)(call(1, CallForm.Plain)))
        .orElse:
          text(Field.OldFunction).flatMap: other =>
            if takesOld then call(1, CallForm.Plain, other) else failOld()
        .orElse(ifIs(In.OneLoose)(call(1, CallForm.Loose)))
        .orElse(ifIs(In.Mhchem)(chemistry(name, after, depth)))
        .orElse(ifIs(In.Two)(call(Pair, CallForm.Plain)))
        .orElse(ifIs(In.Four)(call(FourArguments, CallForm.Plain)))
        .orElse(ifIs(In.TwoLoose)(call(Pair, CallForm.Loose)))
        .orElse(ifIs(In.Box)(box(name, after)))

    private def arguments(at: Int, count: Int, depth: Int): Option[Read[Vector[Tex]]] =
      @tailrec def next(at: Int, done: Vector[Tex]): Option[Read[Vector[Tex]]] =
        if done.sizeIs == count then Some(Read(done, at))
        else
          lit(at, depth) match
            case Some(read) => next(read.end, done :+ read.value)
            case None       => None
      next(at, Vector.empty)

    /** The space after the name of a function, as `\sin`, which a bracket after it takes away. */
    private def spaceBefore(at: Int): String =
      if charAt(at).exists("([".contains(_)) || tex.startsWith("\\{", at) then "" else " "

    /** The one part that an alias of the table stands for. */
    private def ofAlias(alias: String): Tex =
      Reading(alias, budget, takesOld).whole
        .flatMap(_.parts.headOption)
        .getOrElse(fail(Syntax))

    /** `"\\mbox" "{" nullary_macro_in_mbox "}"`: a letter as this reader writes it itself, with no
      * blanks before it.
      */
    private def lettersInMbox(at: Int): Option[Read[Tex]] =
      for
        open <- charAt(at) if open == '{'
        letter <- commandAt(at + 1) if letter.value.is(Command.Group.InMbox)
        end <- sign(blanks(letter.end), '}')
      yield Read(Literal(s"\\mbox{${letter.value.name}} "), end)

    /** `DELIMITER` or `SQ_CLOSE`, for `\big`, `\left` and `\right` */
    private def delimiter(at: Int): Option[Read[String]] =
      charAt(at).flatMap:
        case '\\' =>
          nameAt(at) match
            case None =>
              charAt(at + 1)
                .filter(EscapedDelimiters.contains(_))
                .map(char => Read(s"\\$char", blanks(at + Pair)))
            case Some(name) =>
              val command = Commands.of(name.value)
              command
                .filter(_.is(Command.Group.Delimiter))
                .map(_.name)
                .orElse(command.flatMap(_.texts.get(Command.Field.DelimiterAlias)))
                .map(sign => Read(s"$sign ", blanks(name.end)))
        case char if PlainDelimiters.contains(char) || char == ']' =>
          Some(Read(char.toString, blanks(at + 1)))
        case _ => None

    /** `left expr right` */
    private def fenced(at: Int, depth: Int): Option[Read[Tex]] =
      for
        left <- delimiter(at)
        inner = expr(left.end, depth, takesClose = true)
        name <- commandAt(inner.end) if name.value.is(Command.Group.Right)
        right <- delimiter(blanks(name.end))
      yield Read(
        Fenced(left.value, right.value, sideBySide(inner.value)),
        right.end
      )

    /** `FUN_AR1opt expr_nosqc SQ_CLOSE lit`: `\sqrt[3]{2}` */
    private def optional(name: String, at: Int, depth: Int): Option[Read[Tex]] =
      for
        open <- sign(at, '[')
        inner = expr(open, depth, takesClose = false)
        close <- sign(inner.end, ']')
        argument <- lit(close, depth)
      yield Read(
        Call(
          name,
          Vector(Group(inner.value, isCurly = true), argument.value),
          CallForm.Optional
        ),
        argument.end
      )

    /** `BOX` */
    private def box(name: String, at: Int): Option[Read[Tex]] =
      Option
        .when(charAt(at).contains('{'))(boxEnd(at + 1))
        .filter(_ > at + 1)
        .flatMap: end =>
          sign(end, '}').map(Read(Box(name, tex.substring(at + 1, end)), _))

    @tailrec private def boxEnd(at: Int): Int =
      if at < tex.length && isInBox(tex.charAt(at)) then boxEnd(at + 1) else at

    /** `RAW_GROUP`, `RAW_TOKEN`: the text of `\ce` as it is written. */
    private def rawArgument(at: Int): Option[Read[String]] =
      @tailrec def close(at: Int, open: Int): Option[Int] =
        charAt(at) match
          case Some('\\') => if at + 1 < tex.length then close(at + Pair, open) else None
          case Some('{')  => close(at + 1, open + 1)
          case Some('}') if open == 0 => Some(at)
          case Some('}')              => close(at + 1, open - 1)
          case Some(_)                => close(at + 1, open)
          case None                   => None
      charAt(at).flatMap:
        case '{'  => close(at + 1, 0).map(end => Read(tex.substring(at + 1, end), blanks(end + 1)))
        case '\\' => nameAt(at).map(read => Read(read.value, blanks(read.end)))
        case '}'  => None
        case _    =>
          val end = tex.offsetByCodePoints(at, 1)
          Some(Read(tex.substring(at, end), blanks(end)))

    /** `mhchem` of the grammar: the argument as the TeX that it is translated into, or, when that
      * cannot be read, as TeX itself.
      */
    private def chemistry(name: String, at: Int, depth: Int): Option[Read[Tex]] =
      rawArgument(at).map: argument =>
        val machine = if name == Unit then Machine.Unit else Machine.Compound
        val translated =
          Chemistry.tex(argument.value, machine, budget, depth) match
            case Right(tex)                         => inner(tex, depth)
            case Left(ChemFailure.Unreadable)       => None
            case Left(ChemFailure.Broken)           => fail(FormulaError.Chemistry)
            case Left(ChemFailure.OverLimit(limit)) => fail(OverLimit(limit))
        val call = translated.flatMap(_.toOption) match
          case Some(tree) => Call(name, Vector(tree), CallForm.Translated)
          case None       =>
            inner(argument.value, depth) match
              case Some(Right(tree)) =>
                Call(name, Vector(tree.copy(isCurly = true)), CallForm.Plain)
              case Some(Left(error)) => fail(error)
              case None              => failOld()
        Read(call, argument.end)

    /** `text` read as a formula within this one; a limit that it passes is that of the whole. */
    private def inner(text: String, depth: Int): Option[Either[FormulaError, Group]] =
      if text.length > budget.limits.length then fail(OverLimit("length"))
      val read = boundary[Option[Either[FormulaError, Group]]]:
        Some(Reading(text, budget, takesOld, depth).whole.toRight(Syntax))
      read match
        case Some(Left(error @ OverLimit(_)))   => fail(error)
        case Some(Left(FormulaError.Chemistry)) => fail(FormulaError.Chemistry)
        case other                              => other

    // Colours

    private def matched(pattern: Pattern, at: Int): Option[Read[Vector[String]]] =
      val matcher = pattern.matcher(tex).region(at, tex.length)
      Option.when(matcher.lookingAt()):
        val groups = (1 to matcher.groupCount).map(index => Option(matcher.group(index))).toVector
        Read(groups.flatten, matcher.end)

    /** `COLOR` */
    private def color(name: String, at: Int): Option[Read[Tex]] =
      matched(ColorPatterns.Named, at)
        .map(read => Read(s"{${read.value.mkString}}", read.end))
        .orElse:
          for
            kind <- matched(ColorPatterns.Bracketed, at)
            values <- colorValues(kind.value.mkString, kind.end)
          yield Read(s"[${values.value.kind}]${values.value.text}", values.end)
        .map(read => Read(Literal(s"$name ${read.value}"), read.end))

    /** `DEFINECOLOR` */
    private def definedColor(name: String, at: Int): Option[Read[Tex]] =
      for
        defined <- matched(ColorPatterns.Defined, at)
        kind <- matched(ColorPatterns.Kind, defined.end)
        values <- colorValues(kind.value.mkString, kind.end)
        color = s"{${defined.value.mkString}}{${values.value.kind}}${values.value.text}"
      yield Read(Literal(s"$name $color"), values.end)

    private final case class ColorValues(kind: String, text: String)

    /** The values of a colour by its kind. RGB is written as rgb, as the grammar has it. */
    private def colorValues(kind: String, at: Int): Option[Read[ColorValues]] =
      def values(as: String, pattern: Pattern): Option[Read[ColorValues]] =
        matched(pattern, at).map: read =>
          Read(ColorValues(as, read.value.mkString("{", ",", "}")), read.end)
      kind match
        case "rgb" => values("rgb", ColorPatterns.Rgb)
        case "RGB" =>
          matched(ColorPatterns.Rgb255, at)
            .filter(_.value.forall(_.toInt <= MaxOfRgb))
            .map: read =>
              val shares = read.value.map(value => PhpNumber.text(value.toDouble / MaxOfRgb))
              Read(ColorValues("rgb", shares.mkString("{", ",", "}")), read.end)
        case _ =>
          kind.toLowerCase match
            case "named" => values("named", ColorPatterns.Named)
            case "gray"  => values("gray", ColorPatterns.Gray)
            case "cmyk"  => values("cmyk", ColorPatterns.Cmyk)
            case _       => None

    // Environments

    /** `BEGIN_… END_…`; `at` is that of the `\begin` and `after` that of what follows it. */
    private def environment(at: Int, after: Int, depth: Int): Option[Read[Tex]] =
      val read = for
        name <- environmentName(after)
        kind <- Environments.get(name.value)
        start = if kind.takesPosition then positionEnd(name.end) else name.end
        columns = columnsAt(start, kind.columns)
        if columns.nonEmpty || !kind.needsColumns
        rows = matrix(columns.fold(start)(_.end), depth)
        ending <- nameAt(rows.end) if ending.value == End
        closing <- environmentName(blanks(ending.end)) if closing.value == name.value
      yield Read(Matrix(kind.name, columns.map(_.value), rows.value), closing.end)
      read.orElse:
        // `"\\begin{" alpha+ "}"`, without blanks
        val open = at + Begin.length
        val end = if tex.startsWith("{", open) then lettersEnd(open + 1) else open
        if end > open + 1 && tex.startsWith("}", end) then
          fail(UnknownFunction(tex.substring(at, end + 1)))
        else None

    /** `"{matrix}" _` */
    private def environmentName(at: Int): Option[Read[String]] =
      val end = if tex.startsWith("{", at) then lettersEnd(at + 1) else at
      Option.when(end > at && tex.startsWith("}", end)):
        Read(tex.substring(at + 1, end), blanks(end + 1))

    /** `opt_pos` */
    private def positionEnd(at: Int): Int =
      val end = for
        open <- sign(at, '[')
        place <- charAt(open) if "tcb".contains(place)
        close <- sign(blanks(open + 1), ']')
      yield close
      end.getOrElse(at)

    private def columnsAt(at: Int, columns: Columns): Option[Read[String]] =
      columns match
        case Columns.No     => None
        case Columns.Number =>
          matched(ColumnCount, at).map(read => Read(read.value.mkString, read.end))
        case Columns.Kinds =>
          for
            open <- sign(at, '{')
            end <- manyColumns(open, 0)
            close <- sign(end, '}')
          yield Read(tex.substring(open, end), close)

    /** `one_col+` */
    private def manyColumns(at: Int, depth: Int): Option[Int] =
      @tailrec def next(at: Int): Int =
        column(at, depth) match
          case Some(end) => next(end)
          case None      => at
      column(at, depth).map(next)

    /** `one_col` */
    private def column(at: Int, depth: Int): Option[Int] =
      deeper(depth)
      def braced(at: Int): Option[Int] =
        for
          open <- sign(at, '{')
          end = boxEnd(open) if end > open
          close <- sign(end, '}')
        yield close
      charAt(at).flatMap:
        case 'l' | 'r' | 'c' => Some(blanks(at + 1))
        case '|'             => Some(blanks(at + (if tex.startsWith("||", at) then Pair else 1)))
        case 'p'             => braced(at + 1)
        case '@'             => braced(blanks(at + 1))
        case '*'             =>
          for
            count <- matched(ColumnCount, at + 1)
            end <- column(count.end, depth + 1).orElse(columnsInBraces(count.end, depth + 1))
          yield end
        case _ => None

    private def columnsInBraces(at: Int, depth: Int): Option[Int] =
      for
        open <- sign(at, '{')
        end <- manyColumns(open, depth)
        close <- sign(end, '}')
      yield close

    /** `matrix` */
    private def matrix(at: Int, depth: Int): Read[Vector[MatrixRow]] =
      @tailrec def rows(at: Int, done: Vector[MatrixRow]): Read[Vector[MatrixRow]] =
        val row = line(at, depth)
        if tex.startsWith(NextRow, row.end) then
          val after = row.end + NextRow.length
          val space = matched(RowSpace, after)
          val length = space.map(read => lengthOf(read.value))
          rows(blanks(space.fold(after)(_.end)), done :+ MatrixRow(row.value, length))
        else Read(done :+ MatrixRow(row.value, None), row.end)
      rows(at, Vector.empty)

    private def lengthOf(parts: Vector[String]): TexLength =
      parts match
        case Vector(sign, number, unit) => TexLength(sign, number, unit)
        case _                          => fail(Syntax)

    /** `line_start`, `line` */
    private def line(at: Int, depth: Int): Read[Vector[Group]] =
      @tailrec def lines(at: Int, count: Int): Read[Int] =
        commandAt(at).filter(_.value.is(Command.Group.HLine)) match
          case Some(read) => lines(blanks(read.end), count + 1)
          case None       => Read(count, at)
      @tailrec def cells(at: Int, before: Vector[Tex], done: Vector[Group]): Read[Vector[Group]] =
        val cell = expr(at, depth, takesClose = true)
        val all = done :+ sideBySide(before ++ cell.value)
        sign(cell.end, '&') match
          case Some(next) => cells(next, Vector.empty, all)
          case None       => Read(all, cell.end)
      val above = lines(at, 0)
      cells(above.end, Vector.fill(above.value)(MatrixRow.Line), Vector.empty)

  /** Parts without braces around them. */
  private def sideBySide(parts: Vector[Tex]): Group = Group(parts, isCurly = false)

  private def isLetter(char: Char): Boolean =
    (char >= 'a' && char <= 'z') || (char >= 'A' && char <= 'Z')

  private def isInBox(char: Char): Boolean =
    isLetter(char) || BoxSigns.contains(char) ||
      (char >= '\u0080' && char <= '\ud7ff') || char >= '\ue000'

  private val Blanks = " \t\n\r"

  /** The digits and signs of `LITERAL` and `DELIMITER` that are what they are. */
  private val Signs = "0123456789,:;?!'-+*=><~().[/|"
  private val PlainDelimiters = "().[/|"
  private val OldSigns = "%$"
  private val EscapedDelimiters = "{}|"
  private val EscapedSigns = ", ;!_#%$&" + EscapedDelimiters
  private val BoxSigns = "-0123456789+*,=():/;?.!'` []"
  private val Begin = "\\begin"
  private val End = "\\end"
  private val Mbox = "\\mbox"
  private val OperatorName = "\\operatorname"
  private val Unit = "\\pu"
  private val NextRow = "\\\\"
  private val FourArguments = 4

  /** Two characters read at once, or two arguments. */
  private val Pair = 2
  private val MaxOfRgb = 255

  private enum Columns:
    case No, Number, Kinds

  /** @param name
    *   what the environment is taken for
    */
  private final case class Environment(
      name: String,
      columns: Columns,
      needsColumns: Boolean = false,
      takesPosition: Boolean = false
  )

  private val Environments: Map[String, Environment] =
    val matrices = Vector("matrix", "pmatrix", "bmatrix", "Bmatrix", "vmatrix", "Vmatrix")
      .appended("smallmatrix")
      .map(name => name -> Environment(name, Columns.Kinds))
    matrices.toMap ++ Map(
      "array" ->
        Environment("array", Columns.Kinds, needsColumns = true, takesPosition = true),
      "align" -> Environment("aligned", Columns.No, takesPosition = true),
      "aligned" -> Environment("aligned", Columns.No, takesPosition = true),
      "alignat" -> Environment("alignedat", Columns.Number, needsColumns = true),
      "alignedat" -> Environment("alignedat", Columns.Number, needsColumns = true),
      "cases" -> Environment("cases", Columns.No)
    )

  /** Blanks in a pattern. */
  private val W = "[ \\t\\n\\r]*+"

  /** `alignat_spec`, and the number of `*{3}{c}`. */
  private val ColumnCount = Pattern.compile(s"\\{$W([0-9]++)$W\\}$W")

  /** `"[" LATEX_LENGTH "]"` */
  private val RowSpace = Pattern.compile(
    "\\[([+-]?+)([0-9]++\\.?+[0-9]*+|\\.[0-9]++)" +
      "(pt|pc|in|bp|cm|mm|dd|cc|sp|em|ex|mu|nd|nc|px)\\]"
  )

  private object ColorPatterns:
    /** `CNUM`, a number from 0 to 1. */
    private val Share = s"((?>0?\\.[0-9]++|[01]\\.?))$W"

    /** `CNUM255` */
    private val Byte = s"((?>0|[1-9](?:[0-9][0-9]?)?))$W"

    val Named: Pattern = Pattern.compile(s"\\{$W([a-zA-Z]++)$W\\}$W")
    val Gray: Pattern = Pattern.compile(s"\\{$W$Share(?:(?>0?\\.[0-9]++|[01]\\.?)$W)*+\\}")
    val Rgb: Pattern = Pattern.compile(s"\\{$W$Share,$W$Share,$W$Share\\}$W")
    val Rgb255: Pattern = Pattern.compile(s"\\{$W$Byte,$W$Byte,$W$Byte\\}$W")
    val Cmyk: Pattern = Pattern.compile(s"\\{$W$Share,$W$Share,$W$Share,$W$Share\\}$W")

    /** `[rgb]`, `{rgb}` */
    val Bracketed: Pattern = Pattern.compile(s"\\[$W([a-zA-Z]++)$W\\]$W")
    val Kind: Pattern = Pattern.compile(s"\\{$W([a-zA-Z]++)$W\\}$W")

    /** The name of a colour that is defined. */
    val Defined: Pattern = Named
