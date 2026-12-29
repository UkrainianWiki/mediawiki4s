package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

import scala.collection.mutable
import scala.jdk.CollectionConverters.*

/** The names met so far, each with a number, so that a page keeps a few bytes for all of its names.
  * Several threads may ask it at once.
  */
final class NameNumbers:

  private val numbers = ConcurrentHashMap[UsedName, Int]()
  private val next = AtomicInteger()

  def of(names: Set[UsedName]): mutable.BitSet =
    mutable.BitSet.empty ++=
      names.iterator.map(name => numbers.computeIfAbsent(name, _ => next.getAndIncrement()))

  /** Each name with its number. */
  def all: Vector[(UsedName, Int)] = numbers.asScala.toVector

/** In how many sets each number was. */
final class NameTally:

  private val counts = new Array[Long](NameTally.MostNames)

  def add(names: mutable.BitSet): Unit = names.foreach(number => counts(number) += 1)

  def join(other: NameTally): Unit =
    counts.indices.foreach(number => counts(number) += other.counts(number))

  def of(number: Int): Long = counts(number)

object NameTally:

  /** More than any wiki has: all of ours together have some 230 names, and Lua few libraries. */
  private val MostNames = 2048
