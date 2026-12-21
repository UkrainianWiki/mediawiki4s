package ua.org.wikimedia.mediawiki4s.pageviews

import java.io.{BufferedReader, IOException, InputStreamReader, OutputStreamWriter}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{Files, Path}
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.util.Using

/** Keeps counted slices under `folder`, one gzipped text file each, so that a dump file is read
  * from the network once. A slice of another version of the file, or one that does not read, is as
  * good as none.
  */
final class SliceStore(folder: Path):
  import SliceStore.*

  def load(wiki: String, file: String, version: String): Option[SliceCounts] =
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
    val path = pathOf(counts.wiki, counts.file)
    Files.createDirectories(path.getParent): Unit
    val partial = Files.createTempFile(path.getParent, counts.file, ".partial")
    try
      Using.resource(Files.newOutputStream(partial)) { raw =>
        val out = OutputStreamWriter(GZIPOutputStream(raw), UTF_8)
        def line(cells: Any*): Unit = out.write(cells.mkString("", "\t", "\n"))
        line(Format, counts.version, counts.pages.size, counts.unattributed)
        counts.pages.foreach(p => line(p.pageId, p.views.desktop, p.views.mobile, p.title))
        // Ends the gzip stream; a failure before this leaves only the partial file, removed below.
        out.close()
      }
      Files.move(partial, path, ATOMIC_MOVE, REPLACE_EXISTING): Unit
    finally Files.deleteIfExists(partial): Unit

  private def pathOf(wiki: String, file: String): Path =
    folder.resolve(wiki).resolve(file.stripSuffix(".bz2") + ".tsv.gz")

  private def read(
      in: BufferedReader,
      wiki: String,
      file: String,
      version: String
  ): Option[SliceCounts] =
    val lines =
      Iterator.continually(in.readLine()).takeWhile(_ != null) // scalafix:ok DisableSyntax.null
    lines.nextOption().map(_.split('\t')) match
      case Some(Array(Format, `version`, size, unattributed)) =>
        val pages = lines.flatMap(page).toVector
        for
          count <- size.toIntOption if count == pages.size
          lost <- unattributed.toLongOption
        yield SliceCounts(wiki, file, version, pages, lost)
      case _ => None

  private def page(line: String): Option[PageViews] =
    line.split("\t", Columns) match
      case Array(id, desktop, mobile, title) =>
        for
          pageId <- id.toLongOption
          onDesktop <- desktop.toLongOption
          onMobile <- mobile.toLongOption
        yield PageViews(pageId, title, Views(onDesktop, onMobile))
      case _ => None

object SliceStore:
  /** Changes when the layout or the way the views are summed does. */
  private val Format = "pageviews-slice-2"
  private val Columns = 4
