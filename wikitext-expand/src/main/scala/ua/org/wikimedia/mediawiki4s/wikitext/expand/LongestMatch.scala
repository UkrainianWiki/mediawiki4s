package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.annotation.tailrec
import scala.collection.immutable.BitSet
import scala.collection.mutable

/** What a piece of a text may look like. */
private[expand] enum Shape:
  case Empty
  case One(chars: Set[Char])
  case Then(first: Shape, second: Shape)
  case Or(one: Shape, other: Shape)
  case Many(shape: Shape)

  def ~(next: Shape): Shape = Then(this, next)
  def |(other: Shape): Shape = Or(this, other)

  /** This once or not at all. */
  def maybe: Shape = Or(this, Empty)

  /** This any number of times. */
  def many: Shape = Many(this)

  /** This once or more. */
  def some: Shape = this ~ many

  /** This from `least` to `most` times. */
  def times(least: Int, most: Int): Shape =
    val more = (least until most).foldLeft(Empty: Shape)((rest, _) => (this ~ rest).maybe)
    (0 until least).foldLeft(more)((rest, _) => this ~ rest)

private[expand] object Shape:

  /** Stands after the last character of a text. */
  val End: Char = '\u0000'

  def oneOf(chars: String): Shape = One(chars.toSet)

  def between(first: Char, last: Char): Shape = One((first to last).toSet)

  /** `text` as it is. */
  def exactly(text: String): Shape = inOrder(text.map(char => One(Set(char))))

  /** `text` in capitals or not. */
  def word(text: String): Shape =
    // PHP folds the letters of ASCII alone: a `Μ` in Greek is no `µ`.
    def both(char: Char) =
      if char < FirstBeyondAscii then Set(char.toLower, char.toUpper) else Set(char)
    inOrder(text.map(char => One(both(char))))

  private val FirstBeyondAscii = '\u0080'

  /** One of `texts`, in capitals or not. */
  def words(texts: String*): Shape = texts.map(word).reduce(_ | _)

  private def inOrder(shapes: Seq[Shape]): Shape = shapes.reduce(_ ~ _)

/** Finds which of the `shapes` takes most of a text at a place, the first of them among equals, in
  * one pass over that text.
  *
  * The shapes are made into one table of states: each state is the set of the characters of the
  * shapes that may come next.
  */
private[expand] final class LongestMatch(shapes: Vector[Shape]):

  import LongestMatch.{Ends, Found, NoState, Place}

  private val places = mutable.ArrayBuffer.empty[Place]
  private val following = mutable.ArrayBuffer.empty[BitSet]

  private val start: BitSet =
    shapes.zipWithIndex.foldLeft(BitSet.empty):
      case (all, (shape, index)) =>
        val ends = laidOut(shape)
        val end = placeOf(Place.EndOf(index))
        follow(ends.last, BitSet(end))
        all ++ ends.first ++ (if ends.mayBeEmpty then BitSet(end) else BitSet.empty)

  private def placeOf(what: Place): Int =
    places += what
    following += BitSet.empty
    places.size - 1

  private def follow(before: BitSet, next: BitSet): Unit =
    before.foreach(place => following(place) = following(place) ++ next)

  private def laidOut(shape: Shape): Ends = shape match
    case Shape.Empty      => Ends(BitSet.empty, BitSet.empty, mayBeEmpty = true)
    case Shape.One(chars) =>
      val place = BitSet(placeOf(Place.OneOf(chars)))
      Ends(place, place, mayBeEmpty = false)
    case Shape.Then(first, second) =>
      val (before, after) = (laidOut(first), laidOut(second))
      follow(before.last, after.first)
      Ends(
        if before.mayBeEmpty then before.first ++ after.first else before.first,
        if after.mayBeEmpty then before.last ++ after.last else after.last,
        before.mayBeEmpty && after.mayBeEmpty
      )
    case Shape.Or(one, other) =>
      val (left, right) = (laidOut(one), laidOut(other))
      Ends(
        left.first ++ right.first,
        left.last ++ right.last,
        left.mayBeEmpty || right.mayBeEmpty
      )
    case Shape.Many(repeated) =>
      val ends = laidOut(repeated)
      follow(ends.last, ends.first)
      ends.copy(mayBeEmpty = true)

  /** The characters that the shapes tell apart, each kind with one of its characters. */
  private val (kindOf: Map[Char, Int], examples: Vector[Char]) =
    val sets = places.collect { case Place.OneOf(chars) => chars }.distinct.toVector
    val kinds = sets.flatten.distinct.groupBy(char => sets.map(_.contains(char))).values.toVector
    val numbered = kinds.zipWithIndex.flatMap((chars, kind) => chars.map(_ -> kind)).toMap
    (numbered, kinds.map(_.head))

  /** For each state the next one for each kind of character, and the shape that ends there. */
  private val (next: Vector[Array[Int]], ending: Vector[Int]) =
    val numbers = mutable.LinkedHashMap(start -> 0)
    val waiting = mutable.Queue(start)
    val table = Vector.newBuilder[Array[Int]]
    while waiting.nonEmpty do
      val state = waiting.dequeue()
      table += examples
        .map: char =>
          val reached = state.filter(place => places(place).takes(char))
          val after = reached.foldLeft(BitSet.empty)((all, place) => all ++ following(place))
          if after.isEmpty then NoState
          else
            numbers.getOrElseUpdate(
              after, {
                waiting.enqueue(after)
                numbers.size
              }
            )
        .toArray
    val ends = numbers.keysIterator.map: state =>
      state.iterator
        .map(places)
        .collect { case Place.EndOf(shape) => shape }
        .minOption
        .getOrElse(NoState)
    (table.result(), ends.toVector)

  /** The shape that takes most of `text` from `from` on, if any does. */
  def at(text: String, from: Int): Option[Found] =
    @tailrec
    def go(place: Int, state: Int, best: Option[Found]): Option[Found] =
      val found = if ending(state) == NoState then best else Some(Found(ending(state), place))
      val char = if place < text.length then text.charAt(place) else Shape.End
      val after =
        if place > text.length then NoState else kindOf.get(char).fold(NoState)(next(state)(_))
      if after == NoState then found else go(place + 1, after, found)
    go(from, 0, None)

private[expand] object LongestMatch:

  /** No state, or no shape that ends in one. */
  private val NoState = -1

  /** A place in the shapes: that of one character, or the end of the shape with a number. */
  private enum Place:
    case OneOf(chars: Set[Char])
    case EndOf(shape: Int)

    def takes(char: Char): Boolean = this match
      case OneOf(chars) => chars.contains(char)
      case EndOf(_)     => false

  /** The shape with the number `shape` takes the text up to `end`, which is one more than its
    * length when the shape takes the end of the text too.
    */
  final case class Found(shape: Int, end: Int)

  /** Where a shape may begin and end. */
  private final case class Ends(first: BitSet, last: BitSet, mayBeEmpty: Boolean)
