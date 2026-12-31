package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.lang.Long as JLong
import java.lang.invoke.MethodHandles
import java.nio.ByteOrder

import scala.annotation.tailrec

/** Finds the ends of lines eight bytes at a time: whole dumps and blocks are passed over by it. */
private[wikidata] object Lines:

  private val Words =
    MethodHandles.byteArrayViewVarHandle(classOf[Array[Long]], ByteOrder.LITTLE_ENDIAN)

  /** A line end in each of the eight bytes. */
  private val LineEnds = 0x0a0a0a0a0a0a0a0aL
  private val Ones = 0x0101010101010101L
  private val HighBits = 0x8080808080808080L

  /** Where the first line end from `from` on is, `until` when there is none before it. */
  @tailrec
  def endOf(text: Array[Byte], from: Int, until: Int): Int =
    if from + JLong.BYTES > until then endByByte(text, from, until)
    else
      val others = (Words.get(text, from): Long) ^ LineEnds
      // The lowest high bit is of the first byte that is zero, so of the first line end
      val found = (others - Ones) & ~others & HighBits
      if found == 0 then endOf(text, from + JLong.BYTES, until)
      else from + JLong.numberOfTrailingZeros(found) / JLong.BYTES

  /** Where the line begins in which `at` is, its end counted to it, not before `from`. */
  @tailrec
  def startOf(text: Array[Byte], at: Int, from: Int): Int =
    if at <= from then from
    else if text(at - 1) == LinePieces.LineEnd then at
    else startOf(text, at - 1, from)

  @tailrec
  private def endByByte(text: Array[Byte], from: Int, until: Int): Int =
    if from >= until then until
    else if text(from) == LinePieces.LineEnd then from
    else endByByte(text, from + 1, until)
