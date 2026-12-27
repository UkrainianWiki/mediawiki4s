package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.text.Normalizer

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.KeptCell

/** A line as it is looked for: by its name and the position of what it stands `under`. */
private[budget] final case class Named(name: LineName, under: Option[Int])

/** A line's name as it is compared: in any case, with any spaces and dashes. `bare` is without a
  * remark in brackets at its end.
  */
private[budget] final case class LineName(whole: String, bare: String):
  def hasRemark: Boolean = whole != bare

private[budget] object LineName:

  private val Dash = """\s*[\p{Pd}\u2212]\s*""".r
  private val Remark = """\s*\([^()]*\)$""".r

  def of(text: String): LineName =
    val key = KeptCell.key(Normalizer.normalize(text, Normalizer.Form.NFC))
    val whole = Dash.replaceAllIn(key, "-")
    val bare = Remark.replaceFirstIn(whole, "")
    LineName(whole, if bare.isEmpty then whole else bare)

/** Finds which lines of a reading are which of those kept, both by their positions. A line is
  * another's by its name and that of its parent, whose own parents must be each other's too. An
  * inner heading that only one of them has is passed over, though never a line at the top. What is
  * not certain is matched with nothing. Whole names go before those without their remarks.
  *
  * `likeness` is how much a line read is like one kept of which it would change nothing, and `None`
  * for one that it would change; `isTwin` is whether the one kept is all that the one read would be
  * as a new line. By `sameNumber` and `sameSum` lines of one name are told apart where one side has
  * more of them; neither alone matches anything.
  */
private[budget] final class LineMatcher(
    read: Vector[Named],
    kept: Vector[Named],
    likeness: (Int, Int) => Option[Int],
    isTwin: (Int, Int) => Boolean,
    sameNumber: (Int, Int) => Boolean,
    sameSum: (Int, Int) => Boolean
):

  import LineMatcher.*

  /** The position of the line kept by that of the line read. */
  def matches: Map[Int, Int] = extended(Map.empty)

  private val rules: Vector[Found => Vector[(Int, Int)]] =
    Vector(direct, severalDirect, passingOver, directByBareName, passingOverByBareName)

  @tailrec private def extended(known: Map[Int, Int]): Map[Int, Int] =
    val found = Found(known, known.map((of, at) => at -> of))
    rules.iterator.map(_(found)).find(_.nonEmpty) match
      case Some(more) => extended(known ++ more)
      case None       => known

  /** The only lines of a name under one parent. */
  private def direct(found: Found): Vector[(Int, Int)] =
    beside(found, _.whole).filter(_.isOnePair).flatMap(_.without(found).inOrder)

  private def directByBareName(found: Found): Vector[(Int, Int)] =
    beside(found, _.bare).flatMap(onlyOne(_, found))

  /** Several lines of one name under one parent; where a heading that only one side has holds more
    * of them, only those that an earlier reading added.
    */
  private def severalDirect(found: Found): Vector[(Int, Int)] =
    val all = within(found, _.whole).toSet
    for
      group <- beside(found, _.whole)
      isWhole = group.kept.forall(kept(_).under.isEmpty) || all(group)
      left = group.without(found)
      pair <- if isWhole then ofOneName(left) else twins(left)
    yield pair

  /** Lines of one name in one line that is matched, where one of them stands right under it: the
    * only ones of the name, or the only ones of the name with their number. Those that are matched
    * count too.
    */
  private def passingOver(found: Found): Vector[(Int, Int)] =
    for
      group <- within(found, _.whole)
      (at, of) <- if group.isOnePair then group.inOrder else alone(group, sameNumber)
      if isUnderMatched(at, of, found) && !found.ofRead.contains(at) && !found.ofKept.contains(of)
    yield at -> of

  private def passingOverByBareName(found: Found): Vector[(Int, Int)] =
    within(found, _.bare).flatMap(onlyOne(_, found)).filter(isUnderMatched(_, _, found))

  private def isUnderMatched(at: Int, of: Int, found: Found): Boolean =
    read(at).under.exists(found.ofRead.contains) || kept(of).under.exists(found.ofKept.contains)

  /** All lines by their names and what they stand right under, where that is matched. */
  private def beside(found: Found, name: LineName => String): Vector[Group] =
    val ofRead = read.zipWithIndex.flatMap { (line, at) =>
      line.under match
        case None        => Some(Place(None, name(line.name)) -> at)
        case Some(above) =>
          found.ofRead.get(above).map(of => Place(Some(of), name(line.name)) -> at)
    }
    val ofKept = kept.zipWithIndex.map((line, at) => Place(line.under, name(line.name)) -> at)
    grouped(ofRead, ofKept)

  /** All lines by their names and the nearest line above them that is matched. */
  private def within(found: Found, name: LineName => String): Vector[Group] =
    val ofRead = for
      (line, at) <- read.zipWithIndex
      above <- matchedAbove(read, found.ofRead.contains, line.under)
    yield Place(Some(found.ofRead(above)), name(line.name)) -> at
    val ofKept = for
      (line, at) <- kept.zipWithIndex
      above <- matchedAbove(kept, found.ofKept.contains, line.under)
    yield Place(Some(above), name(line.name)) -> at
    grouped(ofRead, ofKept)

  @tailrec private def matchedAbove(
      lines: Vector[Named],
      isMatched: Int => Boolean,
      at: Option[Int]
  ): Option[Int] = at match
    case Some(above) if !isMatched(above) => matchedAbove(lines, isMatched, lines(above).under)
    case other                            => other

  private def ofOneName(group: Group): Vector[(Int, Int)] =
    if group.read.sizeIs == group.kept.size then
      val changesNothing = group.inOrder.forall((at, of) => likeness(at, of).isDefined)
      Option.unless(changesNothing)(group).flatMap(unchanged).getOrElse(group.inOrder)
    else
      Vector(twins(group), alone(group, sameNumber), alone(group, sameSum))
        .find(_.nonEmpty)
        .getOrElse(Vector.empty)

  /** The only two of a name, one of them with a remark; none where a third is beside them, though
    * it is matched.
    */
  private def onlyOne(group: Group, found: Found): Option[(Int, Int)] =
    (group.read, group.kept) match
      case (Vector(one), Vector(other)) =>
        val isCertain = !read(one).name.hasRemark || !kept(other).name.hasRemark
        Option.when(isCertain && group.without(found).isOnePair)(one -> other)
      case _ => None

  /** Each line read with one of which it changes nothing, the most alike first, when all have such
    * a one: a workbook that is read again finds its own lines.
    */
  private def unchanged(group: Group): Option[Vector[(Int, Int)]] =
    val candidates = group.read.map(at =>
      at -> (for
        of <- group.kept
        like <- likeness(at, of)
      yield of -> like).sortBy((_, like) => -like).map((of, _) => of)
    )
    Some(firstFree(candidates.sortBy((_, of) => of.size))).filter(_.sizeIs == group.read.size)

  /** The lines that an earlier reading added, which are alike in all that is known of them. */
  private def twins(group: Group): Vector[(Int, Int)] =
    firstFree(group.read.map(at => at -> group.kept.filter(isTwin(at, _))))

  /** Each line read with the first of its candidates that no other has. */
  private def firstFree(candidates: Vector[(Int, Vector[Int])]): Vector[(Int, Int)] =
    candidates.foldLeft(Vector.empty[(Int, Int)]) { case (found, (at, of)) =>
      found ++ of.find(one => !found.exists((_, taken) => taken == one)).map(at -> _)
    }

  /** The pairs of which each is the `same` as no other of the group. */
  private def alone(group: Group, same: (Int, Int) => Boolean): Vector[(Int, Int)] =
    for
      at <- group.read
      of <- group.kept.filter(same(at, _)) match
        case Vector(only) if group.read.count(same(_, only)) == 1 => Some(only)
        case _                                                    => None
    yield at -> of

private[budget] object LineMatcher:

  /** What is matched, from both sides. */
  private final case class Found(ofRead: Map[Int, Int], ofKept: Map[Int, Int])

  /** A name under a line kept, or at the top. */
  private final case class Place(under: Option[Int], name: String)

  /** The lines of one place. */
  private final case class Group(read: Vector[Int], kept: Vector[Int]):

    /** Those that are not matched yet. */
    def without(found: Found): Group =
      Group(read.filterNot(found.ofRead.contains), kept.filterNot(found.ofKept.contains))

    def isOnePair: Boolean = read.sizeIs == 1 && kept.sizeIs == 1
    def inOrder: Vector[(Int, Int)] = read.zip(kept)

  private def grouped(read: Vector[(Place, Int)], kept: Vector[(Place, Int)]): Vector[Group] =
    val byPlace = kept.groupMap((place, _) => place)((_, at) => at)
    read
      .groupMap((place, _) => place)((_, at) => at)
      .toVector
      .flatMap((place, of) => byPlace.get(place).map(Group(of, _)))
