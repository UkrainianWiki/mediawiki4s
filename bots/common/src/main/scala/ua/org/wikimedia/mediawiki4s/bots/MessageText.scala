package ua.org.wikimedia.mediawiki4s.bots

import scala.util.matching.Regex
import scala.util.matching.Regex.Match

/** A text read into its pieces, with the plural forms of the language it is written in. */
private[bots] final case class MessageText(plurals: PluralForms, pieces: Vector[MessageText.Piece]):
  import MessageText.Piece

  def filled(values: Vector[Messages.Value]): String = written(pieces, values)

  /** The numbers of the values the text uses. */
  def params: Set[Int] = used(pieces).toSet

  /** The numbers of the values its plurals go by. */
  def counted: Set[Int] = pieces.collect { case Piece.Plural(n, _, _) => n }.toSet

  private def written(of: Vector[Piece], values: Vector[Messages.Value]): String =
    of.map {
      case Piece.Plain(text)               => text
      case Piece.Param(n)                  => value(values, n).fold(s"$$${n.toString}")(_.toString)
      case Piece.Plural(n, forms, numbers) =>
        val number = value(values, n).collect {
          case whole: Int  => whole.toLong
          case whole: Long => whole
        }
        val form = number.flatMap(count => numbers.get(count).orElse(plurals.of(count, forms)))
        written(form.getOrElse(forms.last), values)
    }.mkString

  private def value(values: Vector[Messages.Value], n: Int): Option[Messages.Value] =
    values.lift(n - 1)

  private def used(of: Vector[Piece]): Vector[Int] =
    of.flatMap {
      case Piece.Plain(_)                  => Vector.empty
      case Piece.Param(n)                  => Vector(n)
      case Piece.Plural(n, forms, numbers) => n +: (forms ++ numbers.values).flatMap(used)
    }

private[bots] object MessageText:

  enum Piece:
    case Plain(text: String)

    /** `$n`. */
    case Param(n: Int)

    /** `{{PLURAL:$n|…}}`: the forms in the order of the language's categories, at least one, and
      * those of single numbers.
      */
    case Plural(n: Int, forms: Vector[Vector[Piece]], numbers: Map[Long, Vector[Piece]])

  private type Read = Either[String, Vector[Piece]]

  private val Open = "{{"
  private val Close = "}}"
  private val LinkOpen = "[["
  private val Bar = "\\|"

  /** So that an empty form at the end is a form too. */
  private val KeepEmpty = -1

  /** A part without pieces. */
  private val NoPieces: Read = Right(Vector.empty)

  private val PluralCall =
    """(?is)\{\{\s*PLURAL\s*:\s*\$([1-9])\s*\|(.*?)\}\}""".r
  private val ParamMark = """\$([0-9]+)""".r
  private val OneDigit = "([1-9])".r

  /** `12=a dozen`: a number and its form. */
  private val NumberForm = """(?s)([0-9]{1,9})=(.*)""".r

  /** The text to fill in; one that [[parse]] refuses is written as it stands, since the bots' specs
    * find it and a run does not stop for it.
    */
  def of(text: String, plurals: PluralForms): MessageText =
    read(text, plurals).getOrElse(MessageText(plurals, Vector(Piece.Plain(text))))

  /** The text as one of `language`, or what is wrong with it. */
  def parse(text: String, language: String): Either[String, MessageText] =
    read(text, PluralForms(language))

  private def read(text: String, plurals: PluralForms): Either[String, MessageText] =
    parts(text, PluralCall)(plain, call(_, plurals)).map(MessageText(plurals, _))

  /** The pieces of what `mark` finds in the text and of what stands between, in their order. */
  private def parts(text: String, mark: Regex)(
      between: String => Read,
      found: Match => Read
  ): Read =
    val marks = mark.findAllMatchIn(text).toVector
    val starts = 0 +: marks.map(_.end)
    val ends = marks.map(_.start) :+ text.length
    val others = starts.zip(ends).map((start, end) => between(text.slice(start, end)))
    val inOrder =
      others
        .zipAll(marks.map(found), NoPieces, NoPieces)
        .flatMap((other, own) => Vector(other, own))
    all(inOrder).map(_.flatten)

  /** The pieces of each part, or everything that is wrong with them. */
  private def all(parts: Vector[Read]): Either[String, Vector[Vector[Piece]]] =
    parts.partitionMap(identity) match
      case (Vector(), read) => Right(read)
      case (wrong, _)       => Left(wrong.mkString("; "))

  private def plain(text: String): Read =
    Vector(Open, Close)
      .find(text.contains)
      .map(braces => s"$braces that is not of a {{PLURAL:$$1|…}}, in: $text")
      .toLeft(())
      .flatMap(_ => parts(text, ParamMark)(piece, param))

  private def piece(text: String): Read =
    Right(Option.when(text.nonEmpty)(Piece.Plain(text)).toVector)

  private def param(mark: Match): Read =
    mark.group(1) match
      case OneDigit(n) => Right(Vector(Piece.Param(n.toInt)))
      case _           => Left(mark.matched + " is none of $1 to $9")

  private def call(found: Match, plurals: PluralForms): Read =
    found match
      case PluralCall(value, body) =>
        plural(value.toInt, body, plurals).left.map(why => s"$why, in: " + found.matched)
      case _ => NoPieces

  /** The forms are trimmed, as MediaWiki does. */
  private def plural(value: Int, body: String, plurals: PluralForms): Read =
    val written = body.split(Bar, KeepEmpty).toVector.map(_.trim)
    val forms = written.filterNot(NumberForm.matches)
    val numbers = written.collect { case NumberForm(number, form) => number.toLong -> form }
    if body.contains(Open) || body.contains(LinkOpen) then
      Left(s"$Open or $LinkOpen inside a plural")
    else if forms.isEmpty then Left("no form for the other numbers")
    else if forms.size > plurals.size then
      Left(s"${forms.size.toString} forms, ${plurals.size.toString} in the language")
    else
      for
        own <- all(forms.map(plain))
        single <- all(numbers.map((_, form) => plain(form)))
      yield
        val byNumber = numbers.map((number, _) => number).zip(single).toMap
        Vector(Piece.Plural(value, own, byNumber))
