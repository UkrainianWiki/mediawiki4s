package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.lang.Long as JavaLong

import scala.annotation.tailrec

/** Work on the bits of whole arrays, 64 to a `Long`, without an object for each word: the sets of
  * links are joined and counted by the thousand.
  */
private[topics] object Bits:

  /** The bits of one word. */
  val Word: Int = JavaLong.SIZE

  /** How many words hold `count` bits. */
  def words(count: Int): Int = (count + Word - 1) / Word

  /** How many bits are set. */
  def count(words: Array[Long]): Int =
    @tailrec def from(at: Int, sum: Int): Int =
      if at == words.length then sum else from(at + 1, sum + JavaLong.bitCount(words(at)))
    from(0, 0)

  /** The words that `join` makes of those of two arrays of one length. */
  inline def joined(one: Array[Long], other: Array[Long])(
      inline join: (Long, Long) => Long
  ): Array[Long] =
    val found = new Array[Long](one.length)
    @tailrec def from(at: Int): Unit =
      if at < found.length then
        found(at) = join(one(at), other(at))
        from(at + 1)
    from(0)
    found
