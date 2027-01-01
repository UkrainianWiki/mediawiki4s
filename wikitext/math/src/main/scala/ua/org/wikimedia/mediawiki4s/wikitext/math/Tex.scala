package ua.org.wikimedia.mediawiki4s.wikitext.math

/** A part of a formula, as the classes of `Nodes/` in the extension Math have it. */
private[math] enum Tex:

  /** A letter, a digit, a sign or a command without arguments; a command has a space after it, and
    * a colour its arguments.
    */
  case Literal(text: String)

  /** `\big(` */
  case Big(command: String, delimiter: String)

  /** `\text{…}` */
  case Box(command: String, words: String)

  /** `\bf …`, which holds to the end of its group. */
  case Declaration(command: String, argument: Group)

  /** What has a `_`, a `^` or both. */
  case Scripts(base: Tex, down: Option[Tex], up: Option[Tex])

  /** A command with its one, two or four arguments. */
  case Call(command: String, arguments: Vector[Tex], form: CallForm)

  /** `{a \over b}` */
  case Infix(command: String, before: Group, after: Group)

  /** `\left( … \right)` */
  case Fenced(left: String, right: String, inner: Group)

  /** An environment; `columns` are those that it is given, as they are written. */
  case Matrix(name: String, columns: Option[String], rows: Vector[MatrixRow])

  /** Parts side by side, in braces or not. */
  case Group(parts: Vector[Tex], isCurly: Boolean)

  /** Whether nothing is in it: braces with nothing but braces in them. */
  def isEmpty: Boolean =
    this match
      case Literal(text)           => text.isEmpty
      case Scripts(base, down, up) => base.isEmpty && down.forall(_.isEmpty) && up.forall(_.isEmpty)
      case Group(parts, _)         => parts.forall(_.isEmpty)
      case Matrix(_, _, rows)      => rows.forall(_.cells.forall(_.isEmpty))
      case _                       => false

  /** The command that it stands for, as `\sum`. */
  def commandName: Option[String] =
    this match
      case Literal(text)        => Some(text.trim).filter(_.startsWith("\\"))
      case Big(name, _)         => Some(name)
      case Box(name, _)         => Some(name)
      case Declaration(name, _) => Some(name)
      case Call(name, _, _)     => Some(name)
      case _                    => None

  /** Whether `holds` is true of a command, a sign or a letter in it. */
  def hasWord(holds: String => Boolean): Boolean =
    this match
      case Literal(text)            => holds(text.trim)
      case Big(name, _)             => holds(name)
      case Box(name, _)             => holds(name)
      case Declaration(name, inner) => holds(name) || inner.hasWord(holds)
      case Scripts(base, down, up)  =>
        base.hasWord(holds) || down.exists(_.hasWord(holds)) || up.exists(_.hasWord(holds))
      case Call(name, arguments, _)   => holds(name) || arguments.exists(_.hasWord(holds))
      case Infix(name, before, after) =>
        holds(name) || before.hasWord(holds) || after.hasWord(holds)
      case Fenced(_, _, inner) => inner.hasWord(holds)
      case Matrix(_, _, rows)  => rows.exists(_.cells.exists(_.hasWord(holds)))
      case Group(parts, _)     => parts.exists(_.hasWord(holds))

  /** The TeX that the extension writes for it: every argument in braces, `\frac ab` as
    * `{\frac {a}{b}}` (`render`).
    */
  def tex: String =
    this match
      case Literal(text)            => text
      case Big(name, sign)          => s"{$name $sign}"
      case Box(name, words)         => s"{$name{$words}}"
      case Declaration(name, inner) =>
        if Tex.setsStyle(name) then s"$name ${inner.tex}" else s"{$name ${inner.texInBraces}}"
      case Scripts(base, down, up) =>
        base.tex + down.fold("")(part => s"_${part.texInBraces}") +
          up.fold("")(part => s"^${part.texInBraces}")
      case Call(name, arguments, CallForm.Plain) =>
        s"{$name ${arguments.map(_.texInBraces).mkString}}"
      case Call(name, Vector(argument), CallForm.Loose) => s"$name ${argument.texInBraces} "
      case Call(name, arguments, CallForm.Loose)        =>
        s"$name ${arguments.map(_.texInBraces).mkString}"
      case Call(_, arguments, CallForm.Translated)  => arguments.map(_.tex).mkString
      case Call(name, arguments, CallForm.Optional) =>
        s"{$name[${arguments.headOption.fold("")(_.tex)}]" +
          s"${arguments.drop(1).map(_.texInBraces).mkString}}"
      case Infix(name, before, after)  => s"{${before.tex} $name ${after.tex}}"
      case Fenced(left, right, inner)  => s"\\left$left${inner.tex}\\right$right"
      case Matrix(name, columns, rows) =>
        val lines = rows.zipWithIndex.map: (row, index) =>
          val end =
            if index == rows.size - 1 then "" else s"\\\\${row.space.fold("")(_.tex)}"
          row.cells.map(_.tex).mkString("&") + end
        s"{\\begin{$name}${columns.fold("")(of => s"{$of}")}${lines.mkString}\\end{$name}}"
      case Group(parts, isCurly) => if isCurly then texInBraces else parts.map(_.tex).mkString

  /** The same as an argument (`inCurlies`): what writes its own braces gets no others. */
  def texInBraces: String =
    this match
      case Big(_, _) | Box(_, _) | Infix(_, _, _) | Matrix(_, _, _) => tex
      case Call(_, _, CallForm.Plain | CallForm.Optional)           => tex
      case Declaration(name, _) if !Tex.setsStyle(name)             => tex
      case Group(Vector(part), _)                                   => part.texInBraces
      case Group(parts, _) => parts.map(_.tex).mkString("{", "", "}")
      case _               => s"{$tex}"

/** How a command with arguments is written again: `{\frac {a}{b}}`, `\mathbf {a} `,
  * `{\sqrt[a]{b}}`. Chemistry is the TeX that it was translated into, without its command.
  */
private[math] enum CallForm:
  case Plain, Loose, Optional, Translated

/** A row of an environment.
  *
  * @param space
  *   the length in brackets after it
  */
private[math] final case class MatrixRow(cells: Vector[Tex.Group], space: Option[TexLength]):

  /** Whether a line stands above it. */
  def hasLine: Boolean =
    cells.headOption.flatMap(_.parts.headOption).contains(MatrixRow.Line)

private[math] object MatrixRow:
  val Line: Tex = Tex.Literal("\\hline ")

/** A length, as `-1.5em`. */
private[math] final case class TexLength(sign: String, number: String, unit: String):

  def tex: String = s"[$sign$number$unit]"

  /** In em, roughly: `LengthSpec::toEm`. */
  def em: Double =
    s"$sign$number".toDouble * TexLength.InEm.getOrElse(unit, TexLength.InEm("pt"))

private[math] object TexLength:
  private val InEm = Map(
    "em" -> 1d,
    "ex" -> 0.43,
    "pt" -> 0.1,
    "pc" -> 1.2,
    "px" -> 0.1,
    "in" -> 7.2,
    "cm" -> 7.2 / 2.54,
    "mm" -> 7.2 / 25.4,
    "mu" -> 1d / 18
  )

private[math] object Tex:

  /** Whether `command` is one like `\displaystyle`. */
  def setsStyle(command: String): Boolean = Commands.of(command).exists(_.style.isDefined)

  def group(parts: Tex*): Group = Group(parts.toVector, isCurly = false)
