package ua.org.wikimedia.mediawiki4s.dumps.history

import java.nio.file.{Files, Path}
import java.util.concurrent.atomic.AtomicLong

import scala.jdk.CollectionConverters.*
import scala.util.Using

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.dumps.{CacheFolder, DatabaseDumps, DumpError, Http, PartialFile}

/** The edit history files kept in `folder`, each under the site's name for it
  * (`2026-11.ukwiki.2025.tsv.bz2`), and read from there without the site. [[HistoryFiles]]
  * downloads into it; files put there by hand are read as well.
  *
  * A download goes to a temporary file of its own in the folder (`.mediawiki4s-*.part`), is checked
  * by its length and only then renamed; one that fails is removed and starts over the next time.
  * [[HistoryFiles.file]] downloads a kept file again, and replaces it, when its size is not the one
  * the site lists. Opened from the folder alone, by [[file]], a file is not checked: a damaged one
  * fails when it is read, each time, until somebody deletes it, and one put here by hand that was
  * cut exactly between two of its bzip2 streams reads as if it were whole.
  *
  * Nothing else is ever removed, so the folder grows with every file until its owner clears it: the
  * site keeps only the newest versions, and an older one cannot be downloaded again. A downloaded
  * file is readable by its owner only (it is made with `Files.createTempFile`), so a folder is not
  * shared between accounts. A process that is killed can leave its `.part` file, which is never
  * read and is safe to delete.
  */
final class HistoryStore(folder: Path):

  /** The versions with a file in the folder, the newest first; none when there is no folder. */
  def versions: Vector[HistoryVersion] =
    HistoryVersion.newestFirst(files.map(_.name.version))

  /** The files of `wiki` (`{language}.{project}`) in the folder, in the order of time: maybe not
    * all that the version has at the site.
    */
  def parts(version: HistoryVersion, wiki: String): Vector[PartFile] =
    PartFile.of(files, version, DatabaseDumps.database(wiki))

  /** Whether the folder has the file. */
  def has(name: PartName): Boolean = pathOf(name).exists(Files.isRegularFile(_))

  /** Whether the folder has the file of `part`, with the size that `part` gives: when not,
    * [[HistoryFiles.file]] downloads it.
    */
  def has(part: PartFile): Boolean = whole(part).isDefined

  /** The file; [[DumpError.NoFile]] when the folder does not have it. */
  def file(name: PartName): HistoryPart =
    pathOf(name)
      .filter(Files.isRegularFile(_))
      .map(HistoryPart(name, _))
      .getOrElse(throw DumpError.NoFile(name.fileName))

  /** The file of `part` when the folder has it, with the size of `part` where that is known. */
  private[history] def whole(part: PartFile): Option[HistoryPart] =
    pathOf(part.name)
      .filter(path => Files.isRegularFile(path) && part.size.forall(_ == Files.size(path)))
      .map(HistoryPart(part.name, _))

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
    PartialFile.write(folder, name) { partial =>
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

  /** Where the file is or would be; `None` for a name that no file of the site has, which could
    * lead out of the folder.
    */
  private def pathOf(name: PartName): Option[Path] =
    Option.when(PartName.parse(name.fileName).contains(name))(folder.resolve(name.fileName))

  private def files: Vector[PartFile] =
    if !Files.isDirectory(folder) then Vector.empty
    else
      Using
        .resource(Files.list(folder))(_.iterator.asScala.filter(Files.isRegularFile(_)).toVector)
        .flatMap(path => PartName.parse(path.getFileName.toString))
        .map(PartFile(_, None))

object HistoryStore:

  /** `$XDG_CACHE_HOME/mediawiki4s/history`, or `~/.cache/mediawiki4s/history` without it. */
  def defaultFolder(env: Map[String, String]): Path = CacheFolder.of("history", env)
