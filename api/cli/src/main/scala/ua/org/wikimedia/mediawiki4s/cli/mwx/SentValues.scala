package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Arrays

import scala.annotation.tailrec
import scala.util.hashing.MurmurHash3

/** The values a step of a chain has sent, each tuple of a unit's values once, kept compact: a value
  * alone in canonical decimal form (an id) in one array of longs used as a hash table, any other
  * tuple encoded (each value's UTF-8 length, then its bytes) in a buffer of chunks, with a table of
  * where each entry starts. A tuple counts as sent only when the whole of it matches, never by its
  * hash alone. Mutable, for one thread.
  */
private[mediawiki4s] final class SentValues:

  private val ids = SentValues.Ids()
  private val texts = SentValues.Texts()

  /** Adds `values`: true the first time this tuple is added, false after. */
  def add(values: Vector[String]): Boolean = values match
    case Vector(one) if SentValues.canonical(one) => ids.add(one.toLong)
    case _                                        => texts.add(SentValues.encoded(values))

  /** How many tuples were added. */
  def size: Int = ids.size + texts.size

private[mediawiki4s] object SentValues:

  def apply(): SentValues = new SentValues

  /** The digits of an id: `0`, or at most this many without a leading zero, which a long holds. */
  private val MaxDigits = 18

  /** A table is doubled when more of it than this is full. */
  private val LoadNumerator = 3
  private val LoadDenominator = 4

  private val FirstSize = 1024

  /** A table, or the first chunk, grows by this factor. */
  private val Growth = 2

  /** No chunk of the buffer is larger, unless one entry is. */
  private val ChunkSize = 64 * 1024 * 1024

  /** The bits of a varint's byte that carry the number, and the bit that says another follows. */
  private val VarintBits = 7
  private val VarintMask = 0x7f
  private val VarintMore = 0x80

  /** An empty slot: no id is negative, no entry starts there. */
  private val Empty = -1L

  /** The bits of an entry's place that give its offset in its chunk. */
  private val OffsetBits = 32

  private def canonical(text: String): Boolean =
    text.nonEmpty && text.length <= MaxDigits && text.forall(c => c >= '0' && c <= '9') &&
      (text.length == 1 || text.head != '0')

  private def encoded(values: Vector[String]): Array[Byte] =
    val out = ByteArrayOutputStream()
    values.foreach { value =>
      val bytes = value.getBytes(StandardCharsets.UTF_8)
      varint(out, bytes.length)
      out.write(bytes)
    }
    out.toByteArray

  @tailrec
  private def varint(out: ByteArrayOutputStream, n: Int): Unit =
    if n <= VarintMask then out.write(n)
    else
      out.write((n & VarintMask) | VarintMore)
      varint(out, n >>> VarintBits)

  /** A long's slot in a table of `mask + 1` slots: the finalizer of MurmurHash3's 64-bit form. */
  private def slotOf(id: Long, mask: Int): Int =
    val mixed = MurmurHash3.finalizeHash(MurmurHash3.mix(id.toInt, (id >>> OffsetBits).toInt), 0)
    mixed & mask

  private def full(size: Int, slots: Int): Boolean =
    size * LoadDenominator > slots * LoadNumerator

  /** The ids, open-addressed with linear probing. */
  private final class Ids:
    private var table = Array.fill(FirstSize)(Empty) // scalafix:ok DisableSyntax.var
    private var count = 0 // scalafix:ok DisableSyntax.var

    def size: Int = count

    def add(id: Long): Boolean =
      val at = find(table, id)
      if table(at) == id then false
      else
        table(at) = id
        count += 1
        if full(count, table.length) then grow()
        true

    private def find(in: Array[Long], id: Long): Int =
      val mask = in.length - 1
      @tailrec
      def probe(at: Int): Int =
        if in(at) == Empty || in(at) == id then at else probe((at + 1) & mask)
      probe(slotOf(id, mask))

    private def grow(): Unit =
      val bigger = Array.fill(table.length * Growth)(Empty)
      table.foreach(id => if id != Empty then bigger(find(bigger, id)) = id)
      table = bigger

  /** The other tuples: their encoded bytes in chunks, and a table of where each starts, its length
    * and its hash.
    */
  private final class Texts:
    private var chunks = Vector(new Array[Byte](0)) // scalafix:ok DisableSyntax.var
    private var used = 0 // scalafix:ok DisableSyntax.var
    private var places = Array.fill(FirstSize)(Empty) // scalafix:ok DisableSyntax.var
    private var lengths = new Array[Int](FirstSize) // scalafix:ok DisableSyntax.var
    private var hashes = new Array[Int](FirstSize) // scalafix:ok DisableSyntax.var
    private var count = 0 // scalafix:ok DisableSyntax.var

    def size: Int = count

    def add(entry: Array[Byte]): Boolean =
      val hash = MurmurHash3.bytesHash(entry)
      val at = find(hash, entry)
      if places(at) != Empty then false
      else
        places(at) = store(entry)
        lengths(at) = entry.length
        hashes(at) = hash
        count += 1
        if full(count, places.length) then grow()
        true

    private def find(hash: Int, entry: Array[Byte]): Int =
      val mask = places.length - 1
      @tailrec
      def probe(at: Int): Int =
        if places(at) == Empty then at
        else if hashes(at) == hash && lengths(at) == entry.length && same(places(at), entry) then at
        else probe((at + 1) & mask)
      probe(hash & mask)

    private def same(place: Long, entry: Array[Byte]): Boolean =
      val chunk = chunks((place >>> OffsetBits).toInt)
      val offset = place.toInt
      Arrays.equals(chunk, offset, offset + entry.length, entry, 0, entry.length)

    /** Appends `entry` to the last chunk, or to a new one where it does not fit, and gives its
      * place: the chunk's index, then its offset.
      */
    private def store(entry: Array[Byte]): Long =
      val last = chunks.last
      if used + entry.length > last.length then
        if last.length < ChunkSize && used + entry.length <= ChunkSize then
          val grown = Arrays.copyOf(last, math.min(ChunkSize, (used + entry.length) * Growth))
          chunks = chunks.updated(chunks.size - 1, grown)
        else
          chunks = chunks :+ new Array[Byte](math.max(ChunkSize, entry.length))
          used = 0
      val chunk = chunks.last
      System.arraycopy(entry, 0, chunk, used, entry.length)
      val place = (chunks.size - 1).toLong << OffsetBits | used.toLong
      used += entry.length
      place

    private def grow(): Unit =
      val size = places.length * Growth
      val mask = size - 1
      val newPlaces = Array.fill(size)(Empty)
      val newLengths = new Array[Int](size)
      val newHashes = new Array[Int](size)
      places.indices.foreach { at =>
        if places(at) != Empty then
          @tailrec
          def free(slot: Int): Int =
            if newPlaces(slot) == Empty then slot else free((slot + 1) & mask)
          val slot = free(hashes(at) & mask)
          newPlaces(slot) = places(at)
          newLengths(slot) = lengths(at)
          newHashes(slot) = hashes(at)
      }
      places = newPlaces
      lengths = newLengths
      hashes = newHashes
