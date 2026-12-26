package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.util.regex.Matcher

/** What a total is made of, as two cells hold it: the names that it adds and those that it takes
  * away, `Example photos; Example articles; -Example photos`, and its coefficient and rounding,
  * `0.9 to 10`. A `;` or `\` in a name, and a `-` that begins one, stands after a `\`.
  */
private[published] object SumText:

  private val Separator = ";"
  private val Minus = "-"
  private val Escape = "\\"

  private val ToEscape = """[\\;]|^-""".r
  private val Escaped = """\\([\\;-])""".r

  /** A character, or a mark with the `\` before it. */
  private val Piece = """(?s)\\[\\;-]|.""".r

  def names(sum: PublishedSum): String =
    (sum.rows.map(name) ++ sum.without.map(Minus + name(_))).mkString(s"$Separator ")

  private def name(text: String): String =
    ToEscape.replaceAllIn(text, mark => Matcher.quoteReplacement(Escape + mark.matched))

  /** The names added and those taken away; `None` for a `-` without a name. */
  def readNames(text: String): Option[(Vector[String], Vector[String])] =
    val parts = split(text).map(_.trim).filter(_.nonEmpty)
    val (without, rows) = parts.partition(_.startsWith(Minus))
    val taken = without.map(_.stripPrefix(Minus).trim)
    Option.when(taken.forall(_.nonEmpty))((rows.map(unescaped), taken.map(unescaped)))

  private def unescaped(part: String): String =
    Escaped.replaceAllIn(part, mark => Matcher.quoteReplacement(mark.group(1)))

  private def split(text: String): Vector[String] =
    Piece.findAllIn(text).foldLeft(Vector("")) { (parts, piece) =>
      if piece == Separator then parts :+ "" else parts.init :+ (parts.last + piece)
    }

  private val Decimal = """([0-9]{1,20}(?:\.[0-9]{1,20})?)""".r
  private val To = """to\s+([1-9][0-9]{0,8})""".r
  private val DecimalTo = """([0-9]{1,20}(?:\.[0-9]{1,20})?)\s+to\s+([1-9][0-9]{0,8})""".r

  def scale(sum: PublishedSum): String =
    (sum.times.map(_.bigDecimal.toPlainString) ++ sum.roundedTo.map(to => s"to ${to.toString}"))
      .mkString(" ")

  /** The coefficient and what the sum is rounded to, `None` for a text that does not read. */
  def readScale(text: String): Option[(Option[BigDecimal], Option[Int])] = text match
    case ""                   => Some((None, None))
    case Decimal(times)       => Some((Some(BigDecimal(times)), None))
    case To(to)               => Some((None, Some(to.toInt)))
    case DecimalTo(times, to) => Some((Some(BigDecimal(times)), Some(to.toInt)))
    case _                    => None
