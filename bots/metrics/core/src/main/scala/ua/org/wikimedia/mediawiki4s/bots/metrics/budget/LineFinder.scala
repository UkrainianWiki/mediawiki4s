package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import scala.collection.immutable.BitSet
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFile
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** What the accounting writes for a line. `key` is how it is compared: in any case, with any spaces
  * and dashes, and without a dot at its end or marks that no eye sees.
  */
private[budget] final class WrittenLine(text: String):

  import WrittenLine.*

  private val line: String =
    undotted(InputFile.unquoted(PublishedText.line(Unseen.replaceAllIn(text, ""))))

  val key: String = keyOf(line)

  /** Whether it names no line: it is empty, or a dash. */
  def isNothing: Boolean = key.isEmpty || PublishedText.isBlank(line)

  private val alone: Option[LineNumber] = LineNumber.read(line)
  private val (before, rest) = LineNumber.before(line)

  /** The number that it is or begins with. */
  val number: Option[String] = alone.orElse(before).map(numberKey)

  /** The name after the number, `None` for a number alone and for a name without one. */
  val afterNumber: Option[String] = before.map(_ => Leading.replaceFirstIn(rest, ""))

  /** The names that it may be: none for a number alone, and two where a number that it begins with
    * may be a part of the name.
    */
  def names: Vector[LineName] =
    val whole = Option.when(alone.isEmpty && !before.exists(_.isSure))(line)
    (whole ++ afterNumber).map(LineName.of).toVector

private[budget] object WrittenLine:

  /** Marks of direction and others without a look of their own. */
  private val Unseen = """\p{Cf}""".r
  private val LastDots = """[.\s]+$""".r

  /** What parts a number from its name: `1.3 - Prizes`. */
  private val Leading = """^[\p{Pd}\u2212:]\s*""".r
  private val Dash = """\p{Pd}""".r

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

  def find(written: WrittenLine): FoundLine =
    pairs.get(written.key) match
      case Some(key) if keys(key) => FoundLine.At(key)
      case Some(_)                => FoundLine.Gone
      case None                   =>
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
    * many words of the longer name the other has too.
    */
  def likely(written: WrittenLine): Vector[LineKey] =
    val number = written.number
    val names = written.names.map(name => name.whole -> name.words.distinct.map(placesOf))
    def likeness(line: Own, at: Int): Double =
      val ofNumber: Double = if number.isDefined && line.number == number then 1 else 0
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
