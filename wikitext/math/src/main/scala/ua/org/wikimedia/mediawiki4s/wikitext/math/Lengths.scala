package ua.org.wikimedia.mediawiki4s.wikitext.math

/** Lengths of MathML, in em. */
private[math] object Lengths:

  /** `MMLutil::round2em` */
  def em(size: Double): String = s"${PhpNumber.text(PhpNumber.rounded(size, Places))}em"

  /** Of a number of the 18ths of an em that TeX counts spaces in (mu). */
  def ofMu(count: Int): String = em(count.toDouble / MuInEm)

  /** The length that `text` has in it, in em; `None` without one (`MMLutil::dimen2em`). */
  def read(text: String): Option[String] =
    Option
      .when(text.length <= LongestLength)(text)
      .flatMap(Length.findFirstMatchIn(_))
      .map: found =>
        val number = found.group("number")
        val size =
          if found.group("unit") == "em" then s"${number}em"
          // PHP's `intval`: "1.5" is 1, ".5" is 0.
          else em(number.takeWhile(_.isDigit).toDoubleOption.getOrElse(0d) / MuInEm)
        if found.group("sign") == "-" then s"-$size" else size

  /** `length` with the sign `+`, or turned round (`MMLutil::addPreOperator`). */
  def added(length: String): String = if length.startsWith("-") then length else s"+$length"

  def taken(length: String): String =
    if length.startsWith("-") then s"+${length.drop(1)}" else s"-$length"

  private val Places = 3
  private val MuInEm = 18

  /** Beyond it the pattern of MediaWiki would take its time; no length is as long. */
  private val LongestLength = 100
  private val Length = """(?<sign>[+-]?)(?<number>\d*\.*\d+)\s*(?<unit>mu|em)""".r
