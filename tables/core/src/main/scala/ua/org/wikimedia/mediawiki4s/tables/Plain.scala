package ua.org.wikimedia.mediawiki4s.tables

/** A cell's text where a format has no type of its own for it. */
private[tables] object Plain:

  /** A text as it is, a whole number's digits, a decimal in plain notation, nothing for empty, and
    * a link's label (its text) else its title.
    */
  def text(cell: Cell): String = cell match
    case Cell.Text(value)               => value
    case Cell.Whole(value)              => value.toString
    case Cell.Decimal(value)            => value.bigDecimal.toPlainString
    case Cell.Empty                     => ""
    case Cell.PageLink(_, title, label) => label.fold(title.value)(text)

  /** The text on one line: every control character as a space. */
  def oneLine(text: String): String = text.map(c => if c.isControl then ' ' else c)
