package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import scala.annotation.tailrec

/** A line as it is looked for: by its name, the position of what it stands `under`, and its number.
  */
private[budget] final case class Named(name: LineName, under: Option[Int], number: Option[String])

/** Finds which lines of a reading are which of those kept, both by their positions. A line is
  * another's by its name and that of its parent, whose own parents must be each other's too. An
  * inner heading that only one of them has is passed over, though never a line at the top. What is
  * not certain is matched with nothing.
  *
  * Several lines of one name are told apart by a number and a sum that both agree, then by a
  * number, then by a sum, each time where one line alone has it on either side; and by their order
  * only where as many are left of both, and no number is another than the one across.
  *
  * Of the lines whose names find nothing, two are one when they are the only two in their place
  * with a number, and `isReworded` holds for them.
  *
  * `sameSums` are the ways in which sums agree, the surest first.
  */
private[budget] final class LineMatcher(
    read: Vector[Named],
    kept: Vector[Named],
    sameSums: Vector[(Int, Int) => Boolean],
    isReworded: (Int, Int) => Boolean
):

  import LineMatcher.*

  /** The position of the line kept by that of the line read. */
  def matches: Map[Int, Int] = extended(Map.empty)

  private val signs: Vector[(Int, Int) => Boolean] =
    sameSums.map(same => (at: Int, of: Int) => sameNumber(at, of) && same(at, of)) ++
      (sameNumber +: sameSums)

  private val rules: Vector[Found => Vector[(Int, Int)]] =
    Vector(certain) ++ signs.map(sign => told(_, sign)) ++
      Vector(inOrder, passingOver, byBareName, reworded(_, _.isBeside), reworded(_, _ => true))

  @tailrec private def extended(known: Map[Int, Int]): Map[Int, Int] =
    val found = Found(known, known.map((at, of) => of -> at))
    rules.iterator.map(_(found)).find(_.nonEmpty) match
      case Some(more) => extended(known ++ more)
      case None       => known

  /** The only lines of a name right under one parent, where no others are deeper there or the
    * number says so too.
    */
  private def certain(found: Found): Vector[(Int, Int)] =
    for
      group <- placed(found, whole)
      (at, of) <- group.beside.onlyPair
      if group.onlyPair.isDefined || sameNumber(at, of)
      if found.isFree(at, of)
    yield at -> of

  /** Those that alone have a `sign` in common, of the lines of a name that are left in a place. */
  private def told(found: Found, sign: (Int, Int) => Boolean): Vector[(Int, Int)] =
    for
      group <- placed(found, whole)
      left = group.without(found)
      at <- left.read
      of <- left.kept.filter(one => sign(at.line, one.line)) match
        case Vector(only) if left.read.count(one => sign(one.line, only.line)) == 1 => Some(only)
        case _                                                                      => None
      if at.isBeside || of.isBeside
    yield at.line -> of.line

  private def inOrder(found: Found): Vector[(Int, Int)] =
    placed(found, whole).flatMap { group =>
      val left = group.without(found)
      if left.beside == left then ordered(left)
      else group.beside.onlyPair.filter(found.isFree(_, _)).filterNot(otherNumber(_, _)).toVector
    }

  private def ordered(left: Group): Vector[(Int, Int)] =
    val ofOneNumber = for
      (number, at) <- left.read.groupBy(one => read(one.line).number).toVector
      of = left.kept.filter(one => kept(one.line).number == number)
      if at.sizeIs == of.size
      pair <- Group(at, of).pairs
    yield pair
    val isClear = left.read.sizeIs == left.kept.size && !left.pairs.exists(otherNumber(_, _))
    if ofOneNumber.isEmpty && isClear then left.pairs else ofOneNumber

  /** The only two of a name in a line that is matched, one of them right under it. */
  private def passingOver(found: Found): Vector[(Int, Int)] =
    placed(found, whole).flatMap(onlyTwo(_, found))

  private def byBareName(found: Found): Vector[(Int, Int)] =
    placed(found, line => Some(line.name.bare))
      .flatMap(onlyTwo(_, found))
      .filter((at, of) => read(at).name.isOneWith(kept(of).name))

  private def onlyTwo(group: Group, found: Found): Option[(Int, Int)] =
    group.onlyPair.filter((at, of) =>
      found.isFree(at, of) && (group.read ++ group.kept).exists(_.isBeside)
    )

  /** The only two that are left with a number in a place, among those for which `counts` holds. */
  private def reworded(found: Found, counts: Member => Boolean): Vector[(Int, Int)] =
    for
      group <- placed(found, _.number)
      left = group.without(found).filter(counts)
      (at, of) <- onlyTwo(left, found)
      if isReworded(at, of)
    yield at -> of

  private def whole(line: Named): Option[String] = Some(line.name.whole)

  private def sameNumber(at: Int, of: Int): Boolean =
    read(at).number.isDefined && read(at).number == kept(of).number

  private def otherNumber(at: Int, of: Int): Boolean =
    read(at).number.isDefined && kept(of).number.isDefined && !sameNumber(at, of)

  /** All lines by the nearest line above them that is matched, or those at the top, and by what
    * `key` gives of them.
    */
  private def placed(found: Found, key: Named => Option[String]): Vector[Group] =
    val ofRead = members(read, found.ofRead.contains, key)
      .map((place, one) => place.copy(under = place.under.map(found.ofRead)) -> one)
      .groupMap((place, _) => place)((_, one) => one)
    val ofKept = members(kept, found.ofKept.contains, key)
      .groupMap((place, _) => place)((_, one) => one)
    ofRead.toVector.flatMap((place, at) => ofKept.get(place).map(Group(at, _)))

  private def members(
      lines: Vector[Named],
      isMatched: Int => Boolean,
      key: Named => Option[String]
  ): Vector[(Place, Member)] =
    @tailrec def matchedAbove(at: Int): Option[Int] =
      if isMatched(at) then Some(at)
      else
        lines(at).under match
          case Some(above) => matchedAbove(above)
          case None        => None
    for
      (line, at) <- lines.zipWithIndex
      text <- key(line)
      above = line.under.flatMap(matchedAbove)
      if above.isDefined || line.under.isEmpty
    yield Place(above, text) -> Member(at, above == line.under)

private[budget] object LineMatcher:

  /** What is matched, from both sides. */
  private final case class Found(ofRead: Map[Int, Int], ofKept: Map[Int, Int]):
    def isFree(at: Int, of: Int): Boolean = !ofRead.contains(at) && !ofKept.contains(of)

  /** A text under a line that is matched, or at the top. */
  private final case class Place(under: Option[Int], text: String)

  /** A line of a place, and whether it stands right there: under no heading that is not matched. */
  private final case class Member(line: Int, isBeside: Boolean)

  /** The lines of one place and text. */
  private final case class Group(read: Vector[Member], kept: Vector[Member]):

    def filter(holds: Member => Boolean): Group = Group(read.filter(holds), kept.filter(holds))

    def beside: Group = filter(_.isBeside)

    /** Those that are not matched yet. */
    def without(found: Found): Group =
      Group(
        read.filterNot(one => found.ofRead.contains(one.line)),
        kept.filterNot(one => found.ofKept.contains(one.line))
      )

    def pairs: Vector[(Int, Int)] = read.lazyZip(kept).map((at, of) => at.line -> of.line).toVector

    def onlyPair: Option[(Int, Int)] =
      Option.when(read.sizeIs == 1 && kept.sizeIs == 1)(pairs).flatMap(_.headOption)
