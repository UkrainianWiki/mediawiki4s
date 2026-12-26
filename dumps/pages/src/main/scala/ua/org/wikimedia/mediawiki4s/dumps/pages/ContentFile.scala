package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.security.{DigestInputStream, MessageDigest}
import java.time.LocalDate
import java.util.HexFormat

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, FolderFiles, SiteLayout}
import ua.org.wikimedia.mediawiki4s.id.PageId

/** One file of a run, with a part of the wiki's pages.
  *
  * @param name
  *   such as `examplewiki-2026-12-01-p1p11189.xml.bz2`
  * @param first
  *   the lowest page id the file is for; no page need have it
  * @param last
  *   the highest one
  * @param bytes
  *   the file's length, packed as it is
  * @param sha256
  *   its checksum, in lower-case hex, as the run's `SHA256SUMS` gives it
  */
final case class ContentFile(name: String, first: PageId, last: PageId, bytes: Long, sha256: String)

/** Where the files of one run lie: those of `database` of the day `date`. */
private[pages] final case class ContentFolder(database: String, date: LocalDate):

  /** The folder's path under the root of the dumps. */
  val parts: Vector[String] = SiteLayout.content(database, date)

  /** The path of the list of the run's files, which is there once all of them are. */
  val sums: Vector[String] = parts :+ ContentFolder.SumsName

  /** What `SHA256SUMS` lists, in the order of page ids. `source` is how a failure names the list,
    * and `sizeOf` gives a file's length by its name.
    *
    * Only a name that a file of this run has is taken: with another one, which could also lead out
    * of the folder, the list is [[DumpError.Damaged]], as it is with a line that does not read,
    * without any file, and with files whose ranges of page ids overlap, which would give pages
    * twice. A gap between two ranges is no fault: those pages are deleted ones.
    */
  def files(list: Array[Byte], source: String)(sizeOf: String => Long): Vector[ContentFile] =
    val listed =
      String(list, UTF_8).linesIterator.filterNot(_.isBlank).map(file(_, source)).toVector
    if listed.isEmpty then throw DumpError.Damaged(s"$source lists no files")
    val files = listed.distinct.sortBy(file => (file.first.value, file.last.value))
    files.find(file => file.first.value > file.last.value).foreach { file =>
      throw DumpError.Damaged(s"$source lists '${file.name}', which ends before it begins")
    }
    files.zip(files.drop(1)).find((one, next) => next.first.value <= one.last.value).foreach {
      (one, next) =>
        throw DumpError.Damaged(
          s"$source lists pages twice, in '${one.name}' and '${next.name}'"
        )
    }
    files
      .map(file => file.copy(bytes = sizeOf(file.name)))

  /** The file of a line, its length not known yet. */
  private def file(line: String, source: String): ContentFile =
    line match
      case ContentFolder.Line(sha256, name) =>
        val file =
          for
            case ContentFolder.Pages(first, last) <- Option.when(name.startsWith(prefix))(
              name.stripPrefix(prefix)
            )
            from <- first.toLongOption
            to <- last.toLongOption
          yield ContentFile(name, PageId(from), PageId(to), 0L, sha256)
        file.getOrElse(
          throw DumpError.Damaged(s"$source lists '$name', which is no file of the run")
        )
      case _ => throw DumpError.Damaged(s"$source has a line that does not read")

  private def prefix: String = s"$database-$date-"

private[pages] object ContentFolder:

  /** The name of the list of a run's files. */
  val SumsName: String = "SHA256SUMS"

  /** A checksum and a name, as `sha256sum` writes them. */
  private val Line = "([0-9a-f]{64}) [ *](.+)".r

  /** What follows the wiki and the day in a file's name. */
  private val Pages = """p([0-9]+)p([0-9]+)\.xml\.bz2""".r

/** SHA-256 as `SHA256SUMS` writes it. */
private[pages] object Sha256:

  private val BufferSize = 1 << 16

  def digest(): MessageDigest = MessageDigest.getInstance("SHA-256")

  /** What `digest` was given, in lower-case hex; it then starts anew. */
  def text(digest: MessageDigest): String = HexFormat.of().formatHex(digest.digest())

  /** That of `file`, all of which is read. Neither the reading nor the digest is ended by an
    * interrupt, so it is looked for at each buffer, and is an `InterruptedException`.
    */
  def of(file: Path): String =
    val all = digest()
    Using.resource(DigestInputStream(FolderFiles.open(file), all)) { in =>
      val buffer = new Array[Byte](BufferSize)
      def next(): Int =
        if Thread.interrupted() then throw InterruptedException()
        in.read(buffer)
      Iterator.continually(next()).takeWhile(_ >= 0).foreach(_ => ())
    }
    text(all)
