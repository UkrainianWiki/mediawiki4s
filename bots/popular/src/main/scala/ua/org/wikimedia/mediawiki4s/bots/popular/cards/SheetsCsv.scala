package ua.org.wikimedia.mediawiki4s.bots.popular.cards

/** A card's rows as a CSV (RFC 4180) for Google Sheets Sync: a column per layer name of the cards
  * (`#rank`, `#name`, `#views`, `#bar`), the bar a width in the plugin's form (`612w`).
  */
object SheetsCsv:
  private val Header = Vector("rank", "name", "views", "bar")
  private val LineEnd = "\r\n"
  private val Special = Set(',', '"', '\r', '\n')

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
    val lines = Header +: rows
      .zip(widths)
      .map((row, width) =>
        Vector(
          row.rank.toString,
          row.name,
          text.views(row.views),
          s"${math.round(width).toString}w"
        )
      )
    lines.map(_.map(field).mkString(",")).mkString("", LineEnd, LineEnd)

  private def field(value: String): String =
    if value.exists(Special.contains) then "\"" + value.replace("\"", "\"\"") + "\"" else value
