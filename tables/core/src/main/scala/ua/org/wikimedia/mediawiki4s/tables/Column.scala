package ua.org.wikimedia.mediawiki4s.tables

import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** One column of a table of rows of type `R`.
  *
  * @param header
  *   the column's name, in a header row and as a JSON key
  * @param cell
  *   the row's cell, the column's plain form, escaped by every format
  * @param align
  *   the side a text table keeps the column's cells and header on
  * @param markup
  *   for a markup column, the row's wikitext, which a wikitext table writes exactly as given; every
  *   other format writes the plain form
  */
final case class Column[R](
    header: String,
    cell: R => Cell,
    align: Align,
    markup: Option[R => String]
)

/** The columns of the common types: numbers right-aligned, texts and links left; an `Option` that
  * is `None` gives [[Cell.Empty]].
  */
object Column:

  /** A text column. */
  def text[R](header: String)(get: R => String): Column[R] =
    plain(header, Align.Left)(row => Cell.Text(get(row)))

  /** A text column whose rows may have no value. */
  def optionalText[R](header: String)(get: R => Option[String]): Column[R] =
    plain(header, Align.Left)(row => get(row).fold(Cell.Empty)(Cell.Text(_)))

  /** A column of whole numbers. */
  def long[R](header: String)(get: R => Long): Column[R] =
    plain(header, Align.Right)(row => Cell.Whole(get(row)))

  /** A column of whole numbers whose rows may have no value. */
  def optionalLong[R](header: String)(get: R => Option[Long]): Column[R] =
    plain(header, Align.Right)(row => get(row).fold(Cell.Empty)(Cell.Whole(_)))

  /** A column of whole numbers. */
  def int[R](header: String)(get: R => Int): Column[R] =
    plain(header, Align.Right)(row => Cell.Whole(get(row).toLong))

  /** A column of whole numbers whose rows may have no value. */
  def optionalInt[R](header: String)(get: R => Option[Int]): Column[R] =
    plain(header, Align.Right)(row => get(row).fold(Cell.Empty)(n => Cell.Whole(n.toLong)))

  /** A column of decimal numbers. */
  def decimal[R](header: String)(get: R => BigDecimal): Column[R] =
    plain(header, Align.Right)(row => Cell.Decimal(get(row)))

  /** A column of decimal numbers whose rows may have no value. */
  def optionalDecimal[R](header: String)(get: R => Option[BigDecimal]): Column[R] =
    plain(header, Align.Right)(row => get(row).fold(Cell.Empty)(Cell.Decimal(_)))

  /** A column of links to pages of the main namespace, by title. */
  def page[R](header: String)(title: R => PageTitle): Column[R] =
    pageIn(header)(_ => Namespace.Main, title)

  /** A column of links to wiki pages of any namespace, by namespace id and prefixed title. */
  def pageIn[R](header: String)(namespace: R => Namespace, title: R => PageTitle): Column[R] =
    plain(header, Align.Left)(row => Cell.PageLink(namespace(row), title(row), None))

  /** A column of any cells, aligned as given. */
  def cell[R](header: String, align: Align)(get: R => Cell): Column[R] = plain(header, align)(get)

  /** A markup column: a wikitext table writes `get` as given, every other format the same text,
    * escaped by its rules.
    */
  def markup[R](header: String)(get: R => String): Column[R] =
    Column(header, row => Cell.Text(get(row)), Align.Left, Some(get))

  /** A markup column: a wikitext table writes `get` as given, every other format `plain`. */
  def markup[R](header: String, plain: R => Cell)(get: R => String): Column[R] =
    Column(header, plain, Align.Left, Some(get))

  private def plain[R](header: String, align: Align)(get: R => Cell): Column[R] =
    Column(header, get, align, None)

/** The columns of a table, in order; no two with one header. Built only through the companion's
  * `apply`, whose one parameter list lets a lambda's row type come from `Columns[R]`.
  */
final class Columns[R] private (val columns: Vector[Column[R]]):
  columns
    .groupBy(_.header)
    .collectFirst { case (header, same) if same.size > 1 => header }
    .foreach(header => throw IllegalArgumentException(s"two columns named $header"))

  /** The headers, in order. */
  def headers: Vector[String] = columns.map(_.header)

  /** Whether there are no columns. */
  def isEmpty: Boolean = columns.isEmpty

object Columns:

  /** The columns given, in order (`Columns(vector*)` for a `Vector`). */
  def apply[R](columns: Column[R]*): Columns[R] = new Columns(columns.toVector)
