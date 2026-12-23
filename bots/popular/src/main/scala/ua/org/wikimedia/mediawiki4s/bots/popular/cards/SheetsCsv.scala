package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import ua.org.wikimedia.mediawiki4s.tables.csv.Csv
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns}

/** A card's rows as a CSV (RFC 4180) for Google Sheets Sync: a column per layer name of the cards
  * (`#rank`, `#name`, `#views`, `#bar`), the bar a width in the plugin's form (`612w`).
  */
object SheetsCsv:

  /** A row of the sheet: a card's row and its bar's width in pixels. */
  private final case class SheetRow(row: CardRow, views: String, width: Double)

  private val columns = Columns[SheetRow](
    Column.int("rank")(_.row.rank),
    Column.text("name")(_.row.name),
    Column.text("views")(_.views),
    Column.text("bar")(sheet => s"${math.round(sheet.width).toString}w")
  )

  /** The rows with bars for a template whose longest bar is `longest` pixels; `minimums` are each
    * bar's shortest length in the same pixels.
    */
  def render(
      rows: Vector[CardRow],
      text: CardText,
      longest: Int,
      minimums: Vector[Double]
  ): String =
    val widths = CardSvg.barWidths(rows, longest.toDouble, minimums)
    Csv(Csv.Options.Files).text(
      columns,
      rows.zip(widths).map((row, width) => SheetRow(row, text.views(row.views), width))
    )
