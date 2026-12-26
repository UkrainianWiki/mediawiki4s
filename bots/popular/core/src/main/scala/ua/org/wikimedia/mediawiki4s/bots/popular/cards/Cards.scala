package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, StandardCopyOption}

import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.popular.Ranked

/** A failure of the cards whose text names only what the bot itself fixed: a pinned file, an
  * address, a status.
  */
final class CardsFailure(message: String, cause: Option[Throwable])
    extends IOException(message, cause.orNull):
  def this(message: String) = this(message, None)

/** The files written, those that could not be, each with its failure, and the names some card had
  * to cut.
  */
final case class Written(
    files: Vector[Path],
    failed: Vector[(Path, IOException)],
    cut: Vector[String]
)

/** One card drawn: its look, its shape and its SVG. */
final case class RenderedSvg(look: Look, shape: Shape, svg: String):

  /** The name of the file the card is written to. */
  def fileName: String = Cards.fileName(look, shape)

/** The cards drawn and not yet written: the four SVGs, the sheet (empty with no SVGs) and the names
  * some card had to cut.
  */
final case class Rendered(svgs: Vector[RenderedSvg], sheet: String, cut: Vector[String])

/** Draws a list's first rows as the four cards and the sheet, and writes them. */
object Cards:

  /** The logos' thumbnails are asked this wide: twice the widest slot. */
  val LogoWidth: Int = 440

  /** The name of the sheet's file. */
  val Sheet: String = "cards.csv"

  /** The names of the files the cards are written to: the four SVGs and the sheet. */
  val fileNames: Vector[String] =
    (for
      look <- Look.All
      shape <- Shape.values.toVector
    yield fileName(look, shape)) :+ Sheet

  /** The files the cards are written to in `folder`: the four SVGs and the sheet. */
  def files(folder: Path): Vector[Path] = fileNames.map(folder.resolve(_))

  private def svgFile(folder: Path, look: Look, shape: Shape): Path =
    folder.resolve(fileName(look, shape))

  /** `blue-square.svg`. */
  private[cards] def fileName(look: Look, shape: Shape): String =
    s"${look.name}-${shape.fileName}.svg"

  /** Why no cards are made for this list: an empty one (a narrow `--min-views`). */
  def skipped(rows: Vector[Ranked]): Option[String] =
    Option.when(rows.isEmpty)("no articles: no cards written")

  /** A failure as the operator reads it: a [[CardsFailure]]'s own text, which names the file or
    * address, else the class and code only.
    */
  def describe(error: Throwable): String = error match
    case failure: CardsFailure => failure.getMessage
    case other                 => SafeError.describe(other)

  /** The cards with their texts as SVG texts, as the folder's cards are. */
  def render(
      list: Vector[Ranked],
      names: Vector[String],
      text: CardText,
      logos: Map[String, Logo],
      fonts: Map[Face, Array[Byte]],
      barWidth: Option[Int],
      slots: Int
  ): Rendered =
    render(list, names, text, logos, fonts, barWidth, slots, TextForm.Text)

  /** The cards of the list's first `slots` rows, drawn but not written, and the names some card had
    * to cut; nothing for an empty list. `names` are the rows' display names, in order; `barWidth`
    * is the longest bar of the sheet's template, the square card's when `None`; `form` is how the
    * SVGs' texts are drawn.
    */
  def render(
      list: Vector[Ranked],
      names: Vector[String],
      text: CardText,
      logos: Map[String, Logo],
      fonts: Map[Face, Array[Byte]],
      barWidth: Option[Int],
      slots: Int,
      form: TextForm
  ): Rendered =
    val rows = list
      .take(slots)
      .zip(names)
      .zipWithIndex
      .map { case ((row, name), index) => CardRow(index + 1, name, row.views.total) }
    if rows.isEmpty then Rendered(Vector.empty, "", Vector.empty)
    else
      val measure = FontMeasure(fonts)
      val card = Card(text, rows, logos, slots)
      val svgs = for
        look <- Look.All
        shape <- Shape.values.toVector
      yield RenderedSvg(look, shape, CardSvg.render(card, look, shape, measure, form))
      val square = CardSvg.barArea(Shape.Square)
      val longest = barWidth.getOrElse(math.round(square).toInt)
      val minimums = CardSvg
        .minimums(card, Look.Blue, Shape.Square, measure)
        .map(_ * longest / square)
      val cut = (for
        look <- Look.All
        shape <- Shape.values.toVector
        name <- CardSvg.cut(card, look, shape, measure)
      yield name).distinct
      Rendered(svgs, SheetsCsv.render(rows, text, longest, minimums), cut)

  /** Writes the rendered cards and the sheet to `folder` ([[files]]), each whether or not another
    * can be written; nothing, and no folder, for cards of an empty list.
    */
  def write(folder: Path, rendered: Rendered): Written =
    if rendered.svgs.isEmpty then Written(Vector.empty, Vector.empty, rendered.cut)
    else
      Files.createDirectories(folder)
      val svgs = rendered.svgs.map(svg => svgFile(folder, svg.look, svg.shape) -> svg.svg)
      val (failed, files) =
        (svgs :+ (folder.resolve(Sheet) -> rendered.sheet)).partitionMap((file, content) =>
          try Right(written(file, content))
          catch case e: IOException => Left(file -> e)
        )
      Written(files, failed, rendered.cut)

  private def written(file: Path, content: String): Path =
    val part = Files.createTempFile(file.getParent, file.getFileName.toString, ".part")
    try
      Files.writeString(part, content, UTF_8)
      Files.move(part, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    finally Files.deleteIfExists(part): Unit
