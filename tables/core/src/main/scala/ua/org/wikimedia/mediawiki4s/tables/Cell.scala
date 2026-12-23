package ua.org.wikimedia.mediawiki4s.tables

/** One cell of a table, typed, so that each format writes it as it should: a number as a JSON
  * number and right-aligned in a text table, an empty cell as `null` in JSON and nothing elsewhere.
  */
enum Cell:

  /** A text, escaped by each format's rules. */
  case Text(value: String)

  /** A whole number, written as its digits. */
  case Whole(value: Long)

  /** A decimal number, written in plain notation (`1000`, never `1E+3`). */
  case Decimal(value: BigDecimal)

  /** No value. */
  case Empty

  /** A link to a wiki page: `[[title]]` or `[[title|label]]` in wikitext, a link in HTML when the
    * writer knows the wiki's page address, and elsewhere the label when there is one (so a count
    * stays a number in JSON and CSV), else the title.
    */
  case PageLink(title: String, label: Option[Cell])

/** Which side of its column a cell keeps in a text table. */
enum Align:
  case Left, Right
