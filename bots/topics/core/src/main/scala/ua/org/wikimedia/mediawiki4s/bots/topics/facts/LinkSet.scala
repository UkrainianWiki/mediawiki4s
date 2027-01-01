package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.lang.Long as JavaLong
import java.util.Arrays

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.dumps.categories.LinkId

/** Some of the links of one graph, a bit for each link. Nothing changes it: `&`, `|` and `-` give
  * new sets. Two sets are equal when they are of as many links and hold the same ones.
  *
  * @param links
  *   how many links the graph has
  * @param words
  *   the bits, 64 links to a `Long`, the lowest bit being the first link; those past the last link
  *   are 0
  */
final class LinkSet private (val links: Int, words: Array[Long]):

  /** How many links it holds. */
  val size: Int = Bits.count(words)

  /** Whether it holds `link`, one of its graph's. */
  def contains(link: LinkId): Boolean =
    (words(LinkSet.word(link.value)) & LinkSet.bit(link.value)) != 0

  /** The links in both. */
  def &(other: LinkSet): LinkSet = LinkSet(links, Bits.joined(words, wordsOf(other))(_ & _))

  /** The links in either. */
  def |(other: LinkSet): LinkSet = LinkSet(links, Bits.joined(words, wordsOf(other))(_ | _))

  /** The links that `other` does not hold. */
  def -(other: LinkSet): LinkSet = LinkSet(links, Bits.joined(words, wordsOf(other))(_ & ~_))

  /** Gives `use` each link, in the order of their numbers. */
  inline def foreach(inline use: LinkId => Unit): Unit =
    @tailrec def bits(at: Int, left: Long): Unit =
      if left != 0 then
        use(LinkId(at * LinkSet.WordLinks + JavaLong.numberOfTrailingZeros(left)))
        bits(at, left & (left - 1))
    (0 until LinkSet.words(links)).foreach(at => bits(at, this.bits(at)))

  /** Whether `holds` of one of them; none is asked after it. */
  def exists(holds: LinkId => Boolean): Boolean =
    @tailrec def bits(at: Int, left: Long): Boolean =
      left != 0 && {
        holds(LinkId(at * LinkSet.WordLinks + JavaLong.numberOfTrailingZeros(left))) ||
        bits(at, left & (left - 1))
      }
    words.indices.exists(at => bits(at, words(at)))

  /** The links that one of the two holds and the other does not. */
  def apart(other: LinkSet): LinkSet = LinkSet(links, Bits.joined(words, wordsOf(other))(_ ^ _))

  /** The links, in the order of their numbers. */
  def toVector: Vector[LinkId] =
    val found = Vector.newBuilder[LinkId]
    foreach(found += _)
    found.result()

  /** The words of `other`, a set of the same graph. */
  private def wordsOf(other: LinkSet): Array[Long] =
    require(links == other.links, "the sets are of two graphs")
    other.held

  /** Its words, which nobody changes. */
  private def held: Array[Long] = words

  /** The `at`th word of its bits. */
  private[topics] def bits(at: Int): Long = words(at)

  override def equals(other: Any): Boolean = other match
    case that: LinkSet => links == that.links && Arrays.equals(words, that.held)
    case _             => false

  override def hashCode: Int = Arrays.hashCode(words)

  override def toString: String = s"LinkSet(${size.toString} of ${links.toString})"

object LinkSet:

  /** The links of one word of bits. */
  private[topics] val WordLinks = Bits.Word

  /** The set without a link, of a graph that has `links` of them. */
  def empty(links: Int): LinkSet = LinkSet(links, new Array[Long](words(links)))

  /** The set of every link of a graph that has `links` of them. */
  def all(links: Int): LinkSet = LinkSet(links, Bits.all(links))

  /** The set of `held`, of a graph that has `links` links. */
  def of(links: Int, held: Iterable[LinkId]): LinkSet =
    val bits = new Array[Long](words(links))
    held.foreach { link =>
      require(link.value >= 0 && link.value < links, "the link is not of the graph")
      bits(word(link.value)) |= bit(link.value)
    }
    LinkSet(links, bits)

  /** The set whose bits are `words`, which it keeps: whoever made them changes them no more. */
  private[topics] def ofWords(links: Int, words: Array[Long]): LinkSet = LinkSet(links, words)

  /** How many words hold the bits of `links` links. */
  private[topics] def words(links: Int): Int = Bits.words(links)

  private def word(link: Int): Int = link / WordLinks

  // A shift takes the lowest six bits of its distance.
  private def bit(link: Int): Long = 1L << link
