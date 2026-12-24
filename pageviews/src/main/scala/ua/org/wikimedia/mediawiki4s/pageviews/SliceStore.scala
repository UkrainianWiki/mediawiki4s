package ua.org.wikimedia.mediawiki4s.pageviews

import java.io.*
import java.lang.Long.parseLong
import java.lang.Math.{max, min}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{Files, Path}
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.annotation.tailrec
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.CacheFolder
import ua.org.wikimedia.mediawiki4s.id.PageId

/** Keeps two gzipped text files under `folder` for each wiki and dump file: the wiki's lines as the
  * dump has them (`{stem}.lines.gz`, [[DumpFile.stem]]), and their counts
  * (`{stem}.{format}.tsv.gz`). The lines are read from the network once and shared by every version
  * of the library; the counts carry the way of counting in their name, so versions that count
  * differently keep theirs side by side, each made from the lines. A file of another version of the
  * dump file, or one that does not read whole, is as good as none.
  */
final class SliceStore(folder: Path):
  import SliceStore.*

  def load(wiki: String, file: DumpFile, version: String): Option[SliceCounts] =
    val path = pathOf(wiki, file)
    if !Files.exists(path) then None
    else
      try
        Using.resource(Files.newInputStream(path))(raw =>
          read(
            BufferedReader(InputStreamReader(GZIPInputStream(raw), UTF_8)),
            wiki,
            file,
            version
          )
        )
      catch case _: IOException => None

  def save(counts: SliceCounts): Unit =
    atomically(pathOf(counts.wiki, counts.file)) { raw =>
      val out = OutputStreamWriter(GZIPOutputStream(raw), UTF_8)
      def line(cells: Any*): Unit = out.write(cells.mkString("", "\t", "\n"))
      line(Format, counts.version, counts.pages.size, counts.unattributed)
      // A dump's title has no space, so the dump's form is the title with its spaces as `_`.
      counts.pages.foreach(p =>
        line(p.pageId.value, p.views.desktop, p.views.mobile, p.title.value.replace(' ', '_'))
      )
      // Ends the gzip stream; a failure before this leaves only the partial file, removed below.
      out.close()
    }

  /** Gives `use` the wiki's lines of `file` as they were kept for this version of it, and answers
    * `true`; `false`, giving nothing, when none are kept for this version. Kept lines that do not
    * read whole fail with [[PageviewsError.Damaged]], perhaps after some were given, and are
    * removed.
    */
  def readLines(wiki: String, file: DumpFile, version: String)(use: String => Unit): Boolean =
    val path = linesPath(wiki, file)
    if !Files.exists(path) then false
    else
      val read =
        try Using.resource(Files.newInputStream(path))(raw => readKept(raw, version, use))
        catch case _: Unreadable => None
      read.getOrElse {
        // Closed by now, which some systems need before a file is removed.
        Files.deleteIfExists(path): Unit
        throw PageviewsError.Damaged(s"the kept lines of ${file.name}")
      }

  /** `Some(true)` when the lines of `version` were read whole, `Some(false)` when the file is of
    * another version, `None` when it does not read whole. Only a failure to read is damage: one of
    * `use` is the caller's.
    */
  private def readKept(raw: InputStream, version: String, use: String => Unit): Option[Boolean] =
    val in =
      try BufferedReader(InputStreamReader(GZIPInputStream(raw), UTF_8))
      catch case _: IOException => throw Unreadable()
    def next(): Option[String] =
      try Option(in.readLine())
      catch
        case _: IOException => throw Unreadable()
    // The lines, then the end mark with their count, then nothing.
    @tailrec
    def rest(read: Long): Boolean = next() match
      case Some(line) if line.startsWith(EndTag) =>
        line.drop(EndTag.length).toLongOption.contains(read) && next().isEmpty
      case Some(line) =>
        use(line)
        rest(read + 1)
      case None => false
    // One gzip stream, whose own length and checksum show a file cut short.
    @tailrec
    def all(): Boolean = next() match
      case Some(line) =>
        use(line)
        all()
      case None => true
    next() match
      case Some(header) if header == s"$LinesFormat\t$version"     => Option.when(rest(0))(true)
      case Some(header) if header == s"$OneStreamFormat\t$version" => Option.when(all())(true)
      case _                                                       => Some(false)

  /** Keeps the packed lines that `produce` gives as the wiki's lines of this version of `file`.
    * Nothing is kept when `produce` fails.
    */
  def writeLines(wiki: String, file: DumpFile, version: String)(
      produce: (Packed => Unit) => Unit
  ): Unit =
    atomically(linesPath(wiki, file)) { out =>
      val count = AtomicLong()
      out.write(pack(Vector(s"$LinesFormat\t$version")).bytes)
      produce { packed =>
        out.write(packed.bytes)
        count.addAndGet(packed.lines.toLong): Unit
      }
      out.write(pack(Vector(s"$EndTag${count.get}")).bytes)
    }

  /** Writes `path` through a partial file, so that it is there whole or not at all. */
  private def atomically(path: Path)(write: OutputStream => Unit): Unit =
    Files.createDirectories(path.getParent): Unit
    val partial = Files.createTempFile(path.getParent, path.getFileName.toString, ".partial")
    try
      Using.resource(BufferedOutputStream(Files.newOutputStream(partial), BufferBytes))(write)
      Files.move(partial, path, ATOMIC_MOVE, REPLACE_EXISTING): Unit
    finally Files.deleteIfExists(partial): Unit

  private def pathOf(wiki: String, file: DumpFile): Path =
    folder.resolve(wiki).resolve(s"${file.stem}.$Format$CountsExtension")

  private def linesPath(wiki: String, file: DumpFile): Path =
    folder.resolve(wiki).resolve(file.stem + LinesExtension)

  private def read(
      in: BufferedReader,
      wiki: String,
      file: DumpFile,
      version: String
  ): Option[SliceCounts] =
    val lines =
      Iterator.continually(in.readLine()).takeWhile(_ != null) // scalafix:ok DisableSyntax.null
    lines.nextOption().map(_.split('\t')) match
      case Some(Array(Format, `version`, size, unattributed)) =>
        // The header only hints at the arrays' size: a damaged one that claims more rows than
        // the file holds, or a negative count, must not make the reader ask for the memory it
        // claims (a negative count's title bytes would wrap round to billions).
        val expected = max(0, min(size.toIntOption.getOrElse(0), HintedRowsAtMost))
        val table = PageTable.Builder(expected, expected * TitleBytesGuess)
        // The rows read are checked against the header, not the pages they make: two rows of one
        // page would make one, and the file would pass with that page's views counted twice.
        val rows =
          try Some(lines.foldLeft(0)((read, line) => { addPage(table, line); read + 1 }))
          catch case _: NumberFormatException => None
        for
          read <- rows
          count <- size.toIntOption if count == read
          lost <- unattributed.toLongOption
        yield SliceCounts(wiki, file, version, table.result(), lost)
      case _ => None

  /** Adds a row `id desktop mobile title` to `table`, read without cutting the line into strings
    * but the title: the counts of a year are tens of millions of rows. A row that does not read
    * throws `NumberFormatException`.
    */
  private def addPage(table: PageTable.Builder, line: String): Unit =
    val first = line.indexOf(Tab)
    val second = line.indexOf(Tab, first + 1)
    val third = line.indexOf(Tab, second + 1)
    if first < 0 || second < 0 || third < 0 then
      throw NumberFormatException("a row without four cells")
    table.add(
      PageId(parseLong(line, 0, first, Decimal)),
      line.substring(third + 1).getBytes(UTF_8),
      parseLong(line, first + 1, second, Decimal),
      parseLong(line, second + 1, third, Decimal)
    )

object SliceStore:

  /** The lines of one block, compressed as one gzip member, which a reader of the whole file takes
    * as the continuation of the members before: blocks are packed in parallel and written in order.
    */
  final case class Packed(bytes: Array[Byte], lines: Int)

  def pack(lines: Vector[String]): Packed =
    val bytes = ByteArrayOutputStream()
    Using.resource(OutputStreamWriter(GZIPOutputStream(bytes, BufferBytes), UTF_8))(out =>
      lines.foreach(line => out.write(line + "\n"))
    )
    Packed(bytes.toByteArray, lines.size)

  private val BufferBytes = 64 * 1024

  /** The kept lines could not be read: told apart from a failure of the caller's `use`. */
  private final class Unreadable extends IOException

  /** Ends the kept lines, with their count, so that a file cut short is noticed. */
  private val EndTag = "pageviews-lines-end\t"

  /** `$XDG_CACHE_HOME/mediawiki4s/pageviews`, or `~/.cache/mediawiki4s/pageviews` without it. */
  def defaultFolder(env: Map[String, String]): Path =
    CacheFolder.of("pageviews", env)

  /** Changes when the layout or the way the views are summed does: the counts of the new format are
    * then made from the kept lines, beside those of the old.
    */
  private val Format = "counts-2"

  /** The kept lines are the dump's own, so this changes only with the way they are stored: gzip
    * members of blocks, then an end mark with their count.
    */
  private val LinesFormat = "pageviews-lines-2"

  /** Kept lines in one gzip stream, without an end mark: still read, never written. */
  private val OneStreamFormat = "pageviews-lines-1"

  /** The counts: a gzipped table of tab-separated values. */
  private val CountsExtension = ".tsv.gz"

  /** The lines: gzipped text. */
  private val LinesExtension = ".lines.gz"
  private val Tab = '\t'

  /** The title bytes a row of counts is expected to take, for the arrays read into: Cyrillic titles
    * take two bytes a letter, and uk.wikipedia's average 43; a longer title still fits.
    */
  private val TitleBytesGuess = 48

  /** The most rows the arrays are made for at once, from a header: a month of uk.wikipedia is 1.9
    * million rows; a larger file's arrays grow as they are filled.
    */
  private val HintedRowsAtMost = 1 << 22
  private val Decimal = 10
