package ua.org.wikimedia.mediawiki4s.wikitext.html

/** What tells one text from another without holding it: its length and a hash. That of two texts
  * together comes from theirs alone, so a long text that stands in many places is read once.
  *
  * @param power
  *   by how much the hash of a text before this one is multiplied
  */
final private[html] case class TextPrint(length: Long, hash: Long, power: Long):

  def ++(other: TextPrint): TextPrint =
    TextPrint(
      length + other.length,
      TextPrint.rest(TextPrint.times(hash, other.power) + other.hash),
      TextPrint.times(power, other.power)
    )

private[html] object TextPrint:

  val Empty: TextPrint = TextPrint(0, 0, 1)

  private val Bits = 61
  private val WordBits = 64

  /** A prime number. */
  private val Prime = (1L << Bits) - 1
  private val Base = 0x5bd1e9955bd1e99L

  def of(text: String): TextPrint =
    text.foldLeft(Empty): (before, char) =>
      TextPrint(before.length + 1, rest(times(before.hash, Base) + char), times(before.power, Base))

  /** `a * b` modulo [[Prime]], for numbers below it. */
  private def times(a: Long, b: Long): Long =
    val low = a * b
    val high = (Math.multiplyHigh(a, b) << (WordBits - Bits)) | (low >>> Bits)
    rest((low & Prime) + high)

  private def rest(number: Long): Long = if number >= Prime then number - Prime else number
