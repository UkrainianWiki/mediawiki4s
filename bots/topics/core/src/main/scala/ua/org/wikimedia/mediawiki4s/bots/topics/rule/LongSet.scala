package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.util.Arrays
import java.util.function.LongPredicate

import scala.annotation.tailrec

/** A growing set of numbers held as plain `long`s, for the million classes below one, which also
  * keeps the order in which they were added.
  */
private[topics] final class LongSet:

  // The numbers as they came, and a table that finds one by its hash: its place plus 1, or 0. The
  // table's length is a power of 2, and at most half of it is filled.
  // scalafix:off DisableSyntax.var
  private var added = new Array[Long](LongSet.Smallest)
  private var table = new Array[Int](LongSet.Smallest * LongSet.Twice)
  private var count = 0
  // scalafix:on

  def size: Int = count

  /** The number added after `at` others. */
  def apply(at: Int): Long = added(at)

  def contains(number: Long): Boolean = table(slot(number)) != 0

  /** After how many others `number` was added, `None` when it is not there. */
  def place(number: Long): Option[Int] = Some(table(slot(number)) - 1).filter(_ >= 0)

  /** Adds `number`, and whether it was not there before. */
  def add(number: Long): Boolean =
    val free = slot(number)
    val isNew = table(free) == 0
    if isNew then
      if count == added.length then
        grow()
        table(slot(number)) = count + 1
      else table(free) = count + 1
      added(count) = number
      count += 1
    isNew

  /** Whether `use` accepts one of the numbers; it is asked until it does. */
  def exists(use: LongPredicate): Boolean =
    @tailrec def from(at: Int): Boolean = at < count && (use.test(added(at)) || from(at + 1))
    from(0)

  /** The place in the table of `number`, or the free one where it belongs. */
  private def slot(number: Long): Int =
    val last = table.length - 1
    @tailrec def from(at: Int): Int =
      val place = table(at)
      if place == 0 || added(place - 1) == number then at else from((at + 1) & last)
    val mixed = number * LongSet.Mixer
    from((mixed >>> LongSet.UpperHalf).toInt & last)

  private def grow(): Unit =
    added = Arrays.copyOf(added, added.length * LongSet.Twice)
    table = new Array[Int](added.length * LongSet.Twice)
    (0 until count).foreach(at => table(slot(added(at))) = at + 1)

private[topics] object LongSet:

  /** How many numbers a new set has room for: most walks up the classes are short. */
  private val Smallest = 16

  /** How much a full set grows, and how much longer than it the table is. */
  private val Twice = 2

  /** 2 to the 64th divided by the golden ratio, which spreads numbers that are near each other. */
  private val Mixer = 0x9e3779b97f4a7c15L
  private val UpperHalf = 32
