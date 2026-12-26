package ua.org.wikimedia.mediawiki4s.dumps.history

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.util.concurrent.locks.ReentrantLock

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.dumps.*

/** The history files of a source, as [[HistoryFiles]] asks for them: of the site ([[SiteParts]]) or
  * of a folder ([[FolderParts]]).
  */
private[history] trait SourceParts:

  /** The versions there are, the newest first. */
  def versions: Vector[HistoryVersion]

  /** The files of `wiki` in `version`, in the order of time. */
  def parts(version: HistoryVersion, wiki: String): Vector[PartFile]

  /** The file of `part`, on this computer; `seen` is told how many bytes of a download have come.
    */
  def file(part: PartFile, seen: Long => Unit): HistoryPart

/** The files of the site whose dumps are at `root`, downloaded into `store`, one request at a time.
  */
private[history] final class SiteParts(http: Http, root: Uri, store: HistoryStore)
    extends SourceParts:

  private val site = ReentrantLock()

  def versions: Vector[HistoryVersion] =
    val address = SiteLayout.at(root, SiteLayout.History).addPath("")
    val listed = listing(address).getOrElse(throw DumpError.NoFile(address.toString))
    HistoryVersion.newestFirst(
      SiteListing.folders(listed).flatMap(HistoryVersion.parse)
    )

  def parts(version: HistoryVersion, wiki: String): Vector[PartFile] =
    val database = DatabaseDumps.database(wiki)
    val listed =
      for
        folder <- PartName.folder(version, database)
        text <- listing(SiteLayout.at(root, folder).addPath(""))
      yield text
    val files =
      for
        file <- listed.fold(Vector.empty)(SiteListing.files)
        name <- PartName.parse(file.name)
      yield PartFile(name, file.size)
    PartFile.of(files, version, database)

  def file(part: PartFile, seen: Long => Unit): HistoryPart =
    // Looked at again in its turn: another thread may have downloaded it while this one waited.
    if store.has(part) then store.file(part.name)
    else
      alone {
        if store.has(part) then store.file(part.name)
        else store.download(http, addressOf(part.name), part, seen)
      }

  private def addressOf(name: PartName): Uri =
    SiteLayout.at(root, name.place.getOrElse(throw DumpError.NoFile(name.fileName)))

  private def listing(address: Uri): Option[String] =
    alone(DatabaseDumps.listing(http, address)).map(String(_, UTF_8))

  private def alone[A](ask: => A): A =
    site.lockInterruptibly()
    try ask
    finally site.unlock()

/** The files in the folder of dumps `root`, whose history files `store` reads. */
private[history] final class FolderParts(root: Path, store: HistoryStore) extends SourceParts:

  def versions: Vector[HistoryVersion] = orMissing(store.versions)

  def parts(version: HistoryVersion, wiki: String): Vector[PartFile] =
    orMissing(store.parts(version, wiki))

  def file(part: PartFile, seen: Long => Unit): HistoryPart =
    if !store.has(part.name) then requireHistory()
    val found = store.file(part.name)
    if part.size.exists(_ != found.size) then throw DumpError.Mismatch(found.path.toString)
    found

  private def orMissing[A](found: Vector[A]): Vector[A] =
    if found.isEmpty then requireHistory()
    found

  /** Fails as [[DumpError.NoFile]] of `root`, or of the history's folder in it, when that is no
    * folder.
    */
  private def requireHistory(): Unit =
    FolderFiles
      .missing(root, SiteLayout.History)
      .foreach(missing => throw DumpError.NoFile(missing.toString))
