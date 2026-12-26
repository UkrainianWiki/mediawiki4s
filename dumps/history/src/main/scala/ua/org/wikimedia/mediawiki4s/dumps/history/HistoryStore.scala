package ua.org.wikimedia.mediawiki4s.dumps.history

import java.nio.file.Path
import java.util.concurrent.atomic.AtomicLong

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.dumps.*

/** The edit history files under `root`, the root of a folder of dumps, each where the site has it
  * (`other/mediawiki_history/2026-11/ukwiki/2026-11.ukwiki.2025.tsv.bz2`), and read from there
  * without the site. [[HistoryFiles]] downloads into it; files put there by hand are read as well.
  * Files that an older version kept in a folder of their own, all side by side, are neither read
  * nor removed. What may not be read fails as the `IOException` that names it, never taken for
  * absent.
  *
  * A download goes to a temporary file of its own beside its place (`.mediawiki4s-*.part`), is
  * checked by its length and only then renamed, so a downloaded file under its name is whole, also
  * when two programs use one folder. One that fails is removed and starts over the next time. This
  * is true of downloads only: in a mounted folder or one filled by hand, a version that is still
  * being copied cannot be told from a whole one. [[HistoryFiles.file]] downloads a kept file again,
  * and replaces it, when its size is not the one the site lists. Opened from the folder alone, by
  * [[file]], a file is not checked: a damaged one fails when it is read, each time, until somebody
  * deletes it, and one put here by hand that was cut exactly between two of its bzip2 streams reads
  * as if it were whole.
  *
  * Nothing else is ever removed, so the folder grows with every file until its owner clears it: the
  * site keeps only the newest versions, and an older one cannot be downloaded again. A downloaded
  * file is readable by its owner only (it is made with `Files.createTempFile`), so a folder is not
  * shared between accounts. A process that is killed can leave its `.part` file, which is never
  * read and is safe to delete.
  */
final class HistoryStore(root: Path):

  /** The versions with a file under the root, the newest first; none when there is no folder of the
    * history.
    */
  def versions: Vector[HistoryVersion] =
    val found =
      for
        folder <- listed(SiteLayout.History)
        version <- HistoryVersion.parse(folder.getFileName.toString)
        if hasFiles(version)
      yield version
    HistoryVersion.newestFirst(found)

  /** The files of `wiki` (`{language}.{project}`) under the root, in the order of time, each with
    * the size that its file has here now, which need not be the site's: maybe not all that the
    * version has at the site.
    */
  def parts(version: HistoryVersion, wiki: String): Vector[PartFile] =
    filesOf(version, DatabaseDumps.database(wiki))

  /** Whether the folder has the file. */
  def has(name: PartName): Boolean = sizeOf(name).isDefined

  /** Whether the folder has the file of `part`, with the size that `part` gives: when not,
    * [[HistoryFiles.file]] downloads it, from a site.
    */
  def has(part: PartFile): Boolean =
    sizeOf(part.name).exists(size => part.size.forall(_ == size))

  /** The file; [[DumpError.NoFile]], naming its place, when it is not there. */
  def file(name: PartName): HistoryPart =
    val path = pathOf(name).getOrElse(throw DumpError.NoFile(name.fileName))
    if !FolderFiles.isFile(path) then throw DumpError.NoFile(path.toString)
    HistoryPart(name, path)

  /** Downloads `part` from `address`. Its length must be the one the listing gave and the one the
    * answer announces; without either nothing tells a whole file from a cut one, and it is refused.
    * `seen` is told how many bytes have come so far.
    */
  private[history] def download(
      http: Http,
      address: Uri,
      part: PartFile,
      seen: Long => Unit
  ): HistoryPart =
    val name = part.name.fileName
    val path = pathOf(part.name).getOrElse(throw DumpError.NoFile(name))
    PartialFile.write(path.getParent, name) { partial =>
      val come = AtomicLong()
      val downloaded =
        PartialFile.download(http, address, partial, part.size.getOrElse(Long.MaxValue))(
          (_, length) => seen(come.addAndGet(length))
        )
      val expected = part.size ++ downloaded.announced
      if expected.isEmpty then
        throw DumpError.Damaged(
          s"$name: neither the listing nor the answer gives its length, so it may be cut short"
        )
      if expected.exists(_ != downloaded.length) then throw DumpError.Mismatch(name)
    }
    HistoryPart(part.name, path)

  private def filesOf(version: HistoryVersion, database: String): Vector[PartFile] =
    val files =
      for
        path <- PartName.folder(version, database).fold(Vector.empty)(listed)
        name <- PartName.parse(path.getFileName.toString)
        size <- FolderFiles.sizeOf(path)
      yield PartFile(name, Some(size))
    PartFile.of(files, version, database)

  /** Whether any wiki has a file in `version`; no more wikis are looked at than it takes. */
  private def hasFiles(version: HistoryVersion): Boolean =
    listed(SiteLayout.History :+ version.text)
      .exists(folder => filesOf(version, folder.getFileName.toString).nonEmpty)

  /** What stands in the folder of `parts`; nothing when it is not there or is no folder. */
  private def listed(parts: Vector[String]): Vector[Path] =
    FolderFiles.listed(SiteLayout.in(root, parts)).getOrElse(Vector.empty)

  private def sizeOf(name: PartName): Option[Long] = pathOf(name).flatMap(FolderFiles.sizeOf)

  /** Where the file is or would be; `None` for a name that no file of the site has. */
  private def pathOf(name: PartName): Option[Path] = name.place.map(SiteLayout.in(root, _))
