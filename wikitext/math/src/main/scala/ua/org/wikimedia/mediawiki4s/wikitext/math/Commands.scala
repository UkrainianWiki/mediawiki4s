package ua.org.wikimedia.mediawiki4s.wikitext.math

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Using

/** A sign with the attributes that the table gives it. */
private[math] final case class Sign(text: String, attributes: Attributes)

/** How the table wants an environment to look. */
private[math] final case class MatrixLook(
    fences: Option[MatrixLook.Fences] = None,
    align: Vector[String] = Vector.empty,
    repeat: Int = 1,
    cssClass: Option[String] = None,
    hasVline: Boolean = true,
    rowSpacing: Double = MatrixLook.DefaultRowSpacing
)

private[math] object MatrixLook:
  final case class Fences(open: String, close: String)

  /** Of `Matrix.php`, in em. */
  val DefaultRowSpacing: Double = 0.4

  val Plain: MatrixLook = MatrixLook()

/** What the table of the extension Math (`texutil.json`) has under one name: a command, a sign, an
  * environment or a colour.
  *
  * @param groups
  *   the keys that only say that the name belongs to them, as the grammar asks for them
  * @param texts
  *   the keys with one text each
  */
private[math] final case class Command(
    name: String,
    groups: Set[Command.Group],
    texts: Map[Command.Field, String],
    writing: Option[Writing],
    operator: Option[Sign],
    delimiter: Option[Sign],
    identifier: Option[Sign],
    hasOwnInfix: Option[Boolean],
    argumentStyles: Vector[Option[StyleChange]],
    style: Option[StyleChange],
    optionalStyle: Option[StyleChange],
    matrix: Option[MatrixLook]
):
  def is(group: Command.Group): Boolean = groups.contains(group)

private[math] object Command:

  /** The keys whose value is always `true`. */
  enum Group(val key: String):
    case AmsRequired extends Group("ams_required")
    case Big extends Group("big_literals")
    case Box extends Group("box_functions")
    case CancelRequired extends Group("cancel_required")
    case Color extends Group("color_function")
    case ColorRequired extends Group("color_required")
    case Declaration extends Group("declaration")
    case DefineColor extends Group("definecolor_function")
    case Delimiter extends Group("other_delimiters1")
    case EuroRequired extends Group("euro_required")
    case Four extends Group("fun_ar4")
    case HLine extends Group("hline_function")
    case IgnoreIdentifier extends Group("ignore_identifier")
    case InMbox extends Group("nullary_macro_in_mbox")
    case Infix extends Group("fun_infix")
    case IntentRequired extends Group("intent_required")
    case LatexFunction extends Group("latex_function_names")
    case Left extends Group("left_function")
    case LetterMod extends Group("is_letter_mod")
    case Literal extends Group("is_literal")
    case MathoidRequired extends Group("mathoid_required")
    case MediaWikiFunction extends Group("mediawiki_function_names")
    case Mhchem extends Group("fun_mhchem")
    case MhchemRequired extends Group("mhchem_required")
    case Nullary extends Group("nullary_macro")
    case One extends Group("fun_ar1")
    case OneLoose extends Group("fun_ar1nb")
    case OneOptional extends Group("fun_ar1opt")
    case Operator extends Group("operator")
    case Right extends Group("right_function")
    case StixRequired extends Group("stix_required")
    case TeubnerRequired extends Group("teubner_required")
    case Two extends Group("fun_ar2")
    case TwoLoose extends Group("fun_ar2nb")

  /** The keys whose value is a text. */
  enum Field(val key: String):
    case Alias extends Field("nullary_macro_aliase")
    case Character extends Field("mathchar")
    case Color extends Field("color")
    case DelimiterAlias extends Field("other_delimiters2")
    case Letter extends Field("unicode_char")
    case Limits extends Field("op_limits")
    case OldAlias extends Field("deprecated_nullary_macro_aliase")
    case OldFunction extends Field("other_fun_ar1")
    case DotsBefore extends Field("dots_lookahead")

private[math] object Commands:

  def of(name: String): Option[Command] = all.get(name)

  /** The commands as `json` has them, and what of it we cannot read, which is empty for the table
    * that we ship ([[CommandsSpec]] holds that).
    */
  final case class Table(commands: Vector[Command], unknown: Vector[String])

  lazy val shipped: Table = read(resource("texutil.json"))

  private lazy val all: Map[String, Command] =
    shipped.commands.map(command => command.name -> command).toMap

  def resource(name: String): String =
    Using.resource(getClass.getResourceAsStream(s"tables/$name")): in =>
      String(in.readAllBytes, UTF_8)

  def read(json: String): Table =
    val entries = SmallJson.read(json) match
      case SmallJson.Fields(values) => values
      case _                        => Vector.empty
    val read = entries.map: (name, value) =>
      value match
        case SmallJson.Fields(values) => Entry(name, values)
        case _                        => Entry(name, Vector.empty)
    Table(read.map(_.command), read.flatMap(_.unknown))

  private val GroupOf = Command.Group.values.map(group => group.key -> group).toMap
  private val FieldOf = Command.Field.values.map(field => field.key -> field).toMap

  private final class Entry(name: String, values: Vector[(String, SmallJson)]):
    private val byKey = values.toMap

    private val groups = values.collect:
      case (key, SmallJson.Flag(true)) if GroupOf.contains(key) => key -> GroupOf(key)

    private val texts = values.collect:
      case (key, SmallJson.Text(text)) if FieldOf.contains(key) => key -> (FieldOf(key) -> text)

    private val writing = byKey.get("callback") match
      case Some(SmallJson.Text(function)) => Writing.of(function, Vector.empty)
      case Some(SmallJson.Items(SmallJson.Text(function) +: arguments)) =>
        Writing.of(function, arguments)
      case _ => None

    private val infix = byKey
      .get("operator_infix")
      .collect:
        case SmallJson.Items(values) => values.sizeIs > 1

    private val argumentStyles = byKey.get("arg_styles") match
      case Some(SmallJson.Items(values)) => values.map(styleOf)
      case _                             => Vector.empty

    private val style = byKey.get("style").flatMap(styleOf)
    private val optionalStyle = byKey.get("opt_arg_style").flatMap(styleOf)
    private val operator = byKey.get("operator_rendering").flatMap(signOf)
    private val delimiter = byKey.get("delimiter").flatMap(signOf)
    private val identifier = byKey.get("identifier").flatMap(signOf)
    private val matrix = byKey.get("matrix").flatMap(lookOf)

    def command: Command = Command(
      name = name,
      groups = groups.map((_, group) => group).toSet,
      texts = texts.map((_, text) => text).toMap,
      writing = writing,
      operator = operator,
      delimiter = delimiter,
      identifier = identifier,
      hasOwnInfix = infix,
      argumentStyles = argumentStyles,
      style = style,
      optionalStyle = optionalStyle,
      matrix = matrix
    )

    /** The keys that are not read, or whose value is not of the kind we know. */
    def unknown: Vector[String] =
      val readOnes = Vector(
        "callback" -> writing,
        "operator_infix" -> infix,
        "arg_styles" -> argumentStyles.headOption,
        "style" -> style,
        "opt_arg_style" -> optionalStyle,
        "operator_rendering" -> operator,
        "delimiter" -> delimiter,
        "identifier" -> identifier,
        "matrix" -> matrix
      ).collect { case (key, Some(_)) => key }
      val read = (groups.map((key, _) => key) ++ texts.map((key, _) => key) ++ readOnes).toSet
      values.collect { case (key, _) if !read.contains(key) => s"$name: $key" }

  private def styleOf(value: SmallJson): Option[StyleChange] =
    value match
      case SmallJson.Text(name) => StyleChange.values.find(_.key == name)
      case _                    => None

  private def signOf(value: SmallJson): Option[Sign] =
    value match
      case SmallJson.Items(Vector(SmallJson.Text(text))) => Some(Sign(text, Attributes.Empty))
      case SmallJson.Items(Vector(SmallJson.Text(text), SmallJson.Items(Vector()))) =>
        Some(Sign(text, Attributes.Empty))
      case SmallJson.Items(Vector(SmallJson.Text(text), SmallJson.Fields(attributes))) =>
        Some(
          Sign(
            text,
            Attributes(attributes.collect { case (key, SmallJson.Text(of)) =>
              key -> of
            }*)
          )
        )
      case _ => None

  private def lookOf(value: SmallJson): Option[MatrixLook] =
    value match
      case SmallJson.Fields(values) =>
        val byKey = values.toMap
        def text(key: String): Option[String] =
          byKey.get(key).collect { case SmallJson.Text(text) => text }
        def number(key: String): Option[Double] =
          byKey.get(key).collect { case SmallJson.Number(number) => number }
        Option.when(values.forall((key, _) => LookKeys.contains(key))):
          MatrixLook(
            fences = for
              open <- text("open")
              close <- text("close")
            yield MatrixLook.Fences(open, close),
            align = byKey.get("align") match
              case Some(SmallJson.Items(columns)) =>
                columns.collect { case SmallJson.Text(column) => column }
              case _ => Vector.empty,
            repeat = number("repeat").fold(1)(_.toInt),
            cssClass = text("class"),
            hasVline = !byKey.get("vline").contains(SmallJson.Flag(false)),
            rowSpacing = number("rowspacing").getOrElse(MatrixLook.DefaultRowSpacing)
          )
      case _ => None

  private val LookKeys = Set("open", "close", "align", "repeat", "class", "vline", "rowspacing")
