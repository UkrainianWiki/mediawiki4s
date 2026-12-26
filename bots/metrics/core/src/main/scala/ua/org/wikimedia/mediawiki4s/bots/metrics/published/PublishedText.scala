package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.util.Locale

/** What the text of a cell says of a figure. */
private[published] enum CellFigure:
  /** The cell is empty, or says that there is none. */
  case Nothing
  case Whole(figure: Long)

  /** Anything else, a number with other marks too. */
  case Unclear

/** How the names and numbers of a published document are read. */
private[published] object PublishedText:

  private val OtherSpace = """[\u00a0\u2009\u202f\u0085\u2028\u2029\p{Cntrl}]|&nbsp;|<br\s*/?>""".r
  private val Spaces = """\s+""".r
  private val Blank = Set("", "n/a", "-", "–", "—")

  private val Digits = "(0|[1-9][0-9]{0,17})".r

  /** Thousands apart, all by commas or all by spaces. */
  private val WithCommas = "([1-9][0-9]{0,2}(?:,[0-9]{3}){1,5})".r
  private val WithSpaces =
    """([1-9][0-9]{0,2}(?:(?:[ \u00a0\u2009\u202f]|&nbsp;)[0-9]{3}){1,5})""".r
  private val NoDigit = "&nbsp;|[^0-9]".r

  private val Year = "(?<![0-9])20[0-9]{2}(?![0-9])".r

  /** A year with what stands around it: ` (Year 2)`, `, 2025`. */
  private val YearPart =
    """(?i)[\s,(\[–-]{0,9}(?<![\w])(?:year\s*[0-9]{1,2}|20[0-9]{2})(?!\w)[)\]]*""".r

  /** A number without a sign, as it stands in a regular expression. */
  val Decimal: String = """[0-9]{1,20}(?:\.[0-9]{1,20})?"""

  /** The longest text that is looked at as a name, or as one that says that there is no figure. */
  private val MostName = 200

  /** What of a text may be a name or a figure: a long one is cut, by which it is neither. */
  def short(text: String): String = cut(text, MostName)

  /** A text of at most so many letters, `…` in place of the others. */
  def cut(text: String, most: Int): String =
    if text.length <= most then text else start(text, most) + "…"

  private def start(text: String, most: Int): String =
    text.take(if text.charAt(most - 1).isHighSurrogate then most - 1 else most)

  /** A name on one line, a long one [[short]]. */
  def shortLine(text: String): String =
    if text.length <= MostName then line(text) else line(start(text, MostName)) + "…"

  /** The name of a tab, the same wherever it is given: in the places of its cells, among the
    * sources and in what was not read. Its own may have what a table's file does not keep.
    */
  def tab(name: String): String = Some(shortLine(name)).filter(_.nonEmpty).getOrElse("sheet")

  /** On one line, with single spaces. */
  def line(text: String): String = Spaces.replaceAllIn(OtherSpace.replaceAllIn(text, " "), " ").trim

  /** A name to be compared: in lower case, without a colon after it. */
  def name(text: String): String =
    line(text).toLowerCase(Locale.ROOT).stripSuffix(":").trim

  /** The name of a column, whatever year it says. */
  def heading(text: String): String = name(YearPart.replaceAllIn(line(text), ""))

  def isBlank(text: String): Boolean = Blank.contains(name(text))

  def figure(text: String): CellFigure = text.trim match
    case blank if isBlank(blank) => CellFigure.Nothing
    case Digits(digits)          => CellFigure.Whole(digits.toLong)
    case WithCommas(digits)      => whole(digits)
    case WithSpaces(digits)      => whole(digits)
    case _                       => CellFigure.Unclear

  /** The years that a text names. */
  def years(text: String): Vector[Int] = Year.findAllIn(text).map(_.toInt).toVector

  private def whole(digits: String): CellFigure =
    CellFigure.Whole(NoDigit.replaceAllIn(digits, "").toLong)
