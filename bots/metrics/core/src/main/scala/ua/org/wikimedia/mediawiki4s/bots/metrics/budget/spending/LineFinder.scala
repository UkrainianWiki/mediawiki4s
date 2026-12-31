package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import java.time.LocalDate

import scala.collection.immutable.BitSet
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.LineCell
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.{Line, LineKey, LineName, LineNumber}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.InputFile
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** What the accounting writes for a line. `key` is how it is compared: in any case, with any spaces
  * and dashes, and without a dot at its end or marks that no eye sees.
  */
private[budget] final class WrittenLine(text: String, as: LineCell):

  import WrittenLine.*

  private val line: String =
    undotted(InputFile.unquoted(PublishedText.line(Unseen.replaceAllIn(text, ""))))

  val key: String = keyOf(line)

  /** The date that stands there. */
  def day: Option[LocalDate] = as match
    case LineCell.Day(day)               => Some(day)
    case LineCell.Text | LineCell.Number => None

  def isNumber: Boolean = as == LineCell.Number

  /** Whether it names no line: it is empty, or a dash. */
  def isNothing: Boolean = key.isEmpty || PublishedText.isBlank(line)

  private val alone: Option[LineNumber] = LineNumber.read(line)
  private val (before, rest) = LineNumber.before(line)

  /** The number that it is or begins with. */
  val number: Option[String] = alone.orElse(before).map(numberKey)

  /** The name after the number, `None` for a number alone and for a name without one. */
  val afterNumber: Option[String] = before.map(_ => Leading.replaceFirstIn(rest, ""))

  private val hasLetter: Boolean = line.exists(_.isLetter)

  /** The numbers that a line may have, wherever they stand: `№ 1.10`, or `1,10`. One without a
    * point is a number of anything where there are letters too.
    */
  def numbers: Vector[String] =
    val inside = Inside.findAllIn(line).toVector.filter(of => !hasLetter || of.exists(isMark))
    (number ++ inside
      .map(_.replace(',', '.'))
      .flatMap(LineNumber.read(_))
      .map(numberKey)).toVector.distinct

  /** The names that it may be, without the numbers in them: none without a letter, and two where a
    * number that it begins with may be a part of the name.
    */
  def names: Vector[LineName] =
    val whole = Option.when(hasLetter && !before.exists(_.isSure))(line)
    (whole ++ afterNumber).map(name => LineName.of(Parted.replaceAllIn(name, " "))).toVector

private[budget] object WrittenLine:

  /** Of a text. */
  def apply(text: String): WrittenLine = new WrittenLine(text, LineCell.Text)

  /** Marks of direction and others without a look of their own. */
  private val Unseen = """\p{Cf}""".r
  private val LastDots = """[.\s]+$""".r

  /** What parts a number from its name: `1.3 - Prizes`. */
  private val Leading = """^[\p{Pd}\u2212:]\s*""".r
  private val Dash = """\p{Pd}""".r

  /** A number, and one with a point or a comma. */
  private val Inside = """(?<![0-9.,])[0-9]{1,4}(?:[.,][0-9]{1,4})*(?![0-9])""".r
  private val Parted = """(?<![0-9.,])[0-9]{1,4}(?:[.,][0-9]{1,4})+(?![0-9])""".r

  private def isMark(letter: Char): Boolean = letter == '.' || letter == ','

  private def undotted(text: String): String = LastDots.replaceFirstIn(text, "")

  private def keyOf(line: String): String = undotted(LineName.of(line).whole)

  /** `1.3` and `1.30` are two numbers, and `1.X` is one in either alphabet. */
  def numberKey(number: LineNumber): String =
    Dash.replaceAllIn(number.parts.mkString("."), "-")

/** What was found of a way to write a line. */
private[budget] enum FoundLine:
  case At(key: LineKey)

  /** It is paired with a line that is not there. */
  case Gone

  /** It is a number that may be of several lines. */
  case LostZero

  /** No line has it for certain. */
  case Unknown

/** Finds the lines of one fund and year by what is written: by the `pairs`, by the key of what they
  * have written, else by a number, a name or both that one line alone has.
  */
private[budget] final class LineFinder(lines: Vector[Line], pairs: Map[String, LineKey]):

  /** A line with what it is found by. */
  private final case class Own(
      key: LineKey,
      number: Option[String],
      written: String,
      name: String,
      words: Vector[String]
  )

  private val own: Vector[Own] = lines.filterNot(_.isTotal).map { line =>
    val name = LineName.of(line.name)
    Own(
      line.key,
      line.number.flatMap(numberOf),
      WrittenLine(line.name).key,
      name.whole,
      name.words.distinct
    )
  }
  private val keys: Set[LineKey] = own.map(_.key).toSet
  private val byName: Map[String, Vector[Own]] = own.groupBy(_.written)
  private val byNumber: Map[String, Vector[Own]] =
    own.flatMap(line => line.number.map(_ -> line)).groupMap((number, _) => number)((_, of) => of)

  private def numberOf(text: String): Option[String] =
    LineNumber.read(PublishedText.line(text)).map(WrittenLine.numberKey)

  /** The numbers of the lines that are one number to a spreadsheet: `2.1` and `2.10`. */
  private val byValue: Map[BigDecimal, Vector[String]] =
    own
      .flatMap(_.number)
      .distinct
      .flatMap(of => LineFinder.value(of).map(_ -> of))
      .groupMap((value, _) => value)((_, of) => of)

  /** The numbers of several lines that a cell with a number may have had. */
  private def lostZero(written: WrittenLine): Option[Vector[String]] =
    Option.when(written.isNumber)(written.key).flatMap(sameValue)

  private def sameValue(number: String): Option[Vector[String]] =
    LineFinder.value(number).flatMap(byValue.get).filter(_.sizeIs > 1)

  /** Whether a text that no pair settles is what a spreadsheet writes for the numbers of several
    * lines: `2.1`, and not `2.10`.
    */
  def mayLackZero(written: WrittenLine): Boolean =
    !pairs.contains(written.key) && sameValue(written.key).isDefined &&
      LineFinder.value(written.key).exists(LineFinder.shown(_) == written.key)

  /** What a person may have typed for a date that stands in the place of a line, in the expenses of
    * a `year`: day and month in that year or beside it, or else day, month and year; for the first
    * day of a month its month and year too, as `1.13` for January 2013. Those that are numbers of
    * lines, or all where none is.
    */
  private def typed(day: LocalDate, year: Int): Vector[String] =
    val month = day.getMonthValue.toString
    val inCentury = (day.getYear % LineFinder.Century).toString
    val short = s"${day.getDayOfMonth.toString}.$month"
    val whole = s"$short.$inCentury"
    val ofDay = if (day.getYear - year).abs <= 1 then Vector(short, whole) else Vector(whole, short)
    val ways = ofDay ++ Option.when(day.getDayOfMonth == 1)(s"$month.$inCentury")
    Some(ways.filter(isNumbered)).filter(_.nonEmpty).getOrElse(ways)

  private def isNumbered(number: String): Boolean = own.exists(hasParts(_, number))

  /** Whether a line's number has these parts, `1.03` too for `1.3`. */
  private def hasParts(line: Own, number: String): Boolean =
    line.number.exists(LineFinder.parts(_) == LineFinder.parts(number))

  /** What a spreadsheet may have made of a number, in the expenses of a `year`. */
  def changed(written: WrittenLine, year: Int): Option[ChangedNumber] =
    lostZero(written)
      .map(ChangedNumber.LostZero(_))
      .orElse(written.day.map(day => ChangedNumber.Date(typed(day, year))))

  def find(written: WrittenLine): FoundLine =
    pairs.get(written.key) match
      case _ if lostZero(written).isDefined => FoundLine.LostZero
      case Some(key) if keys(key)           => FoundLine.At(key)
      case Some(_)                          => FoundLine.Gone
      case None if written.day.isDefined    => FoundLine.Unknown
      case None                             =>
        fitting(written).map(_.key).distinct match
          case Vector(key) => FoundLine.At(key)
          case _           => FoundLine.Unknown

  /** The lines that have all that is written: a number and a name are one line's. */
  private def fitting(written: WrittenLine): Vector[Own] =
    val numbered = written.number.flatMap(byNumber.get).getOrElse(Vector.empty)
    val withNumber = written.afterNumber.fold(numbered)(name =>
      numbered.filter(_.written == WrittenLine(name).key)
    )
    withNumber ++ byName.getOrElse(written.key, Vector.empty)

  /** The words of the lines' names, with the places of the lines that have them. */
  private val places: Vector[(String, BitSet)] =
    val words = own.zipWithIndex.flatMap((line, at) => line.words.map(_ -> at))
    words.groupMap((word, _) => word)((_, at) => at).view.mapValues(BitSet(_*)).toVector

  /** The places of the lines with a word like this one, each word looked for once. */
  private val having: mutable.Map[String, BitSet] = mutable.Map.empty

  private def placesOf(word: String): BitSet = having.getOrElseUpdate(
    word,
    places
      .filter((of, _) => LineName.isOneWord(word, of))
      .map((_, at) => at)
      .fold(BitSet.empty)(_ | _)
  )

  /** At most three lines that have the number or words of the name, those most alike first: by how
    * many words of the longer name the other has too. Those of a number that a spreadsheet
    * `changed` are the lines with what it may have been.
    */
  def likely(written: WrittenLine, changed: Option[ChangedNumber]): Vector[LineKey] =
    changed match
      case Some(ChangedNumber.LostZero(numbers)) => numbered(numbers)
      case Some(ChangedNumber.Date(typed))       => numbered(typed)
      case None                                  => alike(written)

  private def numbered(numbers: Vector[String]): Vector[LineKey] =
    numbers
      .flatMap(number => own.filter(hasParts(_, number)))
      .map(_.key)
      .distinct
      .take(LineFinder.MostLikely)

  private def alike(written: WrittenLine): Vector[LineKey] =
    val numbers = written.numbers.toSet
    val values = if written.isNumber then numbers.flatMap(LineFinder.value) else Set.empty
    val names = written.names.map(name => name.whole -> name.words.distinct.map(placesOf))
    def likeness(line: Own, at: Int): Double =
      val isNumbered = line.number.exists(of =>
        numbers(of) || values.nonEmpty && LineFinder.value(of).exists(values)
      )
      val ofNumber: Double = if isNumbered then 1 else 0
      val ofNames = names.map { (whole, words) =>
        val shared = words.count(_(at)).min(line.words.size)
        if whole == line.name then 1.0
        else shared.toDouble / words.size.max(line.words.size).max(1)
      }
      ofNames.foldLeft(0.0)(_.max(_)) + ofNumber
    own.zipWithIndex
      .map((line, at) => line.key -> likeness(line, at))
      .filter((_, likeness) => likeness > 0)
      .sortBy((_, likeness) => -likeness)
      .take(LineFinder.MostLikely)
      .map((key, _) => key)

private[budget] object LineFinder:
  private val MostLikely = 3
  private val Century = 100

  private val Decimal = """[0-9]{1,20}(?:\.[0-9]{1,20})?""".r

  /** What a spreadsheet takes a line's number for, `None` where it stays a text. */
  private def value(number: String): Option[BigDecimal] =
    Option.when(Decimal.matches(number))(BigDecimal(number))

  private def shown(number: BigDecimal): String =
    number.bigDecimal.stripTrailingZeros.toPlainString

  private def parts(number: String): Vector[String] =
    number.split('.').toVector.map(part => part.toIntOption.fold(part)(_.toString))
