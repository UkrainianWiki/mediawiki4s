package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.lang.Long as JLong
import java.util.concurrent.atomic.{AtomicLongArray, AtomicReferenceArray}

import scala.annotation.tailrec
import scala.collection.mutable.ArrayBuilder

import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.require
import ua.org.wikimedia.mediawiki4s.dumps.{BulkInput, BulkOutput}
import ua.org.wikimedia.mediawiki4s.id.EntityId

/** An entity's id as a number, in which lists of millions are kept: that of an item, and of a
  * property the one below zero. It is never 0.
  */
private[wikidata] object EntityCode:

  def of(id: EntityId): Int =
    val number = id.value.drop(1).toInt
    if id.isProperty then -number else number

  /** The id of `code`, which must be of one. */
  def id(code: Int): EntityId =
    val text = if code < 0 then s"P${-code.toLong}" else s"Q$code"
    EntityId.parse(text).getOrElse(throw IllegalArgumentException(s"no code of an entity: $code"))

  /** Whether `code` is one of an entity. */
  def isOne(code: Int): Boolean = code != 0 && code != Int.MinValue

/** The highest number of an item and of a property, 0 where there is none. Numbers are given one
  * after another, so whatever is above them may have been made later.
  */
private[wikidata] final case class LastNumbers(item: Int, property: Int):

  /** Whether the number of `code` was given by then. */
  def reach(code: Int): Boolean = if code < 0 then -code <= property else code <= item

  def max(other: LastNumbers): LastNumbers =
    LastNumbers(item.max(other.item), property.max(other.property))

  def isNone: Boolean = item == 0 && property == 0

private[wikidata] object LastNumbers:
  val None: LastNumbers = LastNumbers(0, 0)

/** A set of entities by their numbers, a bit for each, which many threads may fill and ask. */
private[wikidata] final class EntityNumbers:

  import EntityNumbers.*

  private val items = Bits()
  private val properties = Bits()

  /** Whether it was not there yet. */
  def add(id: EntityId): Boolean = add(EntityCode.of(id))

  def add(code: Int): Boolean = bits(code).add(math.abs(code))

  def contains(code: Int): Boolean = bits(code).contains(math.abs(code))

  def write(out: BulkOutput): Unit =
    items.write(out)
    properties.write(out)

  def last: LastNumbers = LastNumbers(items.last, properties.last)

  /** How many pages there are of [[EntityNumbers.PageLength]] numbers of which it has any. */
  def pages: Int = items.count + properties.count

  /** The codes that `other` has not, sorted. */
  def without(other: EntityNumbers): Array[Int] =
    properties.without(other.properties).map(-_).reverse ++ items.without(other.items)

  private def bits(code: Int): Bits = if code < 0 then properties else items

private[wikidata] object EntityNumbers:

  def read(in: BulkInput): EntityNumbers =
    val numbers = EntityNumbers()
    numbers.items.read(in)
    numbers.properties.read(in)
    numbers

  /** Pages are made as they are needed: the numbers of properties are few. */
  private val PageBits = 16
  val PageLength: Int = 1 << PageBits
  private val WordBits = 6
  private val WordsInPage = 1 << (PageBits - WordBits)
  private val PageCount = 1 << (Integer.SIZE - 1 - PageBits)

  /** Numbers from 0 to `Int.MaxValue`. */
  private final class Bits:

    private val pages = AtomicReferenceArray[AtomicLongArray](PageCount)

    private def page(number: Int): Option[AtomicLongArray] = Option(pages.get(number))

    private def word(number: Int): Int = (number >>> WordBits) & (WordsInPage - 1)

    private def bit(number: Int): Long = 1L << number

    def add(number: Int): Boolean =
      val at = number >>> PageBits
      val words = page(at).getOrElse(made(at))
      (words.getAndAccumulate(word(number), bit(number), _ | _) & bit(number)) == 0

    def contains(number: Int): Boolean =
      page(number >>> PageBits).exists(words => (words.get(word(number)) & bit(number)) != 0)

    def without(other: Bits): Array[Int] =
      val found = ArrayBuilder.ofInt()
      for
        at <- 0 until PageCount
        words <- page(at)
        number <- 0 until WordsInPage
      do
        val others = other.page(at).fold(0L)(_.get(number))

        @tailrec
        def add(left: Long): Unit =
          if left != 0 then
            found += (at << PageBits) | (number << WordBits) | JLong.numberOfTrailingZeros(left)
            add(left & (left - 1))
        add(words.get(number) & ~others)
      found.result()

    def count: Int = (0 until PageCount).count(page(_).isDefined)

    /** The highest number, 0 when there is none. */
    def last: Int =
      val numbers =
        for
          at <- (0 until PageCount).reverseIterator
          words <- page(at).iterator
          number <- (0 until WordsInPage).reverseIterator
          bits = words.get(number)
          if bits != 0
        yield
          val highest = JLong.SIZE - 1 - JLong.numberOfLeadingZeros(bits)
          (at << PageBits) | (number << WordBits) | highest
      numbers.nextOption().getOrElse(0)

    /** The page `at`, this thread's or another's. */
    private def made(at: Int): AtomicLongArray =
      val mine = AtomicLongArray(WordsInPage)
      Option(pages.compareAndExchange(at, Option.empty[AtomicLongArray].orNull, mine))
        .getOrElse(mine)

    /** How many pages there are, and each with its number. */
    def write(out: BulkOutput): Unit =
      val there = (0 until PageCount).filter(page(_).isDefined)
      out.int(there.size)
      for
        at <- there
        words <- page(at)
      do
        out.int(at)
        out.longs(Array.tabulate(WordsInPage)(words.get(_)))

    def read(in: BulkInput): Unit =
      for _ <- 0 until in.int() do
        val at = in.int()
        require(at >= 0 && at < PageCount)
        pages.set(at, AtomicLongArray(in.longs(WordsInPage)))
