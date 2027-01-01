package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.require
import ua.org.wikimedia.mediawiki4s.dumps.BulkOutput

/** An item and a value of it, each a number that is not below 0, as one number. So they are sorted
  * by the item and then by the value.
  */
private[wikidata] object ItemPairs:

  def of(item: Int, value: Int): Long = (item.toLong << Integer.SIZE) | value

  def item(pair: Long): Int = (pair >>> Integer.SIZE).toInt

  def value(pair: Long): Int = pair.toInt

/** Writes sorted pairs, each more than the one before, in blocks ([[SizedFrames]]). In one stand
  * how much more each item is than the one before, the first than 0, and after them the values. One
  * thread uses it.
  */
private[wikidata] final class PairWriter(out: BulkOutput, level: Int):

  import PairBlocks.*

  private val pairs = new Array[Long](Together)

  // scalafix:off DisableSyntax.var
  private var held = 0
  private var written = 0L
  // scalafix:on DisableSyntax.var

  /** How many bytes are written; those that wait are not among them. */
  def length: Long = written

  def add(pair: Long): Unit =
    pairs(held) = pair
    held += 1
    if held == Together then end()

  /** Writes what waits. */
  def end(): Unit =
    if held > 0 then
      val text = ByteBuffer.allocate(held * LongestPair)
      (0 until held).foldLeft(0): (before, at) =>
        val item = ItemPairs.item(pairs(at))
        SevenBits.put(text, item - before)
        item
      : Unit
      for at <- 0 until held do text.putInt(ItemPairs.value(pairs(at)))
      written += SizedFrames.write(out, text, held, level)
      held = 0

/** Reads `count` pairs that a [[PairWriter]] wrote at the place `from` of `file`, block by block,
  * as [[SizedFrames]] does. One thread uses it.
  */
private[wikidata] final class PairReader(
    file: Path,
    open: RandomAccessFile,
    from: Long,
    count: Long
):

  import PairBlocks.*

  private val frames = SizedFrames(file, open, from, Together, LongestPair)

  // scalafix:off DisableSyntax.var
  private var left = count
  private var last = -1L
  // scalafix:on DisableSyntax.var

  /** The place after the last block that was read. */
  def end: Long = frames.end

  /** The next pairs, none at the end. An interrupt ends it. */
  def next(): Array[Long] = if left == 0 then Array.emptyLongArray else frames.next(pairsIn)

  private def pairsIn(text: ByteBuffer, size: Int): Array[Long] =
    val pairs = new Array[Long](size)
    val values = text.capacity - size * Integer.BYTES
    require(values > 0 && size <= left)
    (0 until size).foldLeft(0L): (before, at) =>
      val item = before + SevenBits.get(text)
      require(item <= Int.MaxValue)
      val value = text.getInt(values + at * Integer.BYTES)
      pairs(at) = ItemPairs.of(item.toInt, value)
      require(value >= 0 && pairs(at) > last)
      last = pairs(at)
      item
    : Unit
    require(text.position == values)
    text.position(text.limit): Unit
    left -= size
    pairs

private object PairBlocks:

  /** How many pairs a block has, but for the last one. */
  val Together: Int = 1 << 16

  /** The most bytes of a pair: the item, and the value. */
  val LongestPair: Int = SevenBits.LongestInt + Integer.BYTES
