package ua.org.wikimedia.mediawiki4s.wikitext

/** The row with the number `number`, from 0, of a table. */
private[wikitext] final case class RowPlace(table: TableRows, number: Int)
