package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{PhpNumber, Scan, ScanMessages, ScansOf}

/** Which scans of a work a `<pages>` names by `from`, `to`, `include`, `exclude` and `step`
  * (`PagesTagRendererTrait::renderTag`). What is wrong with them is told by the key of a message.
  *
  * @param digits
  *   a number that the wiki's language writes, as PHP reads it
  * @param titleOf
  *   the scan that a name without its namespace is of
  * @param hold
  *   counts what the numbers of a list take up, in characters, before they are made
  */
final private[html] class ScanRanges(
    digits: String => String,
    titleOf: String => Option[PageTitle],
    hold: Long => Unit
):
  import ScanRanges.*

  /** The scans of `work` that `value` names, which gives the attributes of the tag. */
  def chosen(value: String => Option[String], work: ScansOf): Either[String, Vector[Scan]] =
    if work.isFile then byPlaces(value, work.scans) else Right(byTitles(value, work.scans))

  /** From the one called `from` on, or the first one, until `to`, each time that they come. */
  private def byTitles(value: String => Option[String], scans: Vector[Scan]): Vector[Scan] =
    def named(name: String) = value(name).filter(isTrue).flatMap(titleOf)
    val (from, to) = (named("from"), named("to"))
    val isIn = scans.scanLeft((isOpen = from.isEmpty, isShown = false)): (before, scan) =>
      val isShown = before.isOpen || from.contains(scan.title)
      (isOpen = isShown && !to.contains(scan.title), isShown = isShown)
    scans.zip(isIn.tail).collect { case (scan, state) if state.isShown => scan }

  private def byPlaces(
      value: String => Option[String],
      scans: Vector[Scan]
  ): Either[String, Vector[Scan]] =
    for
      step <- stepOf(value("step").map(digits))
      included <- value("include").filter(isTrue).fold(Right(Vector.empty))(listed)
      between <- between(value("from").map(digits), value("to").map(digits), scans.size)
      excluded <- value("exclude").filter(isTrue).fold(Right(Vector.empty))(listed)
      left = without(included ++ between, excluded.map(_.written).toSet)
      _ <- Either.cond(left.size.toDouble / step <= MostScans, (), ScanMessages.TooLarge)
      // One that is written in two ways, `5` and `05`, is there twice, in the order of the tag.
      sorted = left.sortBy(_.number)
      _ <- Either.cond(
        sorted.lastOption.forall(_.number <= scans.size),
        (),
        ScanMessages.InvalidInterval
      )
    yield
      val first = sorted.headOption.fold(0L)(_.number % step)
      sorted.filter(_.number % step == first).map(one => scans(one.number.toInt - 1))

  private def stepOf(written: Option[String]): Either[String, Long] =
    written.filter(isTrue) match
      case None                                                                   => Right(1L)
      case Some(text) if PhpNumber.isNumeric(text) && PhpNumber.number(text) >= 1 =>
        Right(PhpNumber.whole(text).max(1L))
      case _ => Left(ScanMessages.NoNumber)

  private def between(
      from: Option[String],
      to: Option[String],
      count: Int
  ): Either[String, Vector[Place]] =
    val (first, last) = (from.filter(isTrue), to.filter(isTrue))
    if first.isEmpty && last.isEmpty then Right(Vector.empty)
    else if !(first ++ last).forall(isWhole) then Left(ScanMessages.NoNumber)
    else
      val (start, end) = (first.fold(1L)(numberOf), last.fold(count.toLong)(numberOf))
      Either.cond(
        start > 0 && start <= end && end <= count,
        (start to end).map(Place.of).toVector,
        ScanMessages.InvalidInterval
      )

  /** The numbers that `list` has, such as `1-3,7` (`parseNumList`). */
  private def listed(list: String): Either[String, Vector[Place]] =
    val parts = Ignored.foldLeft(list)(_.replace(_, "")).split(",", -1).toVector
    val spans = parts.map(spanOf)
    if spans.exists(_.isEmpty) then Left(ScanMessages.InvalidInterval)
    else
      val all = spans.flatten
      // A number past any file ends as [[Largest]], so the sum may be too large for one.
      val size = all.map(span => span.last.toDouble - span.first.number + 1).sum
      if size > MostListed then Left(ScanMessages.TooLarge)
      else
        hold(size.toLong * OfPlace)
        Right(all.flatMap(span => span.first +: (span.first.number + 1 to span.last).map(Place.of)))

  private def spanOf(part: String): Option[Span] =
    part.split("-", -1).toVector match
      case Vector(one)         => spanOf(one, one)
      case Vector(first, last) => spanOf(first, last)
      case _                   => None

  private def spanOf(first: String, last: String): Option[Span] =
    val isSpan = isWhole(first) && isWhole(last) &&
      numberOf(first) > 0 && numberOf(last) >= numberOf(first)
    Option.when(isSpan)(Span(Place(first, numberOf(first)), numberOf(last)))

private[html] object ScanRanges:

  /** A scan by its place in the file, as the tag writes it: `5` and `05` are not the same. */
  final private case class Place(written: String, number: Long)

  private object Place:
    def of(number: Long): Place = Place(number.toString, number)

  final private case class Span(first: Place, last: Long)

  /** The most scans of one tag. */
  private val MostScans = 1000

  /** The most numbers of a list; no file has so many pages. MediaWiki has no such limit, but it
    * ends without an answer when its memory does.
    */
  private val MostListed = 100_000

  /** As many characters as a number of a list takes up. */
  private val OfPlace = 20L

  /** What MediaWiki leaves out of a list: blanks, and a line break and a tab as PHP writes them. */
  private val Ignored = Vector(" ", "\\t", "\\n")

  /** Whether `text` is not one of those that PHP takes for `false`. */
  def isTrue(text: String): Boolean = text.nonEmpty && text != "0"

  private def isWhole(text: String): Boolean =
    text.nonEmpty && text.forall(char => char >= '0' && char <= '9')

  /** Past any file, and one more is still a number. */
  private val Largest = Long.MaxValue - 1

  private def numberOf(digits: String): Long = digits.toLongOption.fold(Largest)(_.min(Largest))

  /** `all`, each once as it is written, without those that are written as one of `left`. */
  private def without(all: Vector[Place], left: Set[String]): Vector[Place] =
    val seen = mutable.HashSet.from(left)
    all.filter(one => seen.add(one.written))
