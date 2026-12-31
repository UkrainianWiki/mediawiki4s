package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.lang.Long as JLong

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.require

/** [[KeyedCodes]] that stay on the disk: `size` keys from the place `from` of `file` on, sorted,
  * and after them as many codes of entities.
  */
private[wikidata] final class HashedCodes(file: MappedFile, from: Long, val size: Int):

  private val codesFrom = from + size.toLong * JLong.BYTES

  /** The entities that have this key; what is found must be compared with the name itself. */
  def get(hash: Long): Iterator[Int] =
    Iterator.from(first(hash)).takeWhile(at => at < size && key(at) == hash).map(code)

  /** Every entity, in no order that means something. */
  def all: Iterator[Int] = Iterator.range(0, size).map(code)

  private def key(at: Int): Long = file.long(from + at.toLong * JLong.BYTES)

  private def code(at: Int): Int =
    val code = file.int(codesFrom + at.toLong * Integer.BYTES)
    require(EntityCode.isOne(code))
    code

  /** The first place of a key that is not less than `hash`. */
  private def first(hash: Long): Int =
    @tailrec
    def go(low: Int, high: Int): Int =
      if low >= high then low
      else
        val middle = (low + high) >>> 1
        if key(middle) < hash then go(middle + 1, high) else go(low, middle)
    go(0, size)
