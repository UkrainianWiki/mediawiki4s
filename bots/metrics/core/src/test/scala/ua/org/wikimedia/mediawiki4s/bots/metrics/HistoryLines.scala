package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.{ByteArrayInputStream, ByteArrayOutputStream}
import java.nio.file.Path
import java.time.format.DateTimeFormatter
import java.time.{Instant, YearMonth, ZoneOffset}

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import sttp.client4.Response
import sttp.client4.testing.{ResponseStub, StubBody}
import sttp.model.{Header, StatusCode}
import ua.org.wikimedia.mediawiki4s.dumps.history.*

/** Small edit history files with made-up rows, opened as a run opens them. */
object HistoryLines:

  /** The name of a wiki's file with the edits of `span`. */
  def name(span: PartSpan): PartName =
    PartName(HistoryVersion(YearMonth.of(2026, 11)), Rows.Wiki, span)

  private val TimeFormat =
    DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.S").withZone(ZoneOffset.UTC)

  def time(at: Instant): String = TimeFormat.format(at)

  /** The line of an edit of `page` saved at `at`, but for `changes`; its summary has no tag. */
  def edit(page: Long, at: Instant, changes: (String, String)*): Array[Byte] =
    Rows.line(Seq("page" -> page.toString, "time" -> time(at), "tags" -> "") ++ changes*)

  /** The file of `year` in the folder of dumps `folder` with `lines`, which are in the order of
    * time.
    */
  def part(folder: Path, year: Int)(lines: Array[Byte]*): HistoryPart =
    part(folder, name(PartSpan.OfYear(year)))(lines*)

  /** The file `name` in `folder` with `lines`. */
  def part(folder: Path, name: PartName)(lines: Array[Byte]*): HistoryPart =
    HistorySite.put(folder, name, packed(lines*)): Unit
    HistoryStore(folder).file(name)

  /** `lines` as the content of a file. */
  def packed(lines: Array[Byte]*): Array[Byte] =
    val bytes = ByteArrayOutputStream()
    val out = BZip2CompressorOutputStream(bytes, 1)
    lines.foreach(line => out.write(line :+ '\n'.toByte))
    out.close()
    bytes.toByteArray

  private def folderOf(version: HistoryVersion, database: String) =
    s"${HistorySite.Root}${version.text}/$database/"

  def address(name: PartName): String = folderOf(name.version, name.database) + name.fileName

  /** A site that lists `files`, each version of them newest last as the site does, and has them; an
    * address of `instead` is answered as that says.
    */
  def site(
      files: Map[PartName, Array[Byte]],
      instead: Map[String, () => Response[StubBody]] = Map.empty
  ): HistorySite =
    val versions = files.keySet.map(_.version.text).toVector.sorted
    val root = HistorySite.page(versions.map(text => s"""<a href="$text/">$text/</a>""")*)
    val folders =
      files.groupBy((name, _) => folderOf(name.version, name.database)).map { (folder, own) =>
        val lines = own.map((name, bytes) => HistorySite.line(name.fileName, bytes.length.toLong))
        folder -> HistorySite.page(lines.toVector*)
      }
    val bodies = files.map { (name, bytes) =>
      val length = Vector(Header.contentLength(bytes.length.toLong))
      address(name) -> (() =>
        ResponseStub.adjust(ByteArrayInputStream(bytes), StatusCode.Ok, length)
      )
    }
    HistorySite(Map(HistorySite.Root -> root) ++ folders ++ bodies ++ instead)
