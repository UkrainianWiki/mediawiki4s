package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, StandardCopyOption}

import ua.org.wikimedia.mediawiki4s.bots.popular.Report

/** The files written, and the names some card had to cut. */
final case class Written(files: Vector[Path], cut: Vector[String])

/** Writes a report's top 10 as the four cards and the sheet. */
object Cards:

  /** The logos' thumbnails are asked this wide: twice the widest slot. */
  val LogoWidth: Int = 440

  private val Sheet = "cards.csv"

  /** The files written (none for an empty list) and the names cut on some card. `names` are the
    * display names of the report's first rows, in order; `barWidth` is the longest bar of the
    * sheet's template, the square card's when `None`.
    */
  def write(
      folder: Path,
      report: Report,
      names: Vector[String],
      text: CardText,
      logos: Map[String, Logo],
      fonts: Map[Face, Array[Byte]],
      barWidth: Option[Int]
  ): Written =
    val rows = report.ranking.rows
      .take(CardSvg.CardRows)
      .zip(names)
      .zipWithIndex
      .map { case ((row, name), index) => CardRow(index + 1, name, row.views.total) }
    if rows.isEmpty then Written(Vector.empty, Vector.empty)
    else
      Files.createDirectories(folder)
      val measure = FontMeasure(fonts)
      val card = Card(text, rows, logos)
      val svgs = for
        look <- Look.All
        shape <- Shape.values.toVector
      yield written(
        folder.resolve(s"${look.name}-${shape.fileName}.svg"),
        CardSvg.render(card, look, shape, measure)
      )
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
      Written(
        svgs :+ written(folder.resolve(Sheet), SheetsCsv.render(rows, text, longest, minimums)),
        cut
      )

  private def written(file: Path, content: String): Path =
    val part = Files.createTempFile(file.getParent, file.getFileName.toString, ".part")
    Files.writeString(part, content, UTF_8)
    Files.move(part, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
