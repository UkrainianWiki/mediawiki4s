package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.implicitNotFound
import scala.util.matching.Regex

/** Makes a field of type `A` from what the page has for it; [[Fields]] asks for one by the type of
  * each field. There are readers of `String`, `Int`, `Long`, `BigDecimal`, [[TableCell]] and an
  * `Option` of any type with a reader. One of your own is made of another:
  * {{{
  * given FieldReader[Year] = FieldReader.text.emap(text => Year.parse(text).toRight("not a year"))
  * }}}
  */
@implicitNotFound("There is no FieldReader for ${A}, the type of a field.")
trait FieldReader[A]:

  /** The field, or why it cannot be read. `None` stands for what is absent, empty or only blanks.
    */
  def read(field: Option[FieldValue]): Either[String, A]

  def map[B](change: A => B): FieldReader[B] = field => read(field).map(change)

  /** As `map`, for a change that may fail with a reason. */
  def emap[B](change: A => Either[String, B]): FieldReader[B] = field => read(field).flatMap(change)

object FieldReader:

  /** The text as it is, [[FieldValue.text]]. A cell without words that is not empty, as one with a
    * picture only, is an error and not taken for an empty one. So is one that covers several
    * columns, for it may be a heading of the rows below and no value of any column; one that covers
    * several rows is the value of each. Read a [[TableCell]] for all that these have. A picture or
    * a nested table beside words is left out and not told.
    */
  val text: FieldReader[String] = ofValue: value =>
    if value.cell.exists(_.colspan > 1) then Left(Spread)
    else if value.cell.exists(_.words.isEmpty) then Left(NoWords)
    else Right(value.text)

  given FieldReader[String] = text

  /** A whole number: digits, with a sign or without. Blanks around it do not count, for a parameter
    * without a name keeps them. In a cell there may be markup around the whole number but none in
    * it: `10<sup>6</sup>` is an error and not 106.
    */
  given FieldReader[Int] = number(Whole, "not a whole number")(_.toIntOption)

  /** As for `Int`. */
  given FieldReader[Long] = number(Whole, "not a whole number")(_.toLongOption)

  /** A number: digits, with a sign or without, and a point between digits, as [[decimal]] reads it.
    * `1 200`, `12,5` and `about 5` are none: only who asks knows what they mean on the page.
    */
  given FieldReader[BigDecimal] = decimal('.')

  /** As the one for `BigDecimal`, for a wiki that writes `point` where English has a point: for
    * `12,5`
    * {{{
    * given FieldReader[BigDecimal] = FieldReader.decimal(',')
    * }}}
    * Every digit is kept. `point` never parts thousands: with a comma `1,200` is 1.200. A letter, a
    * digit, a sign or a blank is refused with an `IllegalArgumentException`.
    */
  def decimal(point: Char): FieldReader[BigDecimal] =
    require(
      !point.isLetterOrDigit && !isAnyBlank(point) && !Signs.contains(point),
      "the mark is a letter, a digit, a sign or a blank"
    )
    val form = s"[$Signs]?[0-9]+(?:${Regex.quote(point.toString)}[0-9]+)?".r
    number(form, "not a number")(digits => Some(BigDecimal(digits.replace(point, '.'))))

  /** The cell of a table's row, for its links and its source. */
  given FieldReader[TableCell] = ofValue(_.cell.toRight("not a cell of a table"))

  /** `None` for what is absent, empty or only blanks. A value that cannot be read is an error. */
  given [A] => (reader: FieldReader[A]) => FieldReader[Option[A]] = field =>
    if field.isEmpty then Right(None) else reader.read(field).map(Some(_))

  private def ofValue[A](read: FieldValue => Either[String, A]): FieldReader[A] =
    _.toRight(NoValue).flatMap(read)

  /** `form` before `read`, which would take the digits of other scripts and exponents too. */
  private def number[A](form: Regex, otherwise: String)(read: String => Option[A]): FieldReader[A] =
    field =>
      text
        .read(field)
        .flatMap: written =>
          val digits = Blanks.trimmed(written)
          if !form.matches(digits) then Left(otherwise)
          else if field.exists(_.cell.exists(!_.isTogether)) then Left("a number with markup in it")
          else if digits.length > MostDigits then Left("too long a number")
          else read(digits).toRight("too large a number")

  /** MediaWiki's blanks, Java's and the no-break ones, which are in neither. */
  private def isAnyBlank(char: Char): Boolean =
    Blanks.isBlank(char) || char.isWhitespace || char.isSpaceChar

  private val Signs = "+-"
  private val Whole = s"[$Signs]?[0-9]+".r

  /** Making a number takes the square of its length. */
  private val MostDigits = 1000

  /** The reason for an absent value; [[Fields]] has another where the page lacks the name too. */
  private[wikitext] val NoValue = "no value"

  private val Spread = "the cell covers several columns"

  private val NoWords = "no words in the cell, but a picture or something else"
