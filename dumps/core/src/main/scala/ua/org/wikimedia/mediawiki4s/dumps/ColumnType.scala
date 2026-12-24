package ua.org.wikimedia.mediawiki4s.dumps

import java.lang.Math.toIntExact
import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Instant, LocalDateTime, ZoneOffset}

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.id.{LogId, PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, FileName, Namespace, PageTitle, TitleText}

/** How a column's value is read from a row. A value that is not of the type, `NULL` included unless
  * the type is made by `nullable` or `noneWhen`, fails with an exception of any kind;
  * [[TableFields]] turns it into a [[DumpError.Damaged]] that names the column.
  */
private[mediawiki4s] trait ColumnType[A]:
  def read(row: RowView, index: Int): A

private[mediawiki4s] object ColumnType:

  val long: ColumnType[Long] = (row, index) => row.long(index)

  /** A whole number that an `Int` holds; another is refused. */
  val int: ColumnType[Int] = (row, index) => toIntExact(row.long(index))

  /** 0 or 1; another number is refused. */
  val boolean: ColumnType[Boolean] = (row, index) =>
    row.long(index) match
      case 0L => false
      case 1L => true
      case _  => throw IllegalArgumentException("neither 0 nor 1")

  /** A number that a `Double` holds, read to the nearest one; a number too large is refused, and so
    * is other text that Java reads as a number (`NaN`, `1d`).
    */
  val double: ColumnType[Double] = (row, index) => doubleOf(row.text(index))

  /** The number with all its digits, never rounded. */
  val decimal: ColumnType[BigDecimal] = (row, index) => BigDecimal.exact(row.text(index))

  val text: ColumnType[String] = (row, index) => row.text(index)

  val bytes: ColumnType[Array[Byte]] = (row, index) => row.bytes(index)

  /** A time in UTC, in either form the tables write: `20261201000000` or `2026-12-01 00:00:00`. */
  val instant: ColumnType[Instant] = (row, index) => instantOf(row.text(index))

  /** `infinity` or a timestamp, as it is written. */
  val expiry: ColumnType[String] = text

  /** A title's text without its namespace, as the tables keep it (`Main_Page`), each `_` read as a
    * space.
    */
  val titleText: ColumnType[TitleText] = (row, index) => TitleText(row.text(index))

  /** A file's name without its namespace, each `_` read as a space. */
  val fileName: ColumnType[FileName] = (row, index) => FileName(row.text(index))

  /** A category's name without its namespace, each `_` read as a space. */
  val categoryName: ColumnType[CategoryName] = (row, index) => CategoryName(row.text(index))

  /** A page's title with its prefix, as another wiki writes it, each `_` read as a space. */
  val pageTitle: ColumnType[PageTitle] = (row, index) => PageTitle(row.text(index))

  val namespace: ColumnType[Namespace] = (row, index) => Namespace(int.read(row, index))

  val pageId: ColumnType[PageId] = (row, index) => PageId(row.long(index))
  val revisionId: ColumnType[RevisionId] = (row, index) => RevisionId(row.long(index))
  val userId: ColumnType[UserId] = (row, index) => UserId(row.long(index))
  val logId: ColumnType[LogId] = (row, index) => LogId(row.long(index))
  val linkTargetId: ColumnType[LinkTargetId] = (row, index) => LinkTargetId(row.long(index))

  /** One of a set of names, which `of` turns into its value. */
  def enumeration[A](of: String => A): ColumnType[A] = (row, index) => of(row.text(index))

  /** A column that the schema lets be `NULL`, which reads as `None`. */
  def nullable[A](of: ColumnType[A]): ColumnType[Option[A]] = (row, index) =>
    if row.isNull(index) then None else Some(of.read(row, index))

  /** A column in which the value written `none` means that there is none; `NULL` is `None` too. The
    * two are compared as bytes, so another value is decoded once, by `of`.
    */
  def noneWhen[A](none: String, of: ColumnType[A]): ColumnType[Option[A]] =
    val absent = none.getBytes(UTF_8)
    (row, index) =>
      if row.isNull(index) || row.holds(index, absent) then None else Some(of.read(row, index))

  private def doubleOf(text: String): Double =
    val number = if text.forall(isOfNumber) then text.toDouble else Double.NaN
    if !number.isFinite then throw IllegalArgumentException("not a number that a Double holds")
    number

  /** Whether a dump writes a number with this character. */
  private def isOfNumber(c: Char): Boolean =
    (c >= '0' && c <= '9') || c == '.' || c == '-' || c == '+' || c == 'e' || c == 'E'

  /** A form a time is written in: where each of its two-digit parts starts, after a year of four
    * digits.
    */
  private enum TimeForm(
      val month: Int,
      val day: Int,
      val hour: Int,
      val minute: Int,
      val second: Int
  ):
    /** `20261201000000` */
    case Compact extends TimeForm(4, 6, 8, 10, 12)

    /** `2026-12-01 00:00:00` */
    case Separated extends TimeForm(5, 8, 11, 14, 17)

    val length: Int = second + PartDigits

  private val YearDigits = 4
  private val PartDigits = 2
  private val Radix = 10

  /** Read by position: a `DateTimeFormatter` is slow for a value of every row. */
  private def instantOf(time: String): Instant =
    val form =
      if time.length == TimeForm.Compact.length then TimeForm.Compact
      else if isSeparated(time) then TimeForm.Separated
      else throw notTime
    def part(from: Int): Int = digits(time, from, from + PartDigits, 0)
    LocalDateTime
      .of(
        digits(time, 0, YearDigits, 0),
        part(form.month),
        part(form.day),
        part(form.hour),
        part(form.minute),
        part(form.second)
      )
      .toInstant(ZoneOffset.UTC)

  private def isSeparated(time: String): Boolean =
    import TimeForm.Separated.{day, hour, length, minute, month, second}
    time.length == length &&
    time.charAt(month - 1) == '-' && time.charAt(day - 1) == '-' &&
    time.charAt(hour - 1) == ' ' &&
    time.charAt(minute - 1) == ':' && time.charAt(second - 1) == ':'

  @tailrec
  private def digits(text: String, from: Int, until: Int, value: Int): Int =
    if from == until then value
    else
      val c = text.charAt(from)
      if c < '0' || c > '9' then throw notTime
      digits(text, from + 1, until, value * Radix + (c - '0'))

  private def notTime = IllegalArgumentException("not a time")
