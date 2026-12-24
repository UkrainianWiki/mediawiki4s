package ua.org.wikimedia.mediawiki4s.dumps.categories

import java.lang.Long as JLong
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.StandardOpenOption.{READ, WRITE}
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.time.temporal.ChronoField

import scala.annotation.tailrec
import scala.util.Using
import scala.util.control.NoStackTrace

/** The file a [[CategoryGraph]] is kept in, every number big-endian:
  *
  * {{{
  * Int      the format's version
  * text     the wiki: Int length, its UTF-8 bytes
  * Long     the run's day, as the days since 1970-01-01
  * pages    the categories: Int n; Long ids[n]; Long items[n] (0 for none);
  *          Int offsets[n + 1]; the titles' UTF-8 bytes end to end
  * pages    the articles, the same
  * lists    the subcategories of each category: Int offsets[n + 1]; Int targets[offsets[n]]
  * lists    the links to each category, the same
  * lists    the articles of each category, the same
  * Long     the end mark
  * }}}
  *
  * Arrays are written and read in bulk. Nothing the file says is trusted: a length is checked
  * against what is left of the file before anything is made for it, and every number that leads
  * into an array against that array.
  */
private[dumps] object CategoryGraphFile:

  /** Raised when the layout changes, or what a graph holds. */
  private val Version = 1

  /** `mw4sCGph` in ASCII. */
  private val EndMark = 0x6d77347343477068L

  private val BufferSize = 1 << 20

  private val PartialPrefix = ".mediawiki4s-"
  private val PartialSuffix = ".part"

  /** The file does not hold a graph of this format. */
  private final class NotAGraph extends RuntimeException with NoStackTrace

  def save(graph: CategoryGraph, file: Path): Unit =
    val folder = file.toAbsolutePath.getParent
    Files.createDirectories(folder): Unit
    val partial = Files.createTempFile(folder, PartialPrefix, PartialSuffix)
    try
      Using.resource(FileChannel.open(partial, WRITE))(written(graph.data, _))
      Files.move(partial, file, ATOMIC_MOVE, REPLACE_EXISTING): Unit
    finally Files.deleteIfExists(partial): Unit

  def load(file: Path): Option[CategoryGraph] =
    Using.resource(FileChannel.open(file, READ)) { channel =>
      try Some(CategoryGraph.of(read(Input(channel))))
      catch case _: NotAGraph => None
    }

  private def written(data: CategoryGraph.Data, channel: FileChannel): Unit =
    val out = Output(channel)
    out.int(Version)
    val wiki = data.wiki.getBytes(UTF_8)
    out.int(wiki.length)
    out.bytes(wiki)
    out.long(data.date.toEpochDay)
    pages(out, data.categories)
    pages(out, data.articles)
    Vector(data.children, data.incoming, data.members).foreach { lists =>
      out.ints(lists.offsets)
      out.ints(lists.targets)
    }
    out.long(EndMark)
    out.flush()

  private def pages(out: Output, pages: CategoryGraph.Pages): Unit =
    out.int(pages.size)
    out.longs(pages.ids)
    out.longs(pages.items)
    val titles = pages.titles.map(_.getBytes(UTF_8))
    out.ints(titles.scanLeft(0)((end, title) => Math.addExact(end, title.length)))
    titles.foreach(out.bytes)

  private def read(in: Input): CategoryGraph.Data =
    require(in.int() == Version)
    val wiki = String(in.bytes(in.int()), UTF_8)
    val day = in.long()
    require(ChronoField.EPOCH_DAY.range.isValidValue(day))
    val categories = pages(in)
    val articles = pages(in)
    val children = lists(in, categories.size, categories.size)
    val incoming = lists(in, categories.size, children.targets.length)
    require(incoming.targets.length == children.targets.length)
    val members = lists(in, categories.size, articles.size)
    require(in.long() == EndMark && in.atEnd)
    CategoryGraph.Data(
      wiki,
      LocalDate.ofEpochDay(day),
      categories,
      articles,
      children,
      incoming,
      members
    )

  private def pages(in: Input): CategoryGraph.Pages =
    val size = in.int()
    val ids = in.longs(size)
    val items = in.longs(size)
    val offsets = ascending(in.ints(size + 1L))
    val text = in.bytes(offsets(size))
    val titles = Array.tabulate(size) { number =>
      String(text, offsets(number), offsets(number + 1) - offsets(number), UTF_8)
    }
    CategoryGraph.Pages(ids, titles, items)

  /** The lists of `sources` sources, whose targets are numbers below `targets`. */
  private def lists(in: Input, sources: Int, targets: Int): CategoryGraph.Adjacency =
    val offsets = ascending(in.ints(sources + 1L))
    val numbers = in.ints(offsets(sources))
    require(numbers.forall(number => number >= 0 && number < targets))
    CategoryGraph.Adjacency(offsets, numbers)

  /** `offsets`, which must start at 0 and never go down. */
  private def ascending(offsets: Array[Int]): Array[Int] =
    require(offsets(0) == 0)
    require((1 until offsets.length).forall(at => offsets(at - 1) <= offsets(at)))
    offsets

  private def require(holds: Boolean): Unit = if !holds then throw NotAGraph()

  /** Writes to `channel` through a buffer, which [[flush]] empties at the end. */
  private final class Output(channel: FileChannel):
    private val buffer = ByteBuffer.allocateDirect(BufferSize)

    def int(value: Int): Unit =
      space(Integer.BYTES)
      buffer.putInt(value): Unit

    def long(value: Long): Unit =
      space(JLong.BYTES)
      buffer.putLong(value): Unit

    def ints(values: Array[Int]): Unit =
      inParts(values.length, Integer.BYTES) { (from, count) =>
        buffer.asIntBuffer().put(values, from, count): Unit
      }

    def longs(values: Array[Long]): Unit =
      inParts(values.length, JLong.BYTES) { (from, count) =>
        buffer.asLongBuffer().put(values, from, count): Unit
      }

    def bytes(values: Array[Byte]): Unit =
      inParts(values.length, 1) { (from, count) =>
        buffer.duplicate().put(values, from, count): Unit
      }

    def flush(): Unit =
      buffer.flip()
      while buffer.hasRemaining do channel.write(buffer): Unit
      buffer.clear(): Unit

    private def space(width: Int): Unit = if buffer.remaining < width then flush()

    /** Gives `put` the parts of an array of `length` values of `width` bytes that fit the buffer,
      * to write at the buffer's position, which is then moved past them.
      */
    private def inParts(length: Int, width: Int)(put: (Int, Int) => Unit): Unit =
      @tailrec
      def from(at: Int): Unit =
        if at < length then
          space(width)
          val count = math.min(buffer.remaining / width, length - at)
          put(at, count)
          buffer.position(buffer.position + count * width): Unit
          from(at + count)
      from(0)

  /** Reads `channel` through a buffer, never past the file's size: what would is [[NotAGraph]]. */
  private final class Input(channel: FileChannel):
    private val buffer = ByteBuffer.allocateDirect(BufferSize).limit(0)

    // The bytes of the file not yet taken.
    private var left = channel.size() // scalafix:ok DisableSyntax.var

    def atEnd: Boolean = left == 0

    def int(): Int =
      fill(Integer.BYTES)
      left -= Integer.BYTES
      buffer.getInt()

    def long(): Long =
      fill(JLong.BYTES)
      left -= JLong.BYTES
      buffer.getLong()

    def ints(length: Long): Array[Int] =
      val values = new Array[Int](fitting(length, Integer.BYTES))
      inParts(values.length, Integer.BYTES) { (from, count) =>
        buffer.asIntBuffer().get(values, from, count): Unit
      }
      values

    def longs(length: Long): Array[Long] =
      val values = new Array[Long](fitting(length, JLong.BYTES))
      inParts(values.length, JLong.BYTES) { (from, count) =>
        buffer.asLongBuffer().get(values, from, count): Unit
      }
      values

    def bytes(length: Long): Array[Byte] =
      val values = new Array[Byte](fitting(length, 1))
      inParts(values.length, 1) { (from, count) =>
        buffer.duplicate().get(values, from, count): Unit
      }
      values

    /** `length`, when the file has that many values of `width` bytes left. */
    private def fitting(length: Long, width: Int): Int =
      require(length >= 0 && length <= left / width && length <= Int.MaxValue)
      length.toInt

    /** Has at least `width` bytes in the buffer. */
    private def fill(width: Int): Unit =
      require(width <= left)
      if buffer.remaining < width then
        buffer.compact()
        while buffer.position < width do require(channel.read(buffer) >= 0)
        buffer.flip(): Unit

    private def inParts(length: Int, width: Int)(take: (Int, Int) => Unit): Unit =
      @tailrec
      def from(at: Int): Unit =
        if at < length then
          fill(width)
          val count = math.min(buffer.remaining / width, length - at)
          take(at, count)
          buffer.position(buffer.position + count * width)
          left -= count.toLong * width
          from(at + count)
      from(0)
