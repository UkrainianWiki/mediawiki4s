package ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook

import java.util.regex.Matcher

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** What the styles of a workbook's cells tell of their numbers, by the styles' order in the file:
  * which show a `date`, and the `units` that others show beside the number.
  */
private[published] final case class SheetStyles(dates: Set[Int], units: Map[Int, Vector[String]]):

  def unitsOf(style: Int): Vector[String] = units.getOrElse(style, Vector.empty)

private[published] object SheetStyles:

  val None: SheetStyles = SheetStyles(Set.empty, Map.empty)

  /** The formats of numbers with money that every program knows by their numbers. */
  private val OfMoney: Set[Int] = (5 to 8).toSet ++ Set(42, 44)

  /** What a format of numbers shows. */
  private final case class Format(isDate: Boolean, units: Vector[String])

  /** The formats of the file's own, and those of the cells' styles. */
  private final case class Read(formats: Map[Int, Format], cells: Vector[Int])

  /** Of a workbook's `styleSheet`. */
  def read(xml: PartXml): SheetStyles =
    val read = xml.children(Read(Map.empty, Vector.empty)) {
      case (before, "numFmts") =>
        before.copy(formats = xml.children(before.formats) { (formats, _) =>
          val number = xml.attribute("numFmtId").flatMap(_.toIntOption)
          val code = xml.attribute("formatCode").getOrElse("")
          xml.skip()
          formats ++ number.map(_ -> formatOf(code))
        })
      case (before, "cellXfs") =>
        before.copy(cells = xml.children(before.cells) { (cells, _) =>
          val format = xml.attribute("numFmtId").flatMap(_.toIntOption).getOrElse(0)
          xml.skip()
          cells :+ format
        })
      case (before, _) =>
        xml.skip()
        before
    }
    val styles =
      read.cells.map(number => read.formats.getOrElse(number, known(number))).zipWithIndex
    SheetStyles(
      styles.collect { case (format, at) if format.isDate => at }.toSet,
      styles.collect { case (format, at) if format.units.nonEmpty => at -> format.units }.toMap
    )

  private def known(number: Int): Format =
    Format(
      SheetDates.Known(number),
      if OfMoney(number) then Vector(SheetCell.LocalMoney) else Vector.empty
    )

  private def formatOf(code: String): Format =
    val isDate = SheetDates.isDate(code)
    Format(isDate, if isDate then Vector.empty else units(code))

  private val Quoted = "quoted"
  private val Escaped = "escaped"
  private val Money = "money"
  private val General = "general"

  /** A part of a format: a text as it is shown, money with its language (`[$€-2]`), a colour or a
    * condition, a space as wide as a letter, or a single letter.
    */
  private val Token = (s"""(?i)"(?<$Quoted>[^"]*)"?|\\\\(?<$Escaped>.)|""" +
    s"""\\[\\$$(?<$Money>[^\\]-]*)[^\\]]*\\]?|(?<$General>general)|""" +
    """\[[^\]]*\]?|[_*].|.""").r

  private val Digit = "[0#?]".r
  private val Structure = "[0#?;]".r
  private val Unit = """\p{Sc}|\p{L}[\p{L}.]*""".r

  /** The words and signs of money beside the digits, of all parts of a format that have digits. */
  private def units(code: String): Vector[String] =
    Token
      .replaceAllIn(code, token => Matcher.quoteReplacement(shown(token)))
      .split(';')
      .filter(Digit.findFirstIn(_).isDefined)
      .flatMap(Unit.findAllIn(_))
      .map(PublishedText.short)
      .distinct
      .toVector

  /** A text without what would be read as a digit or as the end of a part, and of the rest only
    * these and signs of money: other letters stand for something else.
    */
  private def shown(token: Regex.Match): String =
    val text = Vector(Quoted, Escaped, Money).flatMap(name => Option(token.group(name))).headOption
    val isGeneral = Option(token.group(General)).isDefined
    text match
      case Some(literal)               => Structure.replaceAllIn(literal, " ")
      case _ if isGeneral              => "0"
      case _ if isPlain(token.matched) => token.matched
      case _                           => " "

  private def isPlain(token: String): Boolean =
    Structure.matches(token) || token.forall(Character.getType(_) == Character.CURRENCY_SYMBOL)
