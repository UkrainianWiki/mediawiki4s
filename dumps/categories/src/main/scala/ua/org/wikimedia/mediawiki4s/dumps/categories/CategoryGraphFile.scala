package ua.org.wikimedia.mediawiki4s.dumps.categories

import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.StandardOpenOption.{READ, WRITE}
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.time.temporal.ChronoField

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.{NotWhole, require}
import ua.org.wikimedia.mediawiki4s.dumps.{BulkInput, BulkOutput}

/** The file a [[CategoryGraph]] is kept in, every number big-endian:
  *
  * {{{
  * Int      the format's version
  * text     the wiki: Int length, its UTF-8 bytes
  * Long     the run's day, as the days since 1970-01-01
  * pages    the categories: Int n; Long ids[n]; Long items[n] (0 for none);
  *          Int offsets[n + 1]; the titles' UTF-8 bytes end to end,
  *          with underscores for spaces, as the dumps' tables have them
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

  /** A space and an underscore in a title's bytes: no longer letter of UTF-8 has either in it. */
  private val Space = ' '.toByte
  private val Underscore = '_'.toByte

  private val PartialPrefix = ".mediawiki4s-"
  private val PartialSuffix = ".part"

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
      try Some(CategoryGraph.of(read(BulkInput(channel))))
      catch case _: NotWhole => None
    }

  private def written(data: CategoryGraph.Data, channel: FileChannel): Unit =
    val out = BulkOutput(channel)
    out.int(Version)
    out.text(data.wiki)
    out.long(data.date.toEpochDay)
    pages(out, data.categories)
    pages(out, data.articles)
    Vector(data.children, data.incoming, data.members).foreach { lists =>
      out.ints(lists.offsets)
      out.ints(lists.targets)
    }
    out.long(EndMark)
    out.flush()

  private def pages(out: BulkOutput, pages: CategoryGraph.Pages): Unit =
    out.int(pages.size)
    out.longs(pages.ids)
    out.longs(pages.items)
    val titles = pages.titles.map(title => replaced(title.getBytes(UTF_8), Space, Underscore))
    out.ints(titles.scanLeft(0)((end, title) => Math.addExact(end, title.length)))
    titles.foreach(out.bytes)

  private def read(in: BulkInput): CategoryGraph.Data =
    require(in.int() == Version)
    val wiki = in.text()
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

  private def pages(in: BulkInput): CategoryGraph.Pages =
    val size = in.int()
    val ids = in.longs(size)
    val items = in.longs(size)
    val offsets = ascending(in.ints(size + 1L))
    val text = replaced(in.bytes(offsets(size)), Underscore, Space)
    val titles = Array.tabulate(size) { number =>
      String(text, offsets(number), offsets(number + 1) - offsets(number), UTF_8)
    }
    CategoryGraph.Pages(ids, titles, items)

  /** `bytes` themselves, every `from` in them now `to`. */
  private def replaced(bytes: Array[Byte], from: Byte, to: Byte): Array[Byte] =
    bytes.indices.foreach(at => if bytes(at) == from then bytes(at) = to)
    bytes

  /** The lists of `sources` sources, whose targets are numbers below `targets`. */
  private def lists(in: BulkInput, sources: Int, targets: Int): CategoryGraph.Adjacency =
    val offsets = ascending(in.ints(sources + 1L))
    val numbers = in.ints(offsets(sources))
    require(numbers.forall(number => number >= 0 && number < targets))
    CategoryGraph.Adjacency(offsets, numbers)

  /** `offsets`, which must start at 0 and never go down. */
  private def ascending(offsets: Array[Int]): Array[Int] =
    require(offsets(0) == 0)
    require((1 until offsets.length).forall(at => offsets(at - 1) <= offsets(at)))
    offsets
